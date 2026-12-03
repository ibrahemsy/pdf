package com.example.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FirestoreRepository
import com.example.data.JobCheckpoint
import com.example.data.LocalWorkspaceStorage
import com.example.export.DocumentExportEngine
import com.example.model.BlockType
import com.example.model.ConversionHistoryEntry
import com.example.model.ConversionJob
import com.example.model.ExportFormat
import com.example.model.HistoryAction
import com.example.model.JobStatus
import com.example.model.PageBlock
import com.example.model.PageStatus
import com.example.model.ReconstructedPage
import com.example.model.SourceType
import com.example.model.TableRowData
import com.example.model.UiState
import com.example.model.UncertainToken
import com.example.model.UserProfile
import com.example.vision.GeminiVisionOcrEngine
import com.example.vision.PageVisionPreprocessor
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal fun mergePageSnapshots(
    cachedPages: List<ReconstructedPage>,
    fetchedPages: List<ReconstructedPage>,
    totalPages: Int
): List<ReconstructedPage> {
    require(totalPages > 0) { "totalPages must be positive" }
    val merged = LinkedHashMap<Long, ReconstructedPage>()
    cachedPages.forEach { page ->
        if (page.pageIndex in 0 until totalPages.toLong()) merged[page.pageIndex] = page
    }
    // Fresh repository data wins over the asynchronously updated UI cache.
    fetchedPages.forEach { page ->
        if (page.pageIndex in 0 until totalPages.toLong()) merged[page.pageIndex] = page
    }
    return merged.values.sortedBy { it.pageIndex }
}
sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class Generating(val format: ExportFormat) : ExportUiState
    data class Ready(val format: ExportFormat, val file: File, val shareUri: Uri) : ExportUiState
    data class Error(val message: String) : ExportUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConversionViewModel(
    private val repository: FirestoreRepository,
    private val ocrEngine: GeminiVisionOcrEngine,
    private val preprocessor: PageVisionPreprocessor,
    private val localStorage: LocalWorkspaceStorage,
    private val exportEngine: DocumentExportEngine,
    private val currentUserId: String,
    private val initialDisplayName: String
) : ViewModel() {

    val userProfile: StateFlow<UserProfile> = repository.observeUserProfile(currentUserId)
        .map { it ?: UserProfile(userId = currentUserId, displayName = initialDisplayName) }
        .catch { error ->
            unwrapFirestoreError(error, "observeUserProfile")
            emit(UserProfile(userId = currentUserId, displayName = initialDisplayName))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UserProfile(userId = currentUserId, displayName = initialDisplayName)
        )

    val jobsState: StateFlow<UiState<List<ConversionJob>>> = repository.observeJobs(currentUserId)
        .map<List<ConversionJob>, UiState<List<ConversionJob>>> { UiState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreError(error, "observeJobs")
            emit(UiState.Error(root.localizedMessage ?: "تعذر تحميل قائمة المستندات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val historyState: StateFlow<UiState<List<ConversionHistoryEntry>>> =
        repository.observeHistory(currentUserId)
            .map<List<ConversionHistoryEntry>, UiState<List<ConversionHistoryEntry>>> { UiState.Success(it) }
            .catch { error ->
                val root = unwrapFirestoreError(error, "observeHistory")
                emit(UiState.Error(root.localizedMessage ?: "تعذر تحميل سجل التحويلات"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    private val _selectedJobId = MutableStateFlow<String?>(null)
    val selectedJobId: StateFlow<String?> = _selectedJobId.asStateFlow()

    val selectedJobPagesState: StateFlow<UiState<List<ReconstructedPage>>> =
        _selectedJobId.flatMapLatest { jobId ->
            if (jobId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observePages(currentUserId, jobId)
                    .map<List<ReconstructedPage>, UiState<List<ReconstructedPage>>> { UiState.Success(it) }
                    .catch { error ->
                        val root = unwrapFirestoreError(error, "observePages")
                        emit(UiState.Error(root.localizedMessage ?: "تعذر تحميل صفحات المستند"))
                    }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isProofreading = MutableStateFlow(false)
    val isProofreading: StateFlow<Boolean> = _isProofreading.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    // Runtime processing toggles (can be changed from Dashboard quick chips before uploading)
    private val _autoDeskewOverride = MutableStateFlow<Boolean?>(null)
    private val _autoEnhanceOverride = MutableStateFlow<Boolean?>(null)
    private val _handwritingOverride = MutableStateFlow<Boolean?>(null)
    private val _languageHints = MutableStateFlow<List<String>>(emptyList())
    val languageHints: StateFlow<List<String>> = _languageHints.asStateFlow()

    private val activeJobCoroutines = ConcurrentHashMap<String, Job>()
    private val pauseFlags = ConcurrentHashMap<String, AtomicBoolean>()

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(currentUserId, initialDisplayName)
        }
        // Automatically start or resume any queued or processing jobs that are not actively running
        viewModelScope.launch {
            repository.observeJobs(currentUserId).collect { jobs ->
                for (job in jobs) {
                    val status = job.resolvedStatus()
                    val isRunning = activeJobCoroutines[job.id]?.isActive == true
                    if ((status == JobStatus.QUEUED || status == JobStatus.PROCESSING) && !isRunning) {
                        val pauseFlag = pauseFlags[job.id]
                        if (pauseFlag?.get() != true) {
                            val totalPages = validatedPageCount(job, "استئناف المعالجة") ?: continue
                            val pages = runCatching { repository.fetchJobPagesOnce(currentUserId, job.id) }.getOrDefault(emptyList())
                            val pendingOrFailed = pages.filter {
                                it.pageIndex in 0 until totalPages.toLong() && (
                                    it.resolvedStatus() == PageStatus.PENDING ||
                                        it.resolvedStatus() == PageStatus.FAILED ||
                                        it.resolvedStatus() == PageStatus.PROCESSING
                                    )
                            }.map { it.pageIndex.toInt() }
                            val indices = if (pendingOrFailed.isNotEmpty()) pendingOrFailed else (0 until totalPages).toList()
                            startJobProcessing(job.id, job.title, job.localFolderId, totalPages, onlyIndices = indices)
                        }
                    }
                }
            }
        }
    }

    fun effectiveAutoDeskew(): Boolean = _autoDeskewOverride.value ?: userProfile.value.autoDeskew
    fun effectiveAutoEnhance(): Boolean = _autoEnhanceOverride.value ?: userProfile.value.autoEnhance
    fun effectiveHandwritingMode(): Boolean = _handwritingOverride.value ?: userProfile.value.handwritingMode

    fun toggleQuickDeskew() {
        _autoDeskewOverride.value = !effectiveAutoDeskew()
    }

    fun toggleQuickEnhance() {
        _autoEnhanceOverride.value = !effectiveAutoEnhance()
    }

    fun toggleQuickHandwriting() {
        _handwritingOverride.value = !effectiveHandwritingMode()
    }

    fun toggleLanguageHint(code: String) {
        val current = _languageHints.value.toMutableList()
        if (current.contains(code)) current.remove(code) else current.add(code)
        _languageHints.value = current
    }

    fun selectJob(jobId: String?) {
        _selectedJobId.value = jobId
    }

    fun clearFeedback() {
        _statusMessage.value = null
        _errorMessage.value = null
    }

    fun resetExportState() {
        _exportState.value = ExportUiState.Idle
    }

    fun enqueueDocuments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            try {
                // Separate PDFs (one job per PDF) and images (grouped into a batch job if >1 image, or single image job)
                val pdfUris = mutableListOf<Uri>()
                val imageUris = mutableListOf<Uri>()

                for (uri in uris) {
                    val mime = localStorage.resolveMimeType(uri)
                    val name = localStorage.resolveDisplayName(uri)
                    if (mime.contains("pdf", ignoreCase = true) || name.endsWith(".pdf", ignoreCase = true)) {
                        pdfUris.add(uri)
                    } else {
                        imageUris.add(uri)
                    }
                }

                for (pdfUri in pdfUris) {
                    val result = runCatching { createAndStartPdfJob(pdfUri) }
                    if (result.isFailure) {
                        val e = result.exceptionOrNull()
                        Log.e(TAG, "Failed to process PDF $pdfUri", e)
                        _errorMessage.value = "تعذر معالجة ملف PDF (${localStorage.resolveDisplayName(pdfUri)}): ${e?.localizedMessage ?: "خطأ غير معروف"}"
                    }
                }

                if (imageUris.isNotEmpty()) {
                    val result = runCatching { createAndStartImagesJob(imageUris) }
                    if (result.isFailure) {
                        val e = result.exceptionOrNull()
                        Log.e(TAG, "Failed to process images", e)
                        _errorMessage.value = "تعذر معالجة الصور: ${e?.localizedMessage ?: "خطأ غير معروف"}"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to enqueue documents", e)
                _errorMessage.value = e.localizedMessage ?: "تعذر قراءة الملفات المحددة"
            }
        }
    }

    private suspend fun createAndStartPdfJob(pdfUri: Uri) {
        val jobId = "job_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val displayName = localStorage.resolveDisplayName(pdfUri)
        val fileSize = localStorage.resolveFileSize(pdfUri)
        val mime = localStorage.resolveMimeType(pdfUri).ifBlank { "application/pdf" }

        val copiedPdf = localStorage.copySourceUriToJob(jobId, pdfUri, "source.pdf")
        val pageCount = preprocessor.getPdfPageCount(copiedPdf).coerceAtLeast(1)

        val job = ConversionJob(
            userId = currentUserId,
            title = displayName.substringBeforeLast('.').ifBlank { displayName }.take(150),
            sourceType = SourceType.PDF.name,
            sourceMimeType = mime,
            fileSizeBytes = fileSize,
            totalPages = pageCount.toLong(),
            processedPages = 0L,
            failedPages = 0L,
            status = JobStatus.QUEUED.name,
            detectedLanguages = emptyList(),
            averageConfidence = 0.0,
            reviewItemCount = 0L,
            localFolderId = jobId
        )

        repository.createJob(jobId, job).getOrThrow()

        val initialPages = (0 until pageCount).map { idx ->
            ReconstructedPage(
                userId = currentUserId,
                jobId = jobId,
                pageIndex = idx.toLong(),
                status = PageStatus.PENDING.name
            )
        }
        initialPages.forEach { page ->
            repository.upsertPage(jobId, pageDocId(page.pageIndex.toInt()), page)
        }
        localStorage.saveCheckpoint(
            jobId,
            JobCheckpoint(jobId, job.title, pageCount, emptyList(), emptyList(), paused = false)
        )
        _selectedJobId.value = jobId
        startJobProcessing(jobId, job.title, job.localFolderId, pageCount, onlyIndices = null)
    }

    private suspend fun createAndStartImagesJob(imageUris: List<Uri>) {
        val jobId = "job_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val firstName = localStorage.resolveDisplayName(imageUris.first())
        val title = if (imageUris.size == 1) {
            firstName.substringBeforeLast('.').ifBlank { firstName }
        } else {
            "${firstName.substringBeforeLast('.')} (+${imageUris.size - 1})"
        }
        var totalSize = 0L
        imageUris.forEachIndexed { idx, uri ->
            totalSize += localStorage.resolveFileSize(uri)
            localStorage.copySourceUriToJob(jobId, uri, "source_img_$idx.bin")
        }

        val job = ConversionJob(
            userId = currentUserId,
            title = title.take(150),
            sourceType = if (imageUris.size == 1) SourceType.IMAGE.name else SourceType.BATCH_IMAGES.name,
            sourceMimeType = localStorage.resolveMimeType(imageUris.first()),
            fileSizeBytes = totalSize,
            totalPages = imageUris.size.toLong(),
            processedPages = 0L,
            failedPages = 0L,
            status = JobStatus.QUEUED.name,
            detectedLanguages = emptyList(),
            averageConfidence = 0.0,
            reviewItemCount = 0L,
            localFolderId = jobId
        )

        repository.createJob(jobId, job).getOrThrow()
        for (idx in imageUris.indices) {
            val page = ReconstructedPage(
                userId = currentUserId,
                jobId = jobId,
                pageIndex = idx.toLong(),
                status = PageStatus.PENDING.name
            )
            repository.upsertPage(jobId, pageDocId(idx), page)
        }
        localStorage.saveCheckpoint(
            jobId,
            JobCheckpoint(jobId, job.title, imageUris.size, emptyList(), emptyList(), paused = false)
        )
        _selectedJobId.value = jobId
        startJobProcessing(jobId, job.title, job.localFolderId, imageUris.size, onlyIndices = null)
    }

    fun pauseJob(job: ConversionJob, pages: List<ReconstructedPage>) {
        val totalPages = validatedPageCount(job, "إيقاف المهمة وحفظ تقدمها") ?: return
        pauseFlags.getOrPut(job.id) { AtomicBoolean(false) }.set(true)
        activeJobCoroutines[job.id]?.cancel()
        activeJobCoroutines.remove(job.id)
        viewModelScope.launch {
            val validPages = pages.filter { it.pageIndex in 0 until totalPages.toLong() }
            val completed = validPages.filter {
                it.resolvedStatus() == PageStatus.COMPLETED || it.resolvedStatus() == PageStatus.NEEDS_REVIEW
            }.map { it.pageIndex.toInt() }
            val failed = validPages.filter { it.resolvedStatus() == PageStatus.FAILED }.map { it.pageIndex.toInt() }
            localStorage.saveCheckpoint(
                job.localFolderId,
                JobCheckpoint(job.id, job.title, totalPages, completed, failed, paused = true)
            )
            updateJobStats(job.id, validPages, totalPages, forceStatus = JobStatus.PAUSED)
            _statusMessage.value = "تم إيقاف المعالجة مؤقتاً وحفظ التقدم."
        }
    }

    fun resumeJob(job: ConversionJob, pages: List<ReconstructedPage>) {
        val totalPages = validatedPageCount(job, "استئناف المعالجة") ?: return
        val pendingOrFailed = pages
            .filter {
                it.pageIndex in 0 until totalPages.toLong() && (
                    it.resolvedStatus() == PageStatus.PENDING ||
                        it.resolvedStatus() == PageStatus.FAILED ||
                        it.resolvedStatus() == PageStatus.PROCESSING
                    )
            }
            .map { it.pageIndex.toInt() }
        val indices = if (pendingOrFailed.isNotEmpty()) pendingOrFailed else (0 until totalPages).toList()
        startJobProcessing(job.id, job.title, job.localFolderId, totalPages, onlyIndices = indices)
    }

    fun retryFailedPages(job: ConversionJob, pages: List<ReconstructedPage>) {
        val totalPages = validatedPageCount(job, "إعادة معالجة الصفحات") ?: return
        val validFailedIndices = pages
            .asSequence()
            .filter { it.pageIndex in 0 until totalPages.toLong() && it.resolvedStatus() == PageStatus.FAILED }
            .map { it.pageIndex.toInt() }
            .distinct()
            .toList()
        if (validFailedIndices.isEmpty()) {
            _statusMessage.value = "لا توجد صفحات فاشلة صالحة لإعادة معالجتها."
            return
        }
        startJobProcessing(job.id, job.title, job.localFolderId, totalPages, onlyIndices = validFailedIndices)
    }

    fun reprocessSinglePage(job: ConversionJob, pageIndex: Int) {
        val totalPages = validatedPageCount(job, "إعادة معالجة الصفحة") ?: return
        if (pageIndex !in 0 until totalPages) {
            _errorMessage.value = "رقم الصفحة خارج نطاق المستند."
            return
        }
        startJobProcessing(job.id, job.title, job.localFolderId, totalPages, onlyIndices = listOf(pageIndex))
    }

    private fun validatedPageCount(job: ConversionJob, action: String): Int? {
        if (job.totalPages !in 1L..Int.MAX_VALUE.toLong()) {
            _errorMessage.value = "لا يمكن $action: عدد صفحات المستند غير صالح (${job.totalPages})."
            return null
        }
        return job.totalPages.toInt()
    }

    private fun validatedPageIndex(job: ConversionJob, page: ReconstructedPage, action: String): Int? {
        val totalPages = validatedPageCount(job, action) ?: return null
        if (page.pageIndex !in 0 until totalPages.toLong()) {
            _errorMessage.value = "لا يمكن $action: رقم الصفحة خارج نطاق المستند."
            return null
        }
        return page.pageIndex.toInt()
    }

    private fun startJobProcessing(
        jobId: String,
        jobTitle: String,
        localFolderId: String,
        totalPages: Int,
        onlyIndices: List<Int>?
    ) {
        activeJobCoroutines[jobId]?.cancel()
        val pauseFlag = pauseFlags.getOrPut(jobId) { AtomicBoolean(false) }
        pauseFlag.set(false)

        // Lazy start guarantees the job reference is registered before the coroutine can reach finally.
        val coroutineJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val targetIndices = onlyIndices
                ?.asSequence()
                ?.filter { it in 0 until totalPages }
                ?.distinct()
                ?.toList()
                ?: (0 until totalPages).toList()
            val parallelism = userProfile.value.parallelPages.toInt().coerceIn(1, 4)
            val semaphore = Semaphore(parallelism)

            try {
                repository.updateJobProgress(
                    jobId = jobId,
                    processedPages = (totalPages - targetIndices.size).toLong().coerceAtLeast(0L),
                    failedPages = 0L,
                    status = JobStatus.PROCESSING,
                    detectedLanguages = emptyList(),
                    averageConfidence = 0.0,
                    reviewItemCount = 0L
                )

                // Chunk large PDFs into batches of 12 pages to stay resilient and persist checkpoints incrementally
                val batches = targetIndices.chunked(12)
                for (batch in batches) {
                    if (pauseFlag.get()) break
                    coroutineScope {
                        batch.map { pageIdx ->
                            async {
                                semaphore.withPermit {
                                    if (!pauseFlag.get()) {
                                        processSinglePage(jobId, localFolderId, pageIdx)
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                    // Refresh checkpoint & job metrics after each batch
                    val currentPages = getLatestPagesSnapshot(jobId, totalPages)
                    val completed = currentPages.filter {
                        it.resolvedStatus() == PageStatus.COMPLETED || it.resolvedStatus() == PageStatus.NEEDS_REVIEW
                    }.filter { it.pageIndex in 0 until totalPages.toLong() }
                        .map { it.pageIndex.toInt() }
                    val failed = currentPages.filter {
                        it.pageIndex in 0 until totalPages.toLong() && it.resolvedStatus() == PageStatus.FAILED
                    }.map { it.pageIndex.toInt() }
                    localStorage.saveCheckpoint(
                        localFolderId,
                        JobCheckpoint(jobId, jobTitle, totalPages, completed, failed, paused = pauseFlag.get())
                    )
                    updateJobStats(jobId, currentPages, totalPages, forceStatus = if (pauseFlag.get()) JobStatus.PAUSED else JobStatus.PROCESSING)
                }

                if (!pauseFlag.get()) {
                    val finalPages = getLatestPagesSnapshot(jobId, totalPages)
                    updateJobStats(jobId, finalPages, totalPages, forceStatus = null)
                    val avgConf = finalPages.filter { it.confidencePercent > 0 }.map { it.confidencePercent }
                        .average().takeIf { !it.isNaN() } ?: 0.0
                    repository.addHistoryEntry(
                        "hist_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                        ConversionHistoryEntry(
                            userId = currentUserId,
                            jobId = jobId,
                            jobTitle = jobTitle,
                            action = if (onlyIndices != null) HistoryAction.REPROCESSED.name else HistoryAction.CONVERTED.name,
                            pageCount = targetIndices.size.toLong(),
                            averageConfidence = avgConf
                        )
                    )
                    _statusMessage.value = "اكتملت معالجة المستند: $jobTitle"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Batch processing failed", e)
                _errorMessage.value = e.localizedMessage ?: "حدث خطأ أثناء معالجة الصفحات"
            } finally {
                // A cancelled predecessor may finish after a replacement job has been registered.
                // Remove only this coroutine so its cleanup cannot erase the newer active job.
                currentCoroutineContext()[Job]?.let { activeJobCoroutines.remove(jobId, it) }
            }
        }
        activeJobCoroutines[jobId] = coroutineJob
        coroutineJob.start()
    }

    private suspend fun processSinglePage(jobId: String, localFolderId: String, pageIndex: Int) {
        val pageId = pageDocId(pageIndex)
        repository.upsertPage(
            jobId,
            pageId,
            ReconstructedPage(
                userId = currentUserId,
                jobId = jobId,
                pageIndex = pageIndex.toLong(),
                status = PageStatus.PROCESSING.name
            )
        )

        var rawBmp: Bitmap? = null
        var uprightDeskewed: Bitmap? = null
        var ocrBmp: Bitmap? = null
        var payloadBmp: Bitmap? = null

        try {
            val pdfFile = localStorage.pageImageFile(localFolderId, "source.pdf")
            rawBmp = if (pdfFile.exists()) {
                preprocessor.renderPdfPage(pdfFile, pageIndex)
            } else {
                val imgFile = localStorage.pageImageFile(localFolderId, "source_img_$pageIndex.bin")
                preprocessor.decodeImageFile(imgFile)
            }

            val origFileName = "orig_p$pageIndex.png"
            localStorage.saveBitmapPng(localFolderId, origFileName, rawBmp)

            val prep = preprocessor.preprocessPage(
                sourceBitmap = rawBmp,
                autoDeskew = effectiveAutoDeskew(),
                autoEnhance = effectiveAutoEnhance()
            )
            uprightDeskewed = prep.deskewedColorBitmap
            ocrBmp = prep.ocrBitmap
            payloadBmp = preprocessor.scaleForGeminiPayload(ocrBmp)

            val analysis = ocrEngine.analyzePage(
                pageBitmap = payloadBmp,
                pageNumberOneBased = pageIndex + 1,
                languageHints = _languageHints.value,
                handwritingMode = effectiveHandwritingMode()
            )

            // Apply AI-detected 90/180/270 orientation correction if needed
            if (analysis.rotationDegrees != 0) {
                val rotated = preprocessor.rotateBitmap(uprightDeskewed, analysis.rotationDegrees.toFloat())
                if (rotated != uprightDeskewed) {
                    uprightDeskewed.recycle()
                    uprightDeskewed = rotated
                }
            }

            val enhFileName = "enh_p$pageIndex.png"
            localStorage.saveBitmapPng(localFolderId, enhFileName, uprightDeskewed)

            // Extract standalone image regions from the upright deskewed page bitmap
            val finalBlocks = analysis.blocks.mapIndexed { bIdx, blk ->
                if (blk.resolvedType() == BlockType.IMAGE_REGION) {
                    val cropBmp = preprocessor.cropNormalizedRegion(
                        uprightDeskewed,
                        blk.bboxTop.toInt(),
                        blk.bboxLeft.toInt(),
                        blk.bboxBottom.toInt(),
                        blk.bboxRight.toInt()
                    )
                    if (cropBmp != null) {
                        val cropName = "crop_p${pageIndex}_b${bIdx}.png"
                        try {
                            localStorage.saveBitmapPng(localFolderId, cropName, cropBmp)
                            blk.copy(imageCropFile = cropName)
                        } finally {
                            if (!cropBmp.isRecycled) cropBmp.recycle()
                        }
                    } else blk
                } else blk
            }

            val needsHumanReview = analysis.uncertainTokens.isNotEmpty() ||
                analysis.lostElements.isNotEmpty() ||
                finalBlocks.any { it.needsReview } ||
                analysis.overallConfidence < 78.0

            val pageRecord = ReconstructedPage(
                userId = currentUserId,
                jobId = jobId,
                pageIndex = pageIndex.toLong(),
                status = if (needsHumanReview) PageStatus.NEEDS_REVIEW.name else PageStatus.COMPLETED.name,
                detectedLanguage = analysis.detectedLanguages.joinToString(", ").ifBlank { analysis.primaryLanguage },
                rtlLayout = analysis.rtlPrimary,
                orientationDegrees = analysis.rotationDegrees.toLong(),
                skewAngleDegrees = prep.skewAngleDegrees,
                confidencePercent = analysis.overallConfidence,
                hasHandwriting = analysis.hasHandwriting,
                headerText = analysis.headerText,
                footerText = analysis.footerText,
                pageNumberText = analysis.pageNumberText,
                originalImageFile = origFileName,
                enhancedImageFile = enhFileName,
                blocks = finalBlocks,
                uncertainTokens = analysis.uncertainTokens,
                lostElements = analysis.lostElements
            )
            repository.upsertPage(jobId, pageId, pageRecord)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Page $pageIndex timed out", e)
            saveFailedPage(jobId, pageIndex, "انتهت مهلة تحليل الصفحة (60 ثانية). اضغط إعادة المعالجة.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Page $pageIndex failed", e)
            saveFailedPage(jobId, pageIndex, e.localizedMessage ?: "فشل تحليل الصفحة عبر Gemini Vision")
        } finally {
            rawBmp?.recycle()
            if (uprightDeskewed != rawBmp) uprightDeskewed?.recycle()
            if (ocrBmp != uprightDeskewed) ocrBmp?.recycle()
            if (payloadBmp != ocrBmp) payloadBmp?.recycle()
        }
    }

    private suspend fun saveFailedPage(jobId: String, pageIndex: Int, errorMessage: String) {
        val pageId = pageDocId(pageIndex)
        repository.upsertPage(
            jobId,
            pageId,
            ReconstructedPage(
                userId = currentUserId,
                jobId = jobId,
                pageIndex = pageIndex.toLong(),
                status = PageStatus.FAILED.name,
                errorMessage = errorMessage.take(450),
                originalImageFile = "orig_p$pageIndex.png"
            )
        )
    }

    private suspend fun getLatestPagesSnapshot(jobId: String, totalPages: Int): List<ReconstructedPage> {
        val state = selectedJobPagesState.value
        val cachedPages = if (jobId == _selectedJobId.value && state is UiState.Success) state.data else emptyList()
        // The StateFlow listener may lag behind writes made by the current batch.
        // Prefer fresh repository records so stale PENDING/PROCESSING rows cannot win.
        val fetchedPages = repository.fetchJobPagesOnce(currentUserId, jobId)
        return mergePageSnapshots(cachedPages, fetchedPages, totalPages)
    }

    private suspend fun updateJobStats(
        jobId: String,
        pages: List<ReconstructedPage>,
        totalPages: Int,
        forceStatus: JobStatus?
    ) {
        val validPages = pages
            .asSequence()
            .filter { it.pageIndex in 0 until totalPages.toLong() }
            .distinctBy { it.pageIndex }
            .toList()
        if (validPages.isEmpty()) return
        val completedCount = validPages.count {
            it.resolvedStatus() == PageStatus.COMPLETED || it.resolvedStatus() == PageStatus.NEEDS_REVIEW
        }.toLong()
        val failedCount = validPages.count { it.resolvedStatus() == PageStatus.FAILED }.toLong()
        val reviewCount = validPages.sumOf { p ->
            p.uncertainTokens.count { !it.resolved } +
                p.lostElements.size +
                p.blocks.count { it.needsReview }
        }.toLong()
        val langs = validPages.flatMap { it.detectedLanguage.split(",") }
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "unknown" }
            .distinct()
        val confidences = validPages.filter { it.confidencePercent > 0 }.map { it.confidencePercent }
        val avgConfidence = if (confidences.isNotEmpty()) confidences.average() else 0.0

        val accountedPages = completedCount + failedCount
        val derivedStatus = forceStatus ?: when {
            failedCount == totalPages.toLong() -> JobStatus.FAILED
            accountedPages < totalPages.toLong() -> JobStatus.PROCESSING
            failedCount > 0L || reviewCount > 0L -> JobStatus.NEEDS_REVIEW
            else -> JobStatus.COMPLETED
        }

        repository.updateJobProgress(
            jobId = jobId,
            processedPages = completedCount,
            failedPages = failedCount,
            status = derivedStatus,
            detectedLanguages = langs,
            averageConfidence = avgConfidence,
            reviewItemCount = reviewCount
        )
    }

    fun updateBlockText(job: ConversionJob, page: ReconstructedPage, blockId: String, newText: String) {
        val updatedBlocks = page.blocks.map { blk ->
            if (blk.blockId == blockId) blk.copy(text = newText, needsReview = false) else blk
        }
        saveEditedPage(job, page, updatedBlocks, page.uncertainTokens, page.rtlLayout, page.headerText, page.footerText, page.pageNumberText)
    }

    fun updateTableCell(
        job: ConversionJob,
        page: ReconstructedPage,
        blockId: String,
        rowIdx: Int,
        colIdx: Int,
        newValue: String
    ) {
        val updatedBlocks = page.blocks.map { blk ->
            if (blk.blockId == blockId) {
                val newRows = blk.tableRows.mapIndexed { r, row ->
                    if (r == rowIdx) {
                        val newCells = row.cells.toMutableList()
                        if (colIdx in newCells.indices) newCells[colIdx] = newValue
                        TableRowData(newCells)
                    } else row
                }
                blk.copy(tableRows = newRows, needsReview = false)
            } else blk
        }
        saveEditedPage(job, page, updatedBlocks, page.uncertainTokens, page.rtlLayout, page.headerText, page.footerText, page.pageNumberText)
    }

    fun toggleBlockRtl(job: ConversionJob, page: ReconstructedPage, blockId: String) {
        val updatedBlocks = page.blocks.map { blk ->
            if (blk.blockId == blockId) blk.copy(rtl = !blk.rtl) else blk
        }
        saveEditedPage(job, page, updatedBlocks, page.uncertainTokens, page.rtlLayout, page.headerText, page.footerText, page.pageNumberText)
    }

    fun togglePageRtl(job: ConversionJob, page: ReconstructedPage) {
        val nextRtl = !page.rtlLayout
        val updatedBlocks = page.blocks.map { it.copy(rtl = nextRtl) }
        saveEditedPage(job, page, updatedBlocks, page.uncertainTokens, nextRtl, page.headerText, page.footerText, page.pageNumberText)
    }

    fun updateHeaderFooter(
        job: ConversionJob,
        page: ReconstructedPage,
        header: String?,
        footer: String?,
        pageNumber: String?
    ) {
        saveEditedPage(
            job,
            page,
            page.blocks,
            page.uncertainTokens,
            page.rtlLayout,
            header?.takeIf { it.isNotBlank() },
            footer?.takeIf { it.isNotBlank() },
            pageNumber?.takeIf { it.isNotBlank() }
        )
    }

    fun acceptUncertainSuggestion(
        job: ConversionJob,
        page: ReconstructedPage,
        token: UncertainToken
    ) {
        if (token.suggestedCorrection.isBlank()) return
        val updatedBlocks = page.blocks.map { blk ->
            val replacedText = blk.text.replace(token.word, token.suggestedCorrection)
            val replacedRows = blk.tableRows.map { row ->
                TableRowData(row.cells.map { it.replace(token.word, token.suggestedCorrection) })
            }
            blk.copy(text = replacedText, tableRows = replacedRows)
        }
        val updatedTokens = page.uncertainTokens.map { t ->
            if (t.word == token.word && t.contextSnippet == token.contextSnippet) t.copy(resolved = true) else t
        }
        saveEditedPage(job, page, updatedBlocks, updatedTokens, page.rtlLayout, page.headerText, page.footerText, page.pageNumberText)
    }

    fun dismissUncertainToken(job: ConversionJob, page: ReconstructedPage, token: UncertainToken) {
        val updatedTokens = page.uncertainTokens.map { t ->
            if (t.word == token.word && t.contextSnippet == token.contextSnippet) t.copy(resolved = true) else t
        }
        saveEditedPage(job, page, page.blocks, updatedTokens, page.rtlLayout, page.headerText, page.footerText, page.pageNumberText)
    }

    private fun saveEditedPage(
        job: ConversionJob,
        page: ReconstructedPage,
        blocks: List<PageBlock>,
        tokens: List<UncertainToken>,
        rtlLayout: Boolean,
        headerText: String?,
        footerText: String?,
        pageNumberText: String?
    ) {
        val safePageIndex = validatedPageIndex(job, page, "حفظ تعديلات الصفحة") ?: return
        viewModelScope.launch {
            val stillNeedsReview = tokens.any { !it.resolved } ||
                page.lostElements.isNotEmpty() ||
                blocks.any { it.needsReview }
            val nextStatus = if (stillNeedsReview) PageStatus.NEEDS_REVIEW else PageStatus.COMPLETED
            val res = repository.updatePageContent(
                jobId = job.id,
                pageId = pageDocId(safePageIndex),
                status = nextStatus,
                rtlLayout = rtlLayout,
                headerText = headerText,
                footerText = footerText,
                pageNumberText = pageNumberText,
                blocks = blocks,
                uncertainTokens = tokens
            )
            if (res.isFailure) {
                _errorMessage.value = "تعذر حفظ التعديلات: ${res.exceptionOrNull()?.localizedMessage}"
            } else {
                _statusMessage.value = "تم حفظ التعديلات ومزامنتها."
            }
        }
    }

    fun proofreadCurrentPage(job: ConversionJob, page: ReconstructedPage) {
        val safePageIndex = validatedPageIndex(job, page, "تدقيق الصفحة") ?: return
        viewModelScope.launch {
            _isProofreading.value = true
            try {
                val suggestions = ocrEngine.proofreadPageForSuggestions(page)
                if (suggestions.isEmpty()) {
                    _statusMessage.value = "لم يتم العثور على أخطاء إملائية واضحة في هذه الصفحة."
                } else {
                    val existingWords = page.uncertainTokens.map { it.word }.toSet()
                    val merged = page.uncertainTokens + suggestions.filter { it.word !in existingWords }
                    repository.updatePageContent(
                        jobId = job.id,
                        pageId = pageDocId(safePageIndex),
                        status = PageStatus.NEEDS_REVIEW,
                        rtlLayout = page.rtlLayout,
                        headerText = page.headerText,
                        footerText = page.footerText,
                        pageNumberText = page.pageNumberText,
                        blocks = page.blocks,
                        uncertainTokens = merged
                    )
                    _statusMessage.value = "تم اقتراح ${suggestions.size} تصحيح للمراجعة اليدوية."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value = "تعذر تشغيل التدقيق الذكي: ${e.localizedMessage}"
            } finally {
                _isProofreading.value = false
            }
        }
    }

    fun exportDocument(job: ConversionJob, pages: List<ReconstructedPage>, format: ExportFormat) {
        viewModelScope.launch {
            _exportState.value = ExportUiState.Generating(format)
            try {
                require(job.totalPages in 1L..Int.MAX_VALUE.toLong()) {
                    "لا يمكن التصدير: عدد صفحات المستند غير صالح (${job.totalPages})."
                }
                val expectedPageCount = job.totalPages.toInt()
                require(pages.size == expectedPageCount) {
                    "لا يمكن التصدير: عدد الصفحات المحمّلة (${pages.size}) لا يطابق العدد المتوقع ($expectedPageCount)."
                }
                val orderedPages = pages.sortedBy { it.pageIndex }
                require(orderedPages.map { it.pageIndex }.distinct().size == expectedPageCount &&
                    orderedPages.map { it.pageIndex } == (0 until expectedPageCount).map { it.toLong() }) {
                    "لا يمكن التصدير: توجد صفحات مفقودة أو مكررة."
                }
                val incompletePages = orderedPages.filter {
                    it.resolvedStatus() == PageStatus.PENDING ||
                        it.resolvedStatus() == PageStatus.PROCESSING ||
                        it.resolvedStatus() == PageStatus.FAILED
                }
                require(incompletePages.isEmpty()) {
                    "لا يمكن التصدير: يجب إكمال معالجة جميع الصفحات أولاً. الصفحات غير المكتملة: " +
                        incompletePages.joinToString { (it.pageIndex + 1L).toString() }
                }

                val safeTitle = job.title.replace(Regex("[^\\p{L}\\p{N}_\\-]"), "_").ifBlank { "document" }
                val fileName = "${safeTitle}_${System.currentTimeMillis()}.${format.extension}"
                val outFile = localStorage.exportFile(fileName)
                exportEngine.exportDocument(
                    title = job.title,
                    pages = orderedPages,
                    format = format,
                    outputFile = outFile,
                    resolveCropFile = { cropName ->
                        localStorage.pageImageFile(job.localFolderId, cropName)
                    }
                )
                val uri = localStorage.getShareableUri(outFile)
                repository.addHistoryEntry(
                    "hist_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                    ConversionHistoryEntry(
                        userId = currentUserId,
                        jobId = job.id,
                        jobTitle = job.title,
                        action = HistoryAction.EXPORTED.name,
                        pageCount = orderedPages.size.toLong(),
                        averageConfidence = job.averageConfidence,
                        exportFormat = format.name,
                        exportedFileName = fileName
                    )
                )
                repository.updateJobProgress(
                    jobId = job.id,
                    processedPages = job.processedPages,
                    failedPages = job.failedPages,
                    status = job.resolvedStatus(),
                    detectedLanguages = job.detectedLanguages,
                    averageConfidence = job.averageConfidence,
                    reviewItemCount = job.reviewItemCount,
                    lastExportFormat = format.name
                )
                _exportState.value = ExportUiState.Ready(format, outFile, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                _exportState.value = ExportUiState.Error(e.localizedMessage ?: "فشل تصدير المستند")
            }
        }
    }

    fun saveExportToUserUri(sourceFile: File, destinationUri: Uri) {
        viewModelScope.launch {
            try {
                localStorage.copyExportToUri(sourceFile, destinationUri)
                _statusMessage.value = "تم حفظ الملف بنجاح."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value = "فشل الحفظ: ${e.localizedMessage}"
            }
        }
    }

    fun deleteJob(job: ConversionJob) {
        activeJobCoroutines[job.id]?.cancel()
        activeJobCoroutines.remove(job.id)
        viewModelScope.launch {
            repository.deleteJob(job.id)
            localStorage.deleteJobFolder(job.localFolderId)
            if (_selectedJobId.value == job.id) {
                _selectedJobId.value = null
            }
            _statusMessage.value = "تم حذف المستند."
        }
    }

    fun saveUserSettings(
        displayName: String,
        autoDeskew: Boolean,
        autoEnhance: Boolean,
        handwritingMode: Boolean,
        parallelPages: Long,
        defaultExportFormat: ExportFormat,
        preferredLanguages: List<String>
    ) {
        viewModelScope.launch {
            val res = repository.updateUserProfile(
                userId = currentUserId,
                displayName = displayName,
                autoDeskew = autoDeskew,
                autoEnhance = autoEnhance,
                handwritingMode = handwritingMode,
                parallelPages = parallelPages,
                defaultExportFormat = defaultExportFormat,
                preferredLanguages = preferredLanguages
            )
            if (res.isSuccess) {
                _statusMessage.value = "تم حفظ إعدادات التحويل بنجاح."
            } else {
                _errorMessage.value = "فشل حفظ الإعدادات: ${res.exceptionOrNull()?.localizedMessage}"
            }
        }
    }

    fun resolvePageImageFile(localFolderId: String, fileName: String?): File? {
        if (fileName.isNullOrBlank()) return null
        val f = localStorage.pageImageFile(localFolderId, fileName)
        return if (f.exists()) f else null
    }

    private fun pageDocId(pageIndex: Int): String = "page_$pageIndex"

    private fun unwrapFirestoreError(error: Throwable, opName: String): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w(TAG, "Firestore stream error ($opName)", root)
        return root
    }

    private companion object {
        const val TAG = "ConversionVM"
    }
}
