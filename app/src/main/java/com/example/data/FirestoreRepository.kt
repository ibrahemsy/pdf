package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.example.model.ConversionHistoryEntry
import com.example.model.ConversionJob
import com.example.model.ExportFormat
import com.example.model.JobStatus
import com.example.model.PageBlock
import com.example.model.PageStatus
import com.example.model.ReconstructedPage
import com.example.model.UncertainToken
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("يجب تسجيل الدخول بحساب Google قبل الوصول إلى قاعدة البيانات.")

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "عدم تطابق هوية المستخدم." }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(userId: String, displayName: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "عدم تطابق هوية المستخدم." }
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val profile = UserProfile(
                    userId = uid,
                    displayName = displayName.ifBlank { "مستخدم المستند الذكي" }
                )
                docRef.set(profile.toCreateMap(uid)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserProfile(
        userId: String,
        displayName: String,
        autoDeskew: Boolean,
        autoEnhance: Boolean,
        handwritingMode: Boolean,
        parallelPages: Long,
        defaultExportFormat: ExportFormat,
        preferredLanguages: List<String>
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid).update(
                mapOf(
                    "displayName" to displayName.trim().ifBlank { "مستخدم" }.take(80),
                    "autoDeskew" to autoDeskew,
                    "autoEnhance" to autoEnhance,
                    "handwritingMode" to handwritingMode,
                    "parallelPages" to parallelPages.coerceIn(1L, 4L),
                    "defaultExportFormat" to defaultExportFormat.name,
                    "preferredLanguages" to preferredLanguages.take(20),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeJobs(userId: String): Flow<List<ConversionJob>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/jobs"
        emitAll(
            db.collection("users").document(uid).collection("jobs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ConversionJob::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observePages(userId: String, jobId: String): Flow<List<ReconstructedPage>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/jobs/$jobId/pages"
        emitAll(
            db.collection("users").document(uid).collection("jobs").document(jobId)
                .collection("pages")
                .orderBy("pageIndex", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ReconstructedPage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun fetchJobPagesOnce(userId: String, jobId: String): List<ReconstructedPage> {
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val snap = db.collection("users").document(uid).collection("jobs").document(jobId)
                .collection("pages")
                .orderBy("pageIndex", Query.Direction.ASCENDING)
                .get()
                .await()
            snap.toObjects(ReconstructedPage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$userId/jobs/$jobId/pages")
            emptyList()
        }
    }

    fun observeHistory(userId: String): Flow<List<ConversionHistoryEntry>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/history"
        emitAll(
            db.collection("users").document(uid).collection("history")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ConversionHistoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun createJob(jobId: String, job: ConversionJob): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauth"}/jobs/$jobId"
        return try {
            val uid = requireUserId()
            require(jobId.isNotBlank())
            db.collection("users").document(uid).collection("jobs").document(jobId)
                .set(job.toCreateMap(uid))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateJobProgress(
        jobId: String,
        processedPages: Long,
        failedPages: Long,
        status: JobStatus,
        detectedLanguages: List<String>,
        averageConfidence: Double,
        reviewItemCount: Long,
        lastExportFormat: String? = null
    ): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauth"}/jobs/$jobId"
        return try {
            val uid = requireUserId()
            val updates = mutableMapOf<String, Any>(
                "processedPages" to processedPages.coerceIn(0L, 1000L),
                "failedPages" to failedPages.coerceIn(0L, 1000L),
                "status" to status.name,
                "detectedLanguages" to detectedLanguages.distinct().take(20),
                "averageConfidence" to averageConfidence.coerceIn(0.0, 100.0),
                "reviewItemCount" to reviewItemCount.coerceIn(0L, 5000L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (lastExportFormat != null) {
                updates["lastExportFormat"] = lastExportFormat.take(40)
            }
            db.collection("users").document(uid).collection("jobs").document(jobId)
                .update(updates)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertPage(jobId: String, pageId: String, page: ReconstructedPage): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauth"}/jobs/$jobId/pages/$pageId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("jobs").document(jobId)
                .collection("pages").document(pageId)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                docRef.set(page.toCreateMap(uid)).await()
            } else {
                val validOrientation = when (page.orientationDegrees.toInt()) {
                    90, 180, 270 -> page.orientationDegrees
                    else -> 0L
                }
                val updates = mutableMapOf<String, Any?>(
                    "status" to page.resolvedStatus().name,
                    "detectedLanguage" to page.detectedLanguage.take(40),
                    "rtlLayout" to page.rtlLayout,
                    "orientationDegrees" to validOrientation,
                    "skewAngleDegrees" to page.skewAngleDegrees.coerceIn(-45.0, 45.0),
                    "confidencePercent" to page.confidencePercent.coerceIn(0.0, 100.0),
                    "hasHandwriting" to page.hasHandwriting,
                    "headerText" to page.headerText?.take(500),
                    "footerText" to page.footerText?.take(500),
                    "pageNumberText" to page.pageNumberText?.take(40),
                    "errorMessage" to page.errorMessage?.take(500),
                    "originalImageFile" to page.originalImageFile?.take(200),
                    "enhancedImageFile" to page.enhancedImageFile?.take(200),
                    "blocks" to page.blocks.take(250).map { it.toMap() },
                    "uncertainTokens" to page.uncertainTokens.take(250).map { it.toMap() },
                    "lostElements" to page.lostElements.take(100),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                @Suppress("UNCHECKED_CAST")
                docRef.update(updates as Map<String, Any>).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePageContent(
        jobId: String,
        pageId: String,
        status: PageStatus,
        rtlLayout: Boolean,
        headerText: String?,
        footerText: String?,
        pageNumberText: String?,
        blocks: List<PageBlock>,
        uncertainTokens: List<UncertainToken>
    ): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauth"}/jobs/$jobId/pages/$pageId"
        return try {
            val uid = requireUserId()
            val updates = mutableMapOf<String, Any?>(
                "status" to status.name,
                "rtlLayout" to rtlLayout,
                "headerText" to headerText?.take(500),
                "footerText" to footerText?.take(500),
                "pageNumberText" to pageNumberText?.take(40),
                "blocks" to blocks.take(250).map { it.toMap() },
                "uncertainTokens" to uncertainTokens.take(250).map { it.toMap() },
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            @Suppress("UNCHECKED_CAST")
            db.collection("users").document(uid)
                .collection("jobs").document(jobId)
                .collection("pages").document(pageId)
                .update(updates as Map<String, Any>)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addHistoryEntry(entryId: String, entry: ConversionHistoryEntry): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauth"}/history/$entryId"
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid).collection("history").document(entryId)
                .set(entry.toCreateMap(uid))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteJob(jobId: String): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauth"}/jobs/$jobId"
        return try {
            val uid = requireUserId()
            val pagesSnap = db.collection("users").document(uid)
                .collection("jobs").document(jobId)
                .collection("pages").get().await()
            for (doc in pagesSnap.documents) {
                doc.reference.delete().await()
            }
            db.collection("users").document(uid)
                .collection("jobs").document(jobId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun handleFlowError(error: Throwable, op: OperationType, path: String, uid: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }
}
