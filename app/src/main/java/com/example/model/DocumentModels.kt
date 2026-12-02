package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val arabicLabel: String,
    val badge: String
) {
    DOCX(
        extension = "docx",
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        arabicLabel = "مستند Word قابل للتحرير",
        badge = "DOCX"
    ),
    XLSX(
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        arabicLabel = "جداول Excel حقيقية",
        badge = "XLSX"
    ),
    PPTX(
        extension = "pptx",
        mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        arabicLabel = "عرض PowerPoint قابل للتحرير",
        badge = "PPTX"
    ),
    HTML(
        extension = "html",
        mimeType = "text/html",
        arabicLabel = "صفحة HTML متجاوبة",
        badge = "HTML"
    ),
    TXT(
        extension = "txt",
        mimeType = "text/plain",
        arabicLabel = "نص صافي UTF-8",
        badge = "TXT"
    ),
    CSV(
        extension = "csv",
        mimeType = "text/csv",
        arabicLabel = "بيانات جدولية CSV",
        badge = "CSV"
    ),
    PDF_SEARCHABLE(
        extension = "pdf",
        mimeType = "application/pdf",
        arabicLabel = "PDF قابل للبحث والتحديد",
        badge = "PDF"
    );

    companion object {
        fun safeValueOf(raw: String?): ExportFormat =
            entries.firstOrNull { it.name == raw } ?: DOCX
    }
}

enum class JobStatus(val arabicLabel: String) {
    QUEUED("في الانتظار"),
    PROCESSING("جارٍ التحليل"),
    PAUSED("متوقف مؤقتاً"),
    COMPLETED("مكتمل"),
    NEEDS_REVIEW("يحتاج مراجعة"),
    FAILED("فشل");

    companion object {
        fun safeValueOf(raw: String?): JobStatus =
            entries.firstOrNull { it.name == raw } ?: QUEUED
    }
}

enum class PageStatus(val arabicLabel: String) {
    PENDING("قيد الانتظار"),
    PROCESSING("جارٍ المسح"),
    COMPLETED("مكتمل"),
    NEEDS_REVIEW("مراجعة مطلوبة"),
    FAILED("فشلت المعالجة");

