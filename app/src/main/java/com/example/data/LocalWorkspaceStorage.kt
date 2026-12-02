package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@JsonClass(generateAdapter = true)
data class JobCheckpoint(
    val jobId: String,
    val title: String,
    val totalPages: Int,
    val completedPageIndices: List<Int>,
    val failedPageIndices: List<Int>,
    val paused: Boolean
)

class LocalWorkspaceStorage(private val context: Context) {
    private val jobsRoot = File(context.filesDir, "jobs").apply { mkdirs() }
    private val exportsRoot = File(context.filesDir, "exports").apply { mkdirs() }

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val checkpointAdapter = moshi.adapter(JobCheckpoint::class.java)

    fun jobFolder(localFolderId: String): File =
        File(jobsRoot, localFolderId).apply { mkdirs() }

    fun exportFile(fileName: String): File =
        File(exportsRoot, fileName)

    fun pageImageFile(localFolderId: String, fileName: String): File =
        File(jobFolder(localFolderId), fileName)

    suspend fun saveBitmapPng(localFolderId: String, fileName: String, bitmap: Bitmap): File =
        withContext(Dispatchers.IO) {
            val outFile = pageImageFile(localFolderId, fileName)
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            outFile
        }

    suspend fun loadBitmap(localFolderId: String, fileName: String?): Bitmap? =
        withContext(Dispatchers.IO) {
            if (fileName.isNullOrBlank()) return@withContext null
            val f = pageImageFile(localFolderId, fileName)
            if (!f.exists()) return@withContext null
            BitmapFactory.decodeFile(f.absolutePath)
        }

    suspend fun copySourceUriToJob(localFolderId: String, uri: Uri, targetFileName: String): File =
        withContext(Dispatchers.IO) {
            val outFile = pageImageFile(localFolderId, targetFileName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("تعذر قراءة الملف المحدد")
            outFile
        }

    fun resolveDisplayName(uri: Uri): String {
        var name: String? = null
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(idx)
            }
        }
        return name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "document_${System.currentTimeMillis()}"
    }

    fun resolveFileSize(uri: Uri): Long {
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (idx >= 0 && cursor.moveToFirst()) {
                size = cursor.getLong(idx)
            }
        }
        return size
    }

    fun resolveMimeType(uri: Uri): String =
        context.contentResolver.getType(uri) ?: "application/octet-stream"

    suspend fun saveCheckpoint(localFolderId: String, checkpoint: JobCheckpoint) =
        withContext(Dispatchers.IO) {
            val f = File(jobFolder(localFolderId), "checkpoint.json")
            f.writeText(checkpointAdapter.toJson(checkpoint), Charsets.UTF_8)
        }

    suspend fun loadCheckpoint(localFolderId: String): JobCheckpoint? =
        withContext(Dispatchers.IO) {
            val f = File(jobFolder(localFolderId), "checkpoint.json")
            if (!f.exists()) return@withContext null
            runCatching { checkpointAdapter.fromJson(f.readText(Charsets.UTF_8)) }.getOrNull()
        }

    fun getShareableUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    suspend fun copyExportToUri(sourceFile: File, destinationUri: Uri) =
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("تعذر الحفظ إلى المسار المحدد")
        }

    suspend fun deleteJobFolder(localFolderId: String) =
        withContext(Dispatchers.IO) {
            File(jobsRoot, localFolderId).deleteRecursively()
        }
}
