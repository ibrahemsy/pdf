package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.core.app.ApplicationProvider
import com.example.export.DocumentExportEngine
import com.example.model.BlockAlignment
import com.example.model.BlockType
import com.example.model.ExportFormat
import com.example.model.PageBlock
import com.example.model.PageStatus
import com.example.model.ReconstructedPage
import com.example.model.TableRowData
import com.example.vision.PageVisionPreprocessor
import com.example.viewmodel.mergePageSnapshots
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [ShadowTestPdfDocument::class])
class DocumentPipelineAcceptanceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val exportEngine = DocumentExportEngine()
    private val preprocessor = PageVisionPreprocessor()

    @Test
    fun `acceptance 1 - scanned multi-page book exports real editable DOCX and Searchable PDF`() = runTest {
        val pages = (0 until 3).map { idx ->
            ReconstructedPage(
                jobId = "acc_book",
                pageIndex = idx.toLong(),
                status = PageStatus.COMPLETED.name,
                detectedLanguage = "en",
                rtlLayout = false,
                confidencePercent = 94.5,
                headerText = "Chapter ${idx + 1}",
                pageNumberText = "${idx + 1}",
                blocks = listOf(
                    PageBlock(
                        blockId = "h_$idx",
                        blockType = BlockType.HEADING_1.name,
                        text = "Chapter ${idx + 1}: Optical Reconstruction",
                        confidence = 97.0
                    ),
                    PageBlock(
                        blockId = "p_$idx",
                        blockType = BlockType.PARAGRAPH.name,
                        text = "Every paragraph on page ${idx + 1} is reconstructed as selectable text.",
                        confidence = 93.0
                    )
                )
            )
        }

        val outDocx = File(context.cacheDir, "scanned_book.docx")
        exportEngine.exportDocument("Scanned Book", pages, ExportFormat.DOCX, outDocx) { null }
        val xml = readZipEntryText(outDocx, "word/document.xml")

        assertTrue(xml.contains("Chapter 1: Optical Reconstruction"))
        assertTrue(xml.contains("Every paragraph on page 3 is reconstructed as selectable text."))
        assertTrue(xml.contains("<w:br w:type=\"page\"/>"))

        val outPdf = File(context.cacheDir, "scanned_book_searchable.pdf")
        exportEngine.exportDocument("Scanned Book", pages, ExportFormat.PDF_SEARCHABLE, outPdf) { null }
        assertTrue(outPdf.exists() && outPdf.length() > 500L)
    }

    @Test
    fun `acceptance 2 - Arabic RTL book preserves bidi direction and editable Arabic text in DOCX and HTML`() = runTest {
        val arabicPage = ReconstructedPage(
            jobId = "acc_ar",
            pageIndex = 0L,
            status = PageStatus.COMPLETED.name,
            detectedLanguage = "ar",
            rtlLayout = true,
            confidencePercent = 96.2,
            headerText = "الكتاب العربي المصور",
            pageNumberText = "١",
            blocks = listOf(
                PageBlock(
                    blockId = "ar_h1",
                    blockType = BlockType.HEADING_1.name,
                    text = "مقدمة في معالجة الوثائق العربية",
                    rtl = true,
                    alignment = BlockAlignment.START.name
                ),
                PageBlock(
                    blockId = "ar_p1",
                    blockType = BlockType.PARAGRAPH.name,
                    text = "يتم إعادة بناء النصوص العربية من اليمين إلى اليسار كفقرات حقيقية قابلة للتحرير.",
                    rtl = true,
                    alignment = BlockAlignment.JUSTIFY.name
                )
            )
        )

        val outDocx = File(context.cacheDir, "arabic_book.docx")
        exportEngine.exportDocument("كتاب عربي", listOf(arabicPage), ExportFormat.DOCX, outDocx) { null }
        val docXml = readZipEntryText(outDocx, "word/document.xml")

        assertTrue(docXml.contains("<w:bidi/>"))
        assertTrue(docXml.contains("<w:rtl/>"))
        assertTrue(docXml.contains("مقدمة في معالجة الوثائق العربية"))
        assertTrue(docXml.contains("قابل"))

        val outHtml = File(context.cacheDir, "arabic_book.html")
        exportEngine.exportDocument("كتاب عربي", listOf(arabicPage), ExportFormat.HTML, outHtml) { null }
        val html = outHtml.readText(Charsets.UTF_8)
        assertTrue(html.contains("dir=\"rtl\""))
        assertTrue(html.contains("مقدمة في معالجة الوثائق العربية"))
    }

    @Test
    fun `acceptance 3 - Russian Cyrillic scanned book preserves UTF-8 Cyrillic in DOCX PPTX TXT`() = runTest {
        val russianPage = ReconstructedPage(
            jobId = "acc_ru",
            pageIndex = 0L,
            status = PageStatus.COMPLETED.name,
            detectedLanguage = "ru",
            rtlLayout = false,
            confidencePercent = 95.0,
            blocks = listOf(
                PageBlock(
                    blockId = "ru_h1",
                    blockType = BlockType.HEADING_1.name,
                    text = "Глава 1. Распознавание документов",
                    rtl = false
                ),
                PageBlock(
                    blockId = "ru_p1",
                    blockType = BlockType.PARAGRAPH.name,
                    text = "Все кириллические символы сохраняются как редактируемый текст.",
                    rtl = false
                )
            )
        )

        val outDocx = File(context.cacheDir, "russian_book.docx")
        exportEngine.exportDocument("Русская книга", listOf(russianPage), ExportFormat.DOCX, outDocx) { null }
        val docXml = readZipEntryText(outDocx, "word/document.xml")
        assertTrue(docXml.contains("Глава 1. Распознавание документов"))

        val outPptx = File(context.cacheDir, "russian_book.pptx")
        exportEngine.exportDocument("Русская книга", listOf(russianPage), ExportFormat.PPTX, outPptx) { null }
        val slideXml = readZipEntryText(outPptx, "ppt/slides/slide1.xml")
        assertTrue(slideXml.contains("Глава 1. Распознавание документов"))

        val outTxt = File(context.cacheDir, "russian_book.txt")
        exportEngine.exportDocument("Русская книга", listOf(russianPage), ExportFormat.TXT, outTxt) { null }
        assertTrue(outTxt.readText(Charsets.UTF_8).contains("редактируемый текст"))
    }

    @Test
    fun `acceptance 4 - German document with structured tables builds real editable DOCX tables XLSX and CSV`() = runTest {
        val germanPage = ReconstructedPage(
            jobId = "acc_de",
            pageIndex = 0L,
            status = PageStatus.COMPLETED.name,
            detectedLanguage = "de",
            rtlLayout = false,
            confidencePercent = 97.4,
            blocks = listOf(
                PageBlock(
                    blockId = "de_h1",
                    blockType = BlockType.HEADING_2.name,
                    text = "Quartalsbericht Finanzübersicht"
                ),
                PageBlock(
                    blockId = "de_tbl",
                    blockType = BlockType.TABLE.name,
                    tableRows = listOf(
                        TableRowData(listOf("Kategorie", "Betrag EUR", "Status")),
                        TableRowData(listOf("Forschung", "42.500 €", "Genehmigt")),
                        TableRowData(listOf("Infrastruktur", "18.900 €", "Offen"))
                    )
                )
            )
        )

        val outDocx = File(context.cacheDir, "german_tables.docx")
        exportEngine.exportDocument("Finanzbericht", listOf(germanPage), ExportFormat.DOCX, outDocx) { null }
        val docXml = readZipEntryText(outDocx, "word/document.xml")
        assertTrue(docXml.contains("<w:tbl>"))
        assertTrue(docXml.contains("<w:tc>"))
        assertTrue(docXml.contains("Forschung"))
        assertTrue(docXml.contains("42.500 €"))

        val outXlsx = File(context.cacheDir, "german_tables.xlsx")
        exportEngine.exportDocument("Finanzbericht", listOf(germanPage), ExportFormat.XLSX, outXlsx) { null }
        val sheetXml = readZipEntryText(outXlsx, "xl/worksheets/sheet1.xml")
        assertTrue(sheetXml.contains("Quartalsbericht") || sheetXml.contains("Forschung"))
        assertTrue(sheetXml.contains("42.500 €"))

        val outCsv = File(context.cacheDir, "german_tables.csv")
        exportEngine.exportDocument("Finanzbericht", listOf(germanPage), ExportFormat.CSV, outCsv) { null }
        val csvText = outCsv.readText(Charsets.UTF_8)
        assertTrue(csvText.contains("\"Forschung\",\"42.500 €\",\"Genehmigt\""))
    }

    @Test
    fun `acceptance 5 - mixed text tables and cropped figures embeds standalone image without page background`() = runTest {
        // Create synthetic bitmap with an embedded chart/figure and test preprocessing + cropping
        val pageBitmap = Bitmap.createBitmap(800, 1000, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(pageBitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLUE; style = Paint.Style.FILL }
        canvas.drawRect(100f, 300f, 700f, 650f, paint)

        val prep = preprocessor.preprocessPage(pageBitmap, autoDeskew = true, autoEnhance = true)
        val cropped = preprocessor.cropNormalizedRegion(prep.deskewedColorBitmap, 300, 125, 650, 875)
        assertNotNull(cropped)

        val cropFile = File(context.cacheDir, "crop_p0_b1.png")
        FileOutputStream(cropFile).use { fos ->
            cropped!!.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }

        val mixedPage = ReconstructedPage(
            jobId = "acc_mixed",
            pageIndex = 0L,
            status = PageStatus.COMPLETED.name,
            detectedLanguage = "ar, en",
            rtlLayout = true,
            confidencePercent = 93.8,
            blocks = listOf(
                PageBlock(
                    blockId = "mix_h1",
                    blockType = BlockType.HEADING_1.name,
                    text = "تقرير مدمج بالصور والجداول",
                    rtl = true
                ),
                PageBlock(
                    blockId = "mix_img",
                    blockType = BlockType.IMAGE_REGION.name,
                    text = "الشكل التوضيحي 1",
                    rtl = true,
                    imageCropFile = cropFile.name
                ),
                PageBlock(
                    blockId = "mix_img_2",
                    blockType = BlockType.IMAGE_REGION.name,
                    text = "الشكل التوضيحي 2",
                    rtl = true,
                    imageCropFile = cropFile.name
                ),
                PageBlock(
                    blockId = "mix_tbl",
                    blockType = BlockType.TABLE.name,
                    rtl = true,
                    tableRows = listOf(
                        TableRowData(listOf("البند", "القيمة")),
                        TableRowData(listOf("الدقة", "94%"))
                    )
                )
            )
        )

        val outDocx = File(context.cacheDir, "mixed_document.docx")
        exportEngine.exportDocument("Mixed Doc", listOf(mixedPage), ExportFormat.DOCX, outDocx) { name ->
            if (name == cropFile.name) cropFile else null
        }

        val entries = listZipEntries(outDocx)
        assertTrue(entries.contains("word/document.xml"))
        assertTrue(entries.contains("word/media/image1.png"))
        val xml = readZipEntryText(outDocx, "word/document.xml")
        assertTrue(xml.contains("<w:drawing>"))
        val drawingIds = Regex("""<wp:docPr id="(\d+)"""").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(2, drawingIds.size)
        assertEquals(2, drawingIds.distinct().size)
        assertTrue(xml.contains("<w:tbl>"))
        assertTrue(xml.contains("تقرير مدمج بالصور والجداول"))
        assertFalse(xml.contains("backgroundImage"))
    }

    @Test
    fun `PPTX keeps all table rows by creating continuation slides`() = runTest {
        val rows = (1..10).map { index ->
            TableRowData(listOf("ROW_$index", "VALUE_$index"))
        }
        val page = ReconstructedPage(
            jobId = "acc_pptx_long_table",
            pageIndex = 0L,
            status = PageStatus.COMPLETED.name,
            blocks = listOf(
                PageBlock(
                    blockId = "long_table",
                    blockType = BlockType.TABLE.name,
                    tableRows = rows
                )
            )
        )

        val output = File(context.cacheDir, "long_table.pptx")
        exportEngine.exportDocument("Long Table", listOf(page), ExportFormat.PPTX, output) { null }

        val entries = listZipEntries(output)
        assertTrue(entries.contains("ppt/slides/slide1.xml"))
        assertTrue(entries.contains("ppt/slides/slide2.xml"))
        val firstSlide = readZipEntryText(output, "ppt/slides/slide1.xml")
        val secondSlide = readZipEntryText(output, "ppt/slides/slide2.xml")
        assertTrue(firstSlide.contains("ROW_1"))
        assertTrue(firstSlide.contains("ROW_8"))
        assertTrue(secondSlide.contains("ROW_9"))
        assertTrue(secondSlide.contains("ROW_10"))
    }

    @Test
    fun `preprocessor rejects tiny recycled and invalid payload bitmap inputs safely`() = runTest {
        val tiny = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            assertEquals(null, preprocessor.cropNormalizedRegion(tiny, 0, 0, 1000, 1000))
        } finally {
            tiny.recycle()
        }

        assertEquals(null, preprocessor.cropNormalizedRegion(tiny, 0, 0, 1000, 1000))

        val valid = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            var rejectedInvalidLimit = false
            try {
                preprocessor.scaleForGeminiPayload(valid, maxLongEdge = 0)
            } catch (_: IllegalArgumentException) {
                rejectedInvalidLimit = true
            }
            assertTrue("A non-positive payload edge must be rejected", rejectedInvalidLimit)
        } finally {
            valid.recycle()
        }

        var rejectedRecycledBitmap = false
        try {
            preprocessor.scaleForGeminiPayload(valid)
        } catch (_: IllegalArgumentException) {
            rejectedRecycledBitmap = true
        }
        assertTrue("A recycled bitmap must be rejected", rejectedRecycledBitmap)
    }

    @Test
    fun `blank page does not produce a fabricated deskew angle`() = runTest {
        val blank = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        try {
            val prepared = preprocessor.preprocessPage(
                sourceBitmap = blank,
                autoDeskew = true,
                autoEnhance = false
            )
            assertEquals(0.0, prepared.skewAngleDegrees, 0.0)
            prepared.deskewedColorBitmap.recycle()
            prepared.ocrBitmap.recycle()
        } finally {
            blank.recycle()
        }
    }

    @Test
    fun `fresh page snapshot wins over stale cache and invalid duplicate indices are filtered`() {
        val cached = listOf(
            ReconstructedPage(jobId = "snapshot", pageIndex = 0L, status = PageStatus.PENDING.name),
            ReconstructedPage(jobId = "snapshot", pageIndex = 8L, status = PageStatus.COMPLETED.name)
        )
        val fetched = listOf(
            ReconstructedPage(jobId = "snapshot", pageIndex = 1L, status = PageStatus.FAILED.name),
            ReconstructedPage(jobId = "snapshot", pageIndex = 0L, status = PageStatus.COMPLETED.name),
            ReconstructedPage(jobId = "snapshot", pageIndex = 1L, status = PageStatus.COMPLETED.name)
        )

        val merged = mergePageSnapshots(cached, fetched, totalPages = 2)

        assertEquals(listOf(0L, 1L), merged.map { it.pageIndex })
        assertEquals(PageStatus.COMPLETED.name, merged[0].status)
        assertEquals(PageStatus.COMPLETED.name, merged[1].status)
    }
    private fun readZipEntryText(zipFile: File, entryName: String): String {
        ZipInputStream(zipFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == entryName) {
                    return zis.readBytes().toString(Charsets.UTF_8)
                }
                entry = zis.nextEntry
            }
        }
        error("Missing ZIP entry $entryName in ${zipFile.name}")
    }

    private fun listZipEntries(zipFile: File): Set<String> {
        val names = mutableSetOf<String>()
        ZipInputStream(zipFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                names.add(entry.name)
                entry = zis.nextEntry
            }
        }
        return names
    }
}