    companion object {
        fun safeValueOf(raw: String?): PageStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class SourceType {
    PDF, IMAGE, BATCH_IMAGES;

    companion object {
        fun safeValueOf(raw: String?): SourceType =
            entries.firstOrNull { it.name == raw } ?: PDF
    }
}

enum class HistoryAction(val arabicLabel: String) {
    CONVERTED("تم التحويل"),
    EXPORTED("تم التصدير"),
    REPROCESSED("إعادة معالجة"),
    EDITED("تعديل يدوي");

    companion object {
        fun safeValueOf(raw: String?): HistoryAction =
            entries.firstOrNull { it.name == raw } ?: CONVERTED
    }
}

enum class BlockType(val arabicLabel: String) {
    HEADING_1("عنوان رئيسي"),
    HEADING_2("عنوان فرعي"),
    HEADING_3("عنوان ثانوي"),
    PARAGRAPH("فقرة نصية"),
    LIST_ITEM("عنصر قائمة"),
    TABLE("جدول بيانات"),
    IMAGE_REGION("صورة مستخرجة"),
    CHART_DATA("مخطط / رسم بياني"),
    HANDWRITTEN_NOTE("خط يد"),
    UNRECOGNIZED_ELEMENT("عنصر للمراجعة");

    companion object {
        fun safeValueOf(raw: String?): BlockType =
            entries.firstOrNull { it.name == raw } ?: PARAGRAPH
    }
}

enum class BlockAlignment {
    START, CENTER, END, JUSTIFY;

    companion object {
        fun safeValueOf(raw: String?): BlockAlignment =
            entries.firstOrNull { it.name == raw } ?: START
    }
}

@Keep
@IgnoreExtraProperties
data class TableRowData(
    val cells: List<String> = emptyList()
) {
    fun toMap(): Map<String, Any> = mapOf("cells" to cells)
}

@Keep
@IgnoreExtraProperties
data class PageBlock(
    val blockId: String = "",
    val blockType: String = BlockType.PARAGRAPH.name,
    val text: String = "",
    val alignment: String = BlockAlignment.START.name,
    val rtl: Boolean = false,
    val fontScale: Double = 1.0,
    val textColorHex: String = "#0F172A",
    val confidence: Double = 95.0,
    val bboxTop: Long = 0L,
    val bboxLeft: Long = 0L,
    val bboxBottom: Long = 100L,
    val bboxRight: Long = 1000L,
    val tableRows: List<TableRowData> = emptyList(),
    val chartSeriesTitle: String = "",
    val imageCropFile: String = "",
    val needsReview: Boolean = false,
    val reviewReason: String = ""
) {
    fun resolvedType(): BlockType = BlockType.safeValueOf(blockType)
    fun resolvedAlignment(): BlockAlignment = BlockAlignment.safeValueOf(alignment)

    fun toMap(): Map<String, Any> = mapOf(
        "blockId" to blockId,
        "blockType" to blockType,
        "text" to text.take(15000),
        "alignment" to alignment,
        "rtl" to rtl,
        "fontScale" to fontScale.coerceIn(0.5, 4.0),
        "textColorHex" to textColorHex.ifBlank { "#0F172A" },
        "confidence" to confidence.coerceIn(0.0, 100.0),
        "bboxTop" to bboxTop.coerceIn(0L, 1000L),
        "bboxLeft" to bboxLeft.coerceIn(0L, 1000L),
        "bboxBottom" to bboxBottom.coerceIn(0L, 1000L),
        "bboxRight" to bboxRight.coerceIn(0L, 1000L),
        "tableRows" to tableRows.map { it.toMap() },
        "chartSeriesTitle" to chartSeriesTitle,
        "imageCropFile" to imageCropFile,
        "needsReview" to needsReview,
        "reviewReason" to reviewReason
    )
}

@Keep
@IgnoreExtraProperties
data class UncertainToken(
    val word: String = "",
    val confidence: Double = 0.0,
    val suggestedCorrection: String = "",
    val contextSnippet: String = "",
    val bboxTop: Long = 0L,
    val bboxLeft: Long = 0L,
    val bboxBottom: Long = 0L,
    val bboxRight: Long = 0L,
    val resolved: Boolean = false
) {
    fun toMap(): Map<String, Any> = mapOf(
        "word" to word,
        "confidence" to confidence.coerceIn(0.0, 100.0),
        "suggestedCorrection" to suggestedCorrection,
        "contextSnippet" to contextSnippet,
        "bboxTop" to bboxTop.coerceIn(0L, 1000L),
        "bboxLeft" to bboxLeft.coerceIn(0L, 1000L),
        "bboxBottom" to bboxBottom.coerceIn(0L, 1000L),
        "bboxRight" to bboxRight.coerceIn(0L, 1000L),
        "resolved" to resolved
    )
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "مستخدم المستند الذكي",
    val autoDeskew: Boolean = true,
    val autoEnhance: Boolean = true,
    val handwritingMode: Boolean = false,
    val parallelPages: Long = 3L,
    val defaultExportFormat: String = ExportFormat.DOCX.name,
    val preferredLanguages: List<String> = listOf("ar", "en"),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "displayName" to displayName.trim().ifBlank { "مستخدم" }.take(80),
        "autoDeskew" to autoDeskew,
        "autoEnhance" to autoEnhance,
        "handwritingMode" to handwritingMode,
        "parallelPages" to parallelPages.coerceIn(1L, 4L),
        "defaultExportFormat" to ExportFormat.safeValueOf(defaultExportFormat).name,
        "preferredLanguages" to preferredLanguages.take(20),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class ConversionJob(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val sourceType: String = SourceType.PDF.name,
    val sourceMimeType: String = "application/pdf",
    val fileSizeBytes: Long = 0L,
    val totalPages: Long = 1L,
    val processedPages: Long = 0L,
    val failedPages: Long = 0L,
    val status: String = JobStatus.QUEUED.name,
    val detectedLanguages: List<String> = emptyList(),
    val averageConfidence: Double = 0.0,
    val reviewItemCount: Long = 0L,
    val localFolderId: String = "",
    val lastExportFormat: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedStatus(): JobStatus = JobStatus.safeValueOf(status)
    fun resolvedSourceType(): SourceType = SourceType.safeValueOf(sourceType)

    fun toCreateMap(uid: String): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "title" to title.trim().ifBlank { "مستند بدون عنوان" }.take(160),
            "sourceType" to resolvedSourceType().name,
            "sourceMimeType" to sourceMimeType.ifBlank { "application/pdf" }.take(100),
            "fileSizeBytes" to fileSizeBytes.coerceAtLeast(0L),
            "totalPages" to totalPages.coerceIn(1L, 1000L),
            "processedPages" to processedPages.coerceIn(0L, 1000L),
            "failedPages" to failedPages.coerceIn(0L, 1000L),
            "status" to resolvedStatus().name,
            "detectedLanguages" to detectedLanguages.take(20),
            "averageConfidence" to averageConfidence.coerceIn(0.0, 100.0),
            "reviewItemCount" to reviewItemCount.coerceIn(0L, 5000L),
            "localFolderId" to localFolderId.take(128),
            "lastExportFormat" to lastExportFormat?.take(40),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class ReconstructedPage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val jobId: String = "",
    val pageIndex: Long = 0L,
    val status: String = PageStatus.PENDING.name,
    val detectedLanguage: String = "",
    val rtlLayout: Boolean = false,
    val orientationDegrees: Long = 0L,
    val skewAngleDegrees: Double = 0.0,
    val confidencePercent: Double = 0.0,
    val hasHandwriting: Boolean = false,
    val headerText: String? = null,
    val footerText: String? = null,
    val pageNumberText: String? = null,
    val errorMessage: String? = null,
    val originalImageFile: String? = null,
    val enhancedImageFile: String? = null,
    val blocks: List<PageBlock> = emptyList(),
    val uncertainTokens: List<UncertainToken> = emptyList(),
    val lostElements: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedStatus(): PageStatus = PageStatus.safeValueOf(status)

    fun toCreateMap(uid: String): Map<String, Any> {
        val validOrientation = when (orientationDegrees.toInt()) {
            90, 180, 270 -> orientationDegrees
            else -> 0L
        }
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "jobId" to jobId.take(128),
            "pageIndex" to pageIndex.coerceIn(0L, 999L),
            "status" to resolvedStatus().name,
            "detectedLanguage" to detectedLanguage.take(40),
            "rtlLayout" to rtlLayout,
            "orientationDegrees" to validOrientation,
            "skewAngleDegrees" to skewAngleDegrees.coerceIn(-45.0, 45.0),
            "confidencePercent" to confidencePercent.coerceIn(0.0, 100.0),
            "hasHandwriting" to hasHandwriting,
            "headerText" to headerText?.take(500),
            "footerText" to footerText?.take(500),
            "pageNumberText" to pageNumberText?.take(40),
            "errorMessage" to errorMessage?.take(500),
            "originalImageFile" to originalImageFile?.take(200),
            "enhancedImageFile" to enhancedImageFile?.take(200),
            "blocks" to blocks.take(250).map { it.toMap() },
            "uncertainTokens" to uncertainTokens.take(250).map { it.toMap() },
            "lostElements" to lostElements.take(100),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class ConversionHistoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val jobId: String = "",
    val jobTitle: String = "",
    val action: String = HistoryAction.CONVERTED.name,
    val pageCount: Long = 1L,
    val averageConfidence: Double = 0.0,
    val exportFormat: String? = null,
    val exportedFileName: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun resolvedAction(): HistoryAction = HistoryAction.safeValueOf(action)

    fun toCreateMap(uid: String): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "jobId" to jobId.take(128),
            "jobTitle" to jobTitle.trim().ifBlank { "مستند" }.take(160),
            "action" to resolvedAction().name,
            "pageCount" to pageCount.coerceIn(0L, 1000L),
            "averageConfidence" to averageConfidence.coerceIn(0.0, 100.0),
            "exportFormat" to exportFormat?.take(40),
            "exportedFileName" to exportedFileName?.take(200),
            "createdAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}
