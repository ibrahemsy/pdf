package com.example.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class PreprocessedPageResult(
    val deskewedColorBitmap: Bitmap,
    val ocrBitmap: Bitmap,
    val skewAngleDegrees: Double
)

class PageVisionPreprocessor {

    suspend fun getPdfPageCount(pdfFile: File): Int = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.pageCount
            }
        }
    }

    suspend fun renderPdfPage(pdfFile: File, pageIndex: Int, maxLongEdge: Int = 1800): Bitmap =
        withContext(Dispatchers.IO) {
            require(maxLongEdge > 0) { "maxLongEdge must be positive" }
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    require(pageIndex in 0 until renderer.pageCount) {
                        "رقم الصفحة خارج النطاق: $pageIndex"
                    }
                    renderer.openPage(pageIndex).use { page ->
                        val longestEdge = maxOf(page.width, page.height).coerceAtLeast(1)
                        val scale = minOf(
                            maxLongEdge.toFloat() / longestEdge.toFloat(),
                            2.5f
                        )
                        val width = (page.width * scale).roundToInt().coerceAtLeast(1)
                        val height = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }
            }
        }

    suspend fun decodeImageFile(imageFile: File, maxLongEdge: Int = 1800): Bitmap =
        withContext(Dispatchers.IO) {
            require(maxLongEdge > 0) { "maxLongEdge must be positive" }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
            val longEdge = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sampleSize = 1
            while (longEdge / sampleSize > maxLongEdge * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(imageFile.absolutePath, opts)
                ?: error("تعذر فك تشفير الصورة: ${imageFile.name}")
            val scaled = scaleDownIfNeeded(raw, maxLongEdge)
            if (scaled !== raw) raw.recycle()
            scaled
        }

    suspend fun preprocessPage(
        sourceBitmap: Bitmap,
        autoDeskew: Boolean,
        autoEnhance: Boolean
    ): PreprocessedPageResult = withContext(Dispatchers.Default) {
        val skew = if (autoDeskew) estimateSkewAngle(sourceBitmap) else 0.0
        val deskewed = if (kotlin.math.abs(skew) >= 0.4) {
            rotateBitmap(sourceBitmap, -skew.toFloat())
        } else {
            sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val ocrReady = if (autoEnhance) {
            enhanceDocumentContrast(deskewed)
        } else {
            deskewed.copy(Bitmap.Config.ARGB_8888, false)
        }

        PreprocessedPageResult(
            deskewedColorBitmap = deskewed,
            ocrBitmap = ocrReady,
            skewAngleDegrees = skew
        )
    }

    fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun cropNormalizedRegion(
        bitmap: Bitmap,
        top: Int,
        left: Int,
        bottom: Int,
        right: Int
    ): Bitmap? {
        // Android's coerceIn throws when the bitmap is smaller than the requested bounds.
        // Tiny images cannot produce a useful crop, so reject them without throwing.
        if (bitmap.width < 16 || bitmap.height < 16 || bitmap.isRecycled) return null

        val safeLeft = ((left.coerceIn(0, 999) / 1000f) * bitmap.width).roundToInt()
            .coerceIn(0, bitmap.width - 2)
        val safeTop = ((top.coerceIn(0, 999) / 1000f) * bitmap.height).roundToInt()
            .coerceIn(0, bitmap.height - 2)
        val safeRight = ((right.coerceIn(1, 1000) / 1000f) * bitmap.width).roundToInt()
            .coerceIn(safeLeft + 2, bitmap.width)
        val safeBottom = ((bottom.coerceIn(1, 1000) / 1000f) * bitmap.height).roundToInt()
            .coerceIn(safeTop + 2, bitmap.height)
        val w = safeRight - safeLeft
        val h = safeBottom - safeTop
        if (w < 16 || h < 16) return null
        return Bitmap.createBitmap(bitmap, safeLeft, safeTop, w, h)
    }

    fun scaleForGeminiPayload(bitmap: Bitmap, maxLongEdge: Int = 1536): Bitmap {
        require(maxLongEdge > 0) { "maxLongEdge must be positive" }
        require(!bitmap.isRecycled) { "bitmap is recycled" }
        return scaleDownIfNeeded(bitmap, maxLongEdge)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxLongEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxLongEdge) return bitmap
        val ratio = maxLongEdge.toFloat() / longest.toFloat()
        val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    /**
     * Estimates document tilt (-5.0 to +5.0 degrees) using horizontal projection profile variance
     * on a downscaled binarized ink map. Text lines aligned horizontally maximize row-sum variance.
     */
    private fun estimateSkewAngle(bitmap: Bitmap): Double {
        val targetWidth = 320
        val ratio = targetWidth.toFloat() / bitmap.width.coerceAtLeast(1).toFloat()
        val targetHeight = (bitmap.height * ratio).roundToInt().coerceIn(80, 480)
        val small = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)

        try {
            val pixels = IntArray(targetWidth * targetHeight)
            small.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)

            var lumSum = 0L
            val lum = IntArray(pixels.size)
            for (i in pixels.indices) {
                val c = pixels[i]
                val l = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                lum[i] = l
                lumSum += l
            }

            val threshold = ((lumSum / pixels.size.coerceAtLeast(1)) * 0.82).toInt().coerceIn(40, 210)
            var inkCount = 0
            var sampledCount = 0
            for (y in 0 until targetHeight step 2) {
                for (x in 0 until targetWidth step 2) {
                    sampledCount++
                    if (lum[y * targetWidth + x] < threshold) inkCount++
                }
            }

            // Blank pages, near-solid images, and sparse noise do not provide a reliable text-line signal.
            if (inkCount < 20 || inkCount > sampledCount * 0.75) return 0.0

            var bestAngle = 0.0
            var bestVariance = -1.0
            val cx = targetWidth / 2.0
            val cy = targetHeight / 2.0

            var angle = -5.0
            while (angle <= 5.01) {
                val rad = Math.toRadians(angle)
                val sinA = sin(rad)
                val cosA = cos(rad)
                val rowCounts = IntArray(targetHeight)

                var y = 0
                while (y < targetHeight) {
                    var x = 0
                    val rowOffset = y * targetWidth
                    while (x < targetWidth) {
                        if (lum[rowOffset + x] < threshold) {
                            val ry = ((x - cx) * sinA + (y - cy) * cosA + cy).roundToInt()
                            if (ry in 0 until targetHeight) rowCounts[ry]++
                        }
                        x += 2
                    }
                    y += 2
                }

                val mean = rowCounts.sum().toDouble() / targetHeight.toDouble()
                var variance = 0.0
                for (count in rowCounts) {
                    val diff = count - mean
                    variance += diff * diff
                }

                if (variance > bestVariance) {
                    bestVariance = variance
                    bestAngle = angle
                }
                angle += 0.5
            }

            if (bestVariance <= 0.0) return 0.0
            return (bestAngle * 10.0).roundToInt() / 10.0
        } finally {
            if (small !== bitmap) small.recycle()
        }
    }

    /**
     * Enhances scan legibility by boosting local contrast and lifting paper background toward white
     * while preserving ink edges for Gemini Vision OCR.
     */
    private fun enhanceDocumentContrast(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val contrast = 1.24f
        val translate = (-0.5f * contrast + 0.5f) * 255f + 12f
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }
}
