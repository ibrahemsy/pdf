package com.example.export

import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import com.example.model.BlockAlignment
import com.example.model.BlockType
import com.example.model.ExportFormat
import com.example.model.PageBlock
import com.example.model.ReconstructedPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

class DocumentExportEngine {

    suspend fun exportDocument(
        title: String,
        pages: List<ReconstructedPage>,
        format: ExportFormat,
        outputFile: File,
        resolveCropFile: (String) -> File?
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val sortedPages = pages.sortedBy { it.pageIndex }
        when (format) {
            ExportFormat.DOCX -> buildDocx(title, sortedPages, outputFile, resolveCropFile)
            ExportFormat.XLSX -> buildXlsx(title, sortedPages, outputFile)
            ExportFormat.PPTX -> buildPptx(title, sortedPages, outputFile, resolveCropFile)
            ExportFormat.HTML -> buildHtml(title, sortedPages, outputFile, resolveCropFile)
            ExportFormat.TXT -> buildTxt(title, sortedPages, outputFile)
            ExportFormat.CSV -> buildCsv(sortedPages, outputFile)
            ExportFormat.PDF_SEARCHABLE -> buildSearchablePdf(sortedPages, outputFile, resolveCropFile)
        }
        outputFile
    }

    // -------------------------------------------------------------------------
    // 1. REAL OOXML DOCX (Editable paragraphs, headings, RTL bidi, tables, cropped images)
    // -------------------------------------------------------------------------
    private fun buildDocx(
        title: String,
        pages: List<ReconstructedPage>,
        outputFile: File,
        resolveCropFile: (String) -> File?
    ) {
        val mediaEntries = mutableListOf<Pair<String, File>>() // rId -> file
        var mediaCounter = 1
        val imageRelMap = mutableMapOf<Pair<Long, String>, String>() // (pageIndex, blockId) -> rId

        pages.forEach { page ->
            page.blocks.forEach { block ->
                if (block.resolvedType() == BlockType.IMAGE_REGION && block.imageCropFile.isNotBlank()) {
                    val f = resolveCropFile(block.imageCropFile)
                    if (f != null && f.exists()) {
                        val rId = "rIdImg$mediaCounter"
                        mediaCounter++
                        mediaEntries.add(rId to f)
                        imageRelMap[page.pageIndex to block.blockId] = rId
                    }
                }
            }
        }

        val documentXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """)
            append("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" """)
            append("""xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """)
            append("""xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """)
            append("""xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">""")
            append("<w:body>")

            pages.forEachIndexed { idx, page ->
                if (!page.headerText.isNullOrBlank()) {
                    appendDocxParagraph(
                        text = page.headerText,
                        style = null,
                        rtl = page.rtlLayout,
                        alignment = BlockAlignment.CENTER,
                        fontSizeHalfPt = 18,
                        colorHex = "64748B",
                        italic = true
                    )
                }

                page.blocks.forEach { block ->
                    when (block.resolvedType()) {
                        BlockType.HEADING_1 -> appendDocxParagraph(
                            text = block.text,
                            style = "Heading1",
                            rtl = block.rtl,
                            alignment = block.resolvedAlignment(),
                            fontSizeHalfPt = 36,
                            colorHex = sanitizeHex(block.textColorHex),
                            bold = true
                        )
                        BlockType.HEADING_2 -> appendDocxParagraph(
                            text = block.text,
                            style = "Heading2",
                            rtl = block.rtl,
                            alignment = block.resolvedAlignment(),
                            fontSizeHalfPt = 28,
                            colorHex = sanitizeHex(block.textColorHex),
                            bold = true
                        )
                        BlockType.HEADING_3 -> appendDocxParagraph(
                            text = block.text,
                            style = "Heading3",
                            rtl = block.rtl,
                            alignment = block.resolvedAlignment(),
                            fontSizeHalfPt = 24,
                            colorHex = sanitizeHex(block.textColorHex),
                            bold = true
                        )
                        BlockType.LIST_ITEM -> appendDocxParagraph(
                            text = "• ${block.text}",
                            style = null,
                            rtl = block.rtl,
                            alignment = block.resolvedAlignment(),
                            fontSizeHalfPt = 22,
                            colorHex = sanitizeHex(block.textColorHex)
                        )
                        BlockType.TABLE -> {
                            if (block.tableRows.isNotEmpty()) {
                                appendDocxTable(block)
                            } else if (block.text.isNotBlank()) {
                                appendDocxParagraph(
                                    text = block.text,
                                    style = null,
                                    rtl = block.rtl,
                                    alignment = block.resolvedAlignment(),
                                    fontSizeHalfPt = 22,
                                    colorHex = sanitizeHex(block.textColorHex)
                                )
                            }
                        }
                        BlockType.CHART_DATA -> {
                            val heading = block.chartSeriesTitle.ifBlank { "بيانات المخطط" }
                            appendDocxParagraph(
                                text = heading,
                                style = "Heading3",
                                rtl = block.rtl,
                                alignment = BlockAlignment.START,
                                fontSizeHalfPt = 24,
                                colorHex = "1E3A8A",
                                bold = true
                            )
                            if (block.tableRows.isNotEmpty()) {
                                appendDocxTable(block)
                            } else if (block.text.isNotBlank()) {
                                appendDocxParagraph(
                                    text = block.text,
                                    style = null,
                                    rtl = block.rtl,
                                    alignment = BlockAlignment.START,
                                    fontSizeHalfPt = 20,
                                    colorHex = "0F172A"
                                )
                            }
                        }
                        BlockType.IMAGE_REGION -> {
                            val rId = imageRelMap[page.pageIndex to block.blockId]
                            if (rId != null) {
                                val f = mediaEntries.firstOrNull { it.first == rId }?.second
                                val (cx, cy) = computeImageEmuDimensions(f)
                                val drawingId = rId.removePrefix("rIdImg").toIntOrNull() ?: 1
                                appendDocxImage(rId, cx, cy, block.text.ifBlank { "Extracted Image" }, drawingId)
                            }
                            if (block.text.isNotBlank()) {
                                appendDocxParagraph(
                                    text = block.text,
                                    style = null,
                                    rtl = block.rtl,
                                    alignment = BlockAlignment.CENTER,
                                    fontSizeHalfPt = 18,
                                    colorHex = "475569",
                                    italic = true
                                )
                            }
                        }
                        BlockType.UNRECOGNIZED_ELEMENT -> {
                            val notice = "[مراجعة مطلوبة: ${block.reviewReason.ifBlank { "عنصر غير مكتمل التحليل" }}] ${block.text}"
                            appendDocxParagraph(
                                text = notice,
                                style = null,
                                rtl = block.rtl,
                                alignment = BlockAlignment.START,
                                fontSizeHalfPt = 20,
                                colorHex = "B45309",
                                italic = true
                            )
                        }
                        BlockType.HANDWRITTEN_NOTE, BlockType.PARAGRAPH -> {
                            appendDocxParagraph(
                                text = block.text,
                                style = null,
                                rtl = block.rtl,
                                alignment = block.resolvedAlignment(),
                                fontSizeHalfPt = (22 * block.fontScale).roundToInt().coerceIn(16, 44),
                                colorHex = sanitizeHex(block.textColorHex)
                            )
                        }
                    }
                }

                if (!page.footerText.isNullOrBlank() || !page.pageNumberText.isNullOrBlank()) {
                    val footerLine = listOfNotNull(
                        page.footerText?.takeIf { it.isNotBlank() },
                        page.pageNumberText?.takeIf { it.isNotBlank() }?.let { "— $it —" }
                    ).joinToString("   ")
                    appendDocxParagraph(
                        text = footerLine,
                        style = null,
                        rtl = page.rtlLayout,
                        alignment = BlockAlignment.CENTER,
                        fontSizeHalfPt = 18,
                        colorHex = "64748B"
                    )
                }

                if (idx < pages.lastIndex) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
            }

            append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134"/></w:sectPr>""")
            append("</w:body></w:document>")
        }

        val docRelsXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            append("""<Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            mediaEntries.forEachIndexed { idx, (rId, _) ->
                append("""<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image${idx + 1}.png"/>""")
            }
            append("</Relationships>")
        }

        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="png" ContentType="image/png"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

        val rootRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Arial"/><w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr></w:rPrDefault>
  </w:docDefaults>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/><w:pPr><w:spacing w:before="240" w:after="120"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="36"/><w:szCs w:val="36"/><w:color w:val="0F172A"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading2">
    <w:name w:val="heading 2"/><w:pPr><w:spacing w:before="200" w:after="100"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="28"/><w:szCs w:val="28"/><w:color w:val="1E293B"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading3">
    <w:name w:val="heading 3"/><w:pPr><w:spacing w:before="160" w:after="80"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="24"/><w:szCs w:val="24"/><w:color w:val="1E3A8A"/></w:rPr>
  </w:style>
</w:styles>"""

        ZipOutputStream(FileOutputStream(outputFile)).use { zip ->
            writeZipText(zip, "[Content_Types].xml", contentTypesXml)
            writeZipText(zip, "_rels/.rels", rootRelsXml)
            writeZipText(zip, "word/_rels/document.xml.rels", docRelsXml)
            writeZipText(zip, "word/styles.xml", stylesXml)
            writeZipText(zip, "word/document.xml", documentXml)
            mediaEntries.forEachIndexed { idx, (_, file) ->
                zip.putNextEntry(ZipEntry("word/media/image${idx + 1}.png"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun StringBuilder.appendDocxParagraph(
        text: String,
        style: String?,
        rtl: Boolean,
        alignment: BlockAlignment,
        fontSizeHalfPt: Int,
        colorHex: String,
        bold: Boolean = false,
        italic: Boolean = false
    ) {
        val jc = when (alignment) {
            BlockAlignment.CENTER -> "center"
            BlockAlignment.JUSTIFY -> "both"
            BlockAlignment.END -> if (rtl) "left" else "right"
            BlockAlignment.START -> if (rtl) "right" else "left"
        }
        append("<w:p><w:pPr>")
        if (!style.isNullOrBlank()) append("""<w:pStyle w:val="$style"/>""")
        if (rtl) append("<w:bidi/>")
        append("""<w:jc w:val="$jc"/><w:spacing w:after="120"/>""")
        append("</w:pPr>")
        val lines = text.split("\n")
        lines.forEachIndexed { i, line ->
            append("<w:r><w:rPr>")
            append("""<w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Arial"/>""")
            if (rtl) append("<w:rtl/>")
            if (bold) append("<w:b/>")
            if (italic) append("<w:i/>")
            append("""<w:color w:val="$colorHex"/>""")
            append("""<w:sz w:val="$fontSizeHalfPt"/><w:szCs w:val="$fontSizeHalfPt"/>""")
            append("</w:rPr>")
            append("""<w:t xml:space="preserve">${escapeXml(line)}</w:t>""")
            if (i < lines.lastIndex) append("<w:br/>")
            append("</w:r>")
        }
        append("</w:p>")
    }

    private fun StringBuilder.appendDocxTable(block: PageBlock) {
        val maxCols = block.tableRows.maxOfOrNull { it.cells.size }?.coerceAtLeast(1) ?: 1
        val colWidthTwips = (9638 / maxCols).coerceAtLeast(800)

        append("<w:tbl><w:tblPr>")
        append("""<w:tblW w:w="9638" w:type="dxa"/>""")
        if (block.rtl) append("<w:bidiVisual/>")
        append(
            """<w:tblBorders>
                <w:top w:val="single" w:sz="6" w:space="0" w:color="94A3B8"/>
                <w:left w:val="single" w:sz="6" w:space="0" w:color="94A3B8"/>
                <w:bottom w:val="single" w:sz="6" w:space="0" w:color="94A3B8"/>
                <w:right w:val="single" w:sz="6" w:space="0" w:color="94A3B8"/>
                <w:insideH w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
                <w:insideV w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
            </w:tblBorders>"""
        )
        append("</w:tblPr><w:tblGrid>")
        repeat(maxCols) { append("""<w:gridCol w:w="$colWidthTwips"/>""") }
        append("</w:tblGrid>")

        block.tableRows.forEachIndexed { rIdx, row ->
            append("<w:tr>")
            for (c in 0 until maxCols) {
                val cellText = row.cells.getOrElse(c) { "" }
                append("<w:tc><w:tcPr><w:tcW w:w=\"$colWidthTwips\" w:type=\"dxa\"/>")
                if (rIdx == 0) {
                    append("""<w:shd w:val="clear" w:color="auto" w:fill="E2E8F0"/>""")
                }
                append("</w:tcPr>")
                appendDocxParagraph(
                    text = cellText,
                    style = null,
                    rtl = block.rtl,
                    alignment = BlockAlignment.START,
                    fontSizeHalfPt = 20,
                    colorHex = "0F172A",
                    bold = (rIdx == 0)
                )
                append("</w:tc>")
            }
            append("</w:tr>")
        }
        append("</w:tbl><w:p/>")
    }

    private fun StringBuilder.appendDocxImage(
        rId: String,
        cx: Long,
        cy: Long,
        description: String,
        drawingId: Int
    ) {
        val safeDesc = escapeXml(description.take(120))
        append(
            """<w:p><w:pPr><w:jc w:val="center"/></w:pPr><w:r><w:drawing>
            <wp:inline distT="0" distB="0" distL="0" distR="0">
              <wp:extent cx="$cx" cy="$cy"/>
              <wp:docPr id="$drawingId" name="$safeDesc"/>
              <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                <pic:pic>
                  <pic:nvPicPr><pic:cNvPr id="$drawingId" name="$safeDesc"/><pic:cNvPicPr/></pic:nvPicPr>
                  <pic:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>
                  <pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
                  <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>
                </pic:pic>
              </a:graphicData></a:graphic>
            </wp:inline></w:drawing></w:r></w:p>"""
        )
    }

    // -------------------------------------------------------------------------
    // 2. REAL OOXML XLSX (Editable Excel workbooks, one sheet per table + overview)
    // -------------------------------------------------------------------------
    private fun buildXlsx(
        title: String,
        pages: List<ReconstructedPage>,
        outputFile: File
    ) {
        data class TableSheet(val name: String, val rtl: Boolean, val rows: List<List<String>>)

        val sheets = mutableListOf<TableSheet>()
        var tableCounter = 1
        pages.forEach { page ->
            page.blocks.filter {
                (it.resolvedType() == BlockType.TABLE || it.resolvedType() == BlockType.CHART_DATA) &&
                    it.tableRows.isNotEmpty()
            }.forEach { blk ->
                sheets.add(
                    TableSheet(
                        name = "Table_${tableCounter++}_P${page.pageIndex + 1}",
                        rtl = blk.rtl,
                        rows = blk.tableRows.map { it.cells }
                    )
                )
            }
        }

        // Always include a Document Text & Metadata summary sheet
        val summaryRows = buildList {
            add(listOf("الصفحة", "النوع", "الاتجاه", "نسبة الثقة", "المحتوى"))
            pages.forEach { page ->
                page.blocks.forEach { blk ->
                    val content = if (blk.tableRows.isNotEmpty()) {
                        blk.tableRows.joinToString(" / ") { it.cells.joinToString(" | ") }
                    } else {
                        blk.text
                    }
                    add(
                        listOf(
                            "${page.pageIndex + 1}",
                            blk.resolvedType().arabicLabel,
                            if (blk.rtl) "RTL" else "LTR",
                            "${blk.confidence.roundToInt()}%",
                            content
                        )
                    )
                }
            }
        }
        sheets.add(TableSheet("Text_Summary", pages.any { it.rtlLayout }, summaryRows))

        val contentTypes = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
            sheets.indices.forEach { i ->
                append("""<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("</Types>")
        }

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbookXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
            sheets.forEachIndexed { idx, s ->
                append("""<sheet name="${escapeXml(s.name.take(31))}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
            }
            append("</sheets></workbook>")
        }

        val workbookRels = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            sheets.indices.forEach { i ->
                append("""<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>""")
            }
            append("""<Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            append("</Relationships>")
        }

        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE2E8F0"/></patternFill></fill>
  </fills>
  <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
  </cellXfs>
</styleSheet>"""

        ZipOutputStream(FileOutputStream(outputFile)).use { zip ->
            writeZipText(zip, "[Content_Types].xml", contentTypes)
            writeZipText(zip, "_rels/.rels", rootRels)
            writeZipText(zip, "xl/workbook.xml", workbookXml)
            writeZipText(zip, "xl/_rels/workbook.xml.rels", workbookRels)
            writeZipText(zip, "xl/styles.xml", stylesXml)

            sheets.forEachIndexed { idx, sheet ->
                val sheetXml = buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                    append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
                    append("""<sheetViews><sheetView workbookViewId="0"${if (sheet.rtl) """ rightToLeft="1"""" else ""}/></sheetViews>""")
                    append("<sheetData>")
                    sheet.rows.forEachIndexed { rIdx, row ->
                        val rowNum = rIdx + 1
                        append("""<row r="$rowNum">""")
                        row.forEachIndexed { cIdx, cellVal ->
                            val colRef = excelColumnName(cIdx) + rowNum
                            val styleAttr = if (rIdx == 0) """ s="1"""" else ""
                            append("""<c r="$colRef"$styleAttr t="inlineStr"><is><t>${escapeXml(cellVal)}</t></is></c>""")
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                }
                writeZipText(zip, "xl/worksheets/sheet${idx + 1}.xml", sheetXml)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 3. REAL OOXML PPTX (Editable PowerPoint slides with text shapes & tables)
    // -------------------------------------------------------------------------
    private fun buildPptx(
        title: String,
        pages: List<ReconstructedPage>,
        outputFile: File,
        resolveCropFile: (String) -> File?
    ) {
        val slideMedia = mutableListOf<Pair<Int, Pair<String, File>>>()
        var mediaIdx = 1

        val slideRelsList = mutableListOf<String>()
        val slideXmlList = mutableListOf<String>()

        // Expand long tables and dense pages into continuation slides instead of silently truncating content.
        val slidePages = mutableListOf<ReconstructedPage>()
        pages.forEach { sourcePage ->
            val titleBlock = sourcePage.blocks.firstOrNull {
                it.resolvedType() in setOf(BlockType.HEADING_1, BlockType.HEADING_2)
            }
            val contentBlocks = sourcePage.blocks.filter { it != titleBlock }
            var currentBlocks = mutableListOf<com.example.model.PageBlock>()
            var estimatedY = 980000L

            fun flushSlide() {
                slidePages.add(sourcePage.copy(blocks = listOfNotNull(titleBlock) + currentBlocks))
                currentBlocks = mutableListOf()
                estimatedY = 980000L
            }

            contentBlocks.forEach { block ->
                val parts = if (
                    block.resolvedType() in setOf(BlockType.TABLE, BlockType.CHART_DATA) &&
                    block.tableRows.size > 8
                ) {
                    block.tableRows.chunked(8).mapIndexed { partIndex, rows ->
                        block.copy(
                            blockId = "${block.blockId}_part_${partIndex + 1}",
                            tableRows = rows,
                            chartSeriesTitle = if (partIndex == 0) block.chartSeriesTitle
                                else "${block.chartSeriesTitle.ifBlank { "جدول" }} (تابع)"
                        )
                    }
                } else {
                    listOf(block)
                }

                parts.forEachIndexed { partIndex, part ->
                    // Every continuation chunk of an oversized table/chart starts on its own slide.
                    if (partIndex > 0) flushSlide()
                    val estimatedHeight = when (part.resolvedType()) {
                        BlockType.TABLE, BlockType.CHART_DATA ->
                            if (part.tableRows.isNotEmpty()) part.tableRows.size * 380000L + 180000L else 500000L
                        BlockType.IMAGE_REGION -> 2350000L
                        else -> {
                            val lines = (part.text.length / 80).coerceAtLeast(1) + part.text.count { it == '\n' }
                            (lines * 340000L).coerceIn(420000L, 1800000L) + 120000L
                        }
                    }
                    if (currentBlocks.isNotEmpty() && estimatedY + estimatedHeight > 6100000L) {
                        flushSlide()
                    }
                    currentBlocks.add(part)
                    estimatedY += estimatedHeight
                }
            }

            if (currentBlocks.isNotEmpty() || contentBlocks.isEmpty()) flushSlide()
        }

        slidePages.forEachIndexed { pIdx, page ->
            val slideNum = pIdx + 1
            val rels = StringBuilder(
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdLayout" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>"""
            )
            var shapeId = 2
            val shapes = StringBuilder()
            var yEmu = 450000L

            val titleBlock = page.blocks.firstOrNull {
                it.resolvedType() in setOf(BlockType.HEADING_1, BlockType.HEADING_2)
            }
            val slideHeading = titleBlock?.text ?: "$title — صفحة $slideNum"
            shapes.append(buildPptxTextShape(shapeId++, 600000L, 220000L, 10992000L, 650000L, slideHeading, 2400, true, page.rtlLayout))
            yEmu = 980000L

            page.blocks.filter { it != titleBlock }.forEach { blk ->
                when (blk.resolvedType()) {
                    BlockType.TABLE, BlockType.CHART_DATA -> {
                        if (blk.tableRows.isNotEmpty()) {
                            val rowCount = blk.tableRows.size
                            val hEmu = rowCount * 380000L
                            shapes.append(buildPptxTable(shapeId++, 600000L, yEmu, 10992000L, hEmu, blk))
                            yEmu += hEmu + 180000L
                        }
                    }
                    BlockType.IMAGE_REGION -> {
                        val crop = if (blk.imageCropFile.isNotBlank()) resolveCropFile(blk.imageCropFile) else null
                        if (crop != null && crop.exists()) {
                            val rId = "rIdImg$mediaIdx"
                            val mediaName = "image$mediaIdx.png"
                            mediaIdx++
                            slideMedia.add(slideNum to (mediaName to crop))
                            rels.append("""<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/$mediaName"/>""")
                            shapes.append(buildPptxPic(shapeId++, rId, 2600000L, yEmu, 6800000L, 2200000L))
                            yEmu += 2350000L
                        }
                    }
                    else -> {
                        if (blk.text.isNotBlank()) {
                            val lines = (blk.text.length / 80).coerceAtLeast(1) + blk.text.count { it == '\n' }
                            val hEmu = (lines * 340000L).coerceIn(420000L, 1800000L)
                            shapes.append(buildPptxTextShape(shapeId++, 600000L, yEmu, 10992000L, hEmu, blk.text, 1500, false, blk.rtl))
                            yEmu += hEmu + 120000L
                        }
                    }
                }
            }

            rels.append("</Relationships>")
            slideRelsList.add(rels.toString())

            slideXmlList.add(
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:spTree>
    <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
    <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>
    $shapes
  </p:spTree></p:cSld>
</p:sld>"""
            )
        }

        val contentTypes = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Default Extension="png" ContentType="image/png"/>""")
            append("""<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
            append("""<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""")
            append("""<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""")
            slideXmlList.indices.forEach { i ->
                append("""<Override PartName="/ppt/slides/slide${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
            }
            append("</Types>")
        }

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

        val presXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">""")
            append("""<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rIdMaster"/></p:sldMasterIdLst>""")
            append("<p:sldIdLst>")
            slideXmlList.indices.forEach { i ->
                append("""<p:sldId id="${256 + i}" r:id="rIdSlide${i + 1}"/>""")
            }
            append("</p:sldIdLst>")
            append("""<p:sldSz cx="12192000" cy="6858000"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""")
        }

        val presRels = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            append("""<Relationship Id="rIdMaster" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
            slideXmlList.indices.forEach { i ->
                append("""<Relationship Id="rIdSlide${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide${i + 1}.xml"/>""")
            }
            append("</Relationships>")
        }

        val slideMasterXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val="FFFFFF"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>
  <p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rIdLayout1"/></p:sldLayoutIdLst>
</p:sldMaster>"""

        val slideMasterRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rIdLayout1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""

        val slideLayoutXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
</p:sldLayout>"""

        val slideLayoutRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rIdMaster1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""

        ZipOutputStream(FileOutputStream(outputFile)).use { zip ->
            writeZipText(zip, "[Content_Types].xml", contentTypes)
            writeZipText(zip, "_rels/.rels", rootRels)
            writeZipText(zip, "ppt/presentation.xml", presXml)
            writeZipText(zip, "ppt/_rels/presentation.xml.rels", presRels)
            writeZipText(zip, "ppt/slideMasters/slideMaster1.xml", slideMasterXml)
            writeZipText(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", slideMasterRels)
            writeZipText(zip, "ppt/slideLayouts/slideLayout1.xml", slideLayoutXml)
            writeZipText(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", slideLayoutRels)

            slideXmlList.forEachIndexed { idx, xml ->
                writeZipText(zip, "ppt/slides/slide${idx + 1}.xml", xml)
                writeZipText(zip, "ppt/slides/_rels/slide${idx + 1}.xml.rels", slideRelsList[idx])
            }
            slideMedia.forEach { (_, pair) ->
                val (mediaName, file) = pair
                zip.putNextEntry(ZipEntry("ppt/media/$mediaName"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun buildPptxTextShape(
        id: Int, x: Long, y: Long, cx: Long, cy: Long,
        text: String, fontSizeHundredthsPt: Int, bold: Boolean, rtl: Boolean
    ): String {
        val rtlAttr = if (rtl) """ rtl="1" algn="r"""" else """ algn="l""""
        val bAttr = if (bold) """ b="1"""" else ""
        return """<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="TextBox$id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>
  <p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>
  <p:txBody><a:bodyPr wrap="square"/><a:lstStyle/>
    <a:p><a:pPr$rtlAttr/><a:r><a:rPr lang="ar-SA" sz="$fontSizeHundredthsPt"$bAttr><a:solidFill><a:srgbClr val="0F172A"/></a:solidFill></a:rPr><a:t>${escapeXml(text)}</a:t></a:r></a:p>
  </p:txBody>
</p:sp>"""
    }

    private fun buildPptxTable(
        id: Int, x: Long, y: Long, cx: Long, cy: Long, block: PageBlock
    ): String {
        val maxCols = block.tableRows.maxOfOrNull { it.cells.size }?.coerceAtLeast(1) ?: 1
        val colW = cx / maxCols
        return buildString {
            append("""<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="$id" name="Table$id"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr>""")
            append("""<p:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></p:xfrm>""")
            append("""<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr${if (block.rtl) """ rtl="1"""" else ""}/><a:tblGrid>""")
            repeat(maxCols) { append("""<a:gridCol w="$colW"/>""") }
            append("</a:tblGrid>")
            block.tableRows.forEach { row ->
                append("""<a:tr h="370840">""")
                for (c in 0 until maxCols) {
                    val cell = row.cells.getOrElse(c) { "" }
                    append("""<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr sz="1200"/><a:t>${escapeXml(cell)}</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>""")
                }
                append("</a:tr>")
            }
            append("</a:tbl></a:graphicData></a:graphic></p:graphicFrame>")
        }
    }

    private fun buildPptxPic(id: Int, rId: String, x: Long, y: Long, cx: Long, cy: Long): String =
        """<p:pic><p:nvPicPr><p:cNvPr id="$id" name="Image$id"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>"""

    // -------------------------------------------------------------------------
    // 4. HTML5 (Semantic, responsive, RTL-aware, embedded extracted images)
    // -------------------------------------------------------------------------
    private fun buildHtml(
        title: String,
        pages: List<ReconstructedPage>,
        outputFile: File,
        resolveCropFile: (String) -> File?
    ) {
        val html = buildString {
            append("""<!DOCTYPE html><html lang="ar"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1.0">""")
            append("<title>${escapeXml(title)}</title>")
            append(
                """<style>
                body{font-family:system-ui,-apple-system,sans-serif;background:#f8fafc;color:#0f172a;margin:0;padding:24px;line-height:1.7}
                .page{max-width:860px;margin:0 auto 32px;background:#fff;padding:36px;border-radius:12px;box-shadow:0 2px 12px rgba(15,23,42,.08)}
                .header,.footer{font-size:12px;color:#64748b;text-align:center;margin-bottom:16px}
                .footer{margin-top:24px;margin-bottom:0;border-top:1px solid #e2e8f0;padding-top:12px}
                table{width:100%;border-collapse:collapse;margin:16px 0}
                th,td{border:1px solid #cbd5e1;padding:8px 12px;text-align:start}
                th{background:#f1f5f9;font-weight:700}
                img{max-width:100%;height:auto;display:block;margin:16px auto;border-radius:8px}
                .review{background:#fef3c7;border-inline-start:4px solid #d97706;padding:10px 14px;border-radius:6px;margin:12px 0}
                </style></head><body>"""
            )
            pages.forEach { page ->
                val pageDir = if (page.rtlLayout) "rtl" else "ltr"
                append("""<section class="page" dir="$pageDir">""")
                if (!page.headerText.isNullOrBlank()) {
                    append("""<div class="header">${escapeXml(page.headerText)}</div>""")
                }
                page.blocks.forEach { blk ->
                    val dir = if (blk.rtl) "rtl" else "ltr"
                    when (blk.resolvedType()) {
                        BlockType.HEADING_1 -> append("""<h1 dir="$dir">${escapeXml(blk.text)}</h1>""")
                        BlockType.HEADING_2 -> append("""<h2 dir="$dir">${escapeXml(blk.text)}</h2>""")
                        BlockType.HEADING_3 -> append("""<h3 dir="$dir">${escapeXml(blk.text)}</h3>""")
                        BlockType.LIST_ITEM -> append("""<li dir="$dir">${escapeXml(blk.text)}</li>""")
                        BlockType.TABLE, BlockType.CHART_DATA -> {
                            if (blk.chartSeriesTitle.isNotBlank()) {
                                append("""<h4 dir="$dir">${escapeXml(blk.chartSeriesTitle)}</h4>""")
                            }
                            if (blk.tableRows.isNotEmpty()) {
                                append("""<table dir="$dir">""")
                                blk.tableRows.forEachIndexed { rIdx, row ->
                                    append("<tr>")
                                    val tag = if (rIdx == 0) "th" else "td"
                                    row.cells.forEach { cell ->
                                        append("<$tag>${escapeXml(cell)}</$tag>")
                                    }
                                    append("</tr>")
                                }
                                append("</table>")
                            }
                        }
                        BlockType.IMAGE_REGION -> {
                            val crop = if (blk.imageCropFile.isNotBlank()) resolveCropFile(blk.imageCropFile) else null
                            if (crop != null && crop.exists()) {
                                val b64 = Base64.encodeToString(crop.readBytes(), Base64.NO_WRAP)
                                append("""<figure><img src="data:image/png;base64,$b64" alt="${escapeXml(blk.text)}"/>""")
                                if (blk.text.isNotBlank()) append("""<figcaption style="text-align:center;color:#475569">${escapeXml(blk.text)}</figcaption>""")
                                append("</figure>")
                            }
                        }
                        BlockType.UNRECOGNIZED_ELEMENT -> {
                            append("""<div class="review" dir="$dir"><strong>مراجعة مطلوبة:</strong> ${escapeXml(blk.reviewReason)} — ${escapeXml(blk.text)}</div>""")
                        }
                        else -> append("""<p dir="$dir">${escapeXml(blk.text).replace("\n", "<br/>")}</p>""")
                    }
                }
                if (!page.footerText.isNullOrBlank() || !page.pageNumberText.isNullOrBlank()) {
                    val foot = listOfNotNull(page.footerText, page.pageNumberText).joinToString(" | ")
                    append("""<div class="footer">${escapeXml(foot)}</div>""")
                }
                append("</section>")
            }
            append("</body></html>")
        }
        outputFile.writeText(html, Charsets.UTF_8)
    }

    // -------------------------------------------------------------------------
    // 5. TXT (UTF-8 Plain Text)
    // -------------------------------------------------------------------------
    private fun buildTxt(title: String, pages: List<ReconstructedPage>, outputFile: File) {
        val text = buildString {
            appendLine(title)
            appendLine("=".repeat(40))
            pages.forEach { page ->
                appendLine()
                appendLine("--- الصفحة ${page.pageIndex + 1} (${page.detectedLanguage}) ---")
                if (!page.headerText.isNullOrBlank()) appendLine("[رأس الصفحة] ${page.headerText}")
                page.blocks.forEach { blk ->
                    when (blk.resolvedType()) {
                        BlockType.TABLE, BlockType.CHART_DATA -> {
                            if (blk.chartSeriesTitle.isNotBlank()) appendLine(blk.chartSeriesTitle)
                            blk.tableRows.forEach { row ->
                                appendLine(row.cells.joinToString(" | "))
                            }
                        }
                        BlockType.LIST_ITEM -> appendLine("• ${blk.text}")
                        else -> if (blk.text.isNotBlank()) appendLine(blk.text)
                    }
                    appendLine()
                }
                if (!page.footerText.isNullOrBlank() || !page.pageNumberText.isNullOrBlank()) {
                    appendLine("[تذييل] ${listOfNotNull(page.footerText, page.pageNumberText).joinToString(" - ")}")
                }
            }
        }
        outputFile.writeText(text, Charsets.UTF_8)
    }

    // -------------------------------------------------------------------------
    // 6. CSV (UTF-8 with BOM for Excel Arabic/Unicode compatibility)
    // -------------------------------------------------------------------------
    private fun buildCsv(pages: List<ReconstructedPage>, outputFile: File) {
        val csv = buildString {
            append('\uFEFF')
            var hasTables = false
            pages.forEach { page ->
                page.blocks.filter {
                    (it.resolvedType() == BlockType.TABLE || it.resolvedType() == BlockType.CHART_DATA) &&
                        it.tableRows.isNotEmpty()
                }.forEachIndexed { tIdx, blk ->
                    hasTables = true
                    appendLine(csvRow(listOf("Page ${page.pageIndex + 1}", "Table ${tIdx + 1}", blk.chartSeriesTitle)))
                    blk.tableRows.forEach { row ->
                        appendLine(csvRow(row.cells))
                    }
                    appendLine()
                }
            }
            if (!hasTables) {
                appendLine(csvRow(listOf("Page", "BlockType", "Direction", "Confidence", "Text")))
                pages.forEach { page ->
                    page.blocks.forEach { blk ->
                        appendLine(
                            csvRow(
                                listOf(
                                    "${page.pageIndex + 1}",
                                    blk.blockType,
                                    if (blk.rtl) "RTL" else "LTR",
                                    "${blk.confidence.roundToInt()}%",
                                    blk.text
                                )
                            )
                        )
                    }
                }
            }
        }
        outputFile.writeText(csv, Charsets.UTF_8)
    }

    // -------------------------------------------------------------------------
    // 7. Searchable Vector PDF (Selectable text, vector tables, extracted crops)
    // -------------------------------------------------------------------------
    private fun buildSearchablePdf(
        pages: List<ReconstructedPage>,
        outputFile: File,
        resolveCropFile: (String) -> File?
    ) {
        val pdfDoc = PdfDocument()
        try {
            val pageWidth = 595
            val pageHeight = 842
            val margin = 42f
            val contentWidth = (pageWidth - margin * 2).toInt()
            var pdfPageNumber = 1

            pages.forEach { page ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pdfPageNumber++).create()
                var pdfPage = pdfDoc.startPage(pageInfo)
                var canvas: Canvas = pdfPage.canvas
                var y = margin

                fun ensureSpace(neededHeight: Float) {
                    if (y + neededHeight > pageHeight - margin) {
                        pdfDoc.finishPage(pdfPage)
                        val contInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pdfPageNumber++).create()
                        pdfPage = pdfDoc.startPage(contInfo)
                        canvas = pdfPage.canvas
                        y = margin
                    }
                }

                if (!page.headerText.isNullOrBlank()) {
                    val hp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = 9f
                        color = Color.GRAY
                    }
                    val layout = StaticLayout.Builder.obtain(page.headerText, 0, page.headerText.length, hp, contentWidth)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
                    canvas.save()
                    canvas.translate(margin, y)
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.height + 10f
                }

                page.blocks.forEach { blk ->
                    when (blk.resolvedType()) {
                        BlockType.TABLE, BlockType.CHART_DATA -> {
                            if (blk.tableRows.isNotEmpty()) {
                                val maxCols = blk.tableRows.maxOfOrNull { it.cells.size }?.coerceAtLeast(1) ?: 1
                                val colW = contentWidth.toFloat() / maxCols
                                val borderPaint = Paint().apply {
                                    style = Paint.Style.STROKE
                                    strokeWidth = 0.8f
                                    color = Color.parseColor("#94A3B8")
                                }
                                val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                    textSize = 9.5f
                                    color = Color.parseColor("#0F172A")
                                }
                                blk.tableRows.forEachIndexed { rIdx, row ->
                                    val cellLayouts = (0 until maxCols).map { c ->
                                        val txt = row.cells.getOrElse(c) { "" }
                                        StaticLayout.Builder.obtain(txt, 0, txt.length, cellPaint, (colW - 8f).toInt().coerceAtLeast(20))
                                            .build()
                                    }
                                    val rowH = (cellLayouts.maxOfOrNull { it.height } ?: 14) + 10f
                                    ensureSpace(rowH)
                                    for (c in 0 until maxCols) {
                                        val drawCol = if (blk.rtl) (maxCols - 1 - c) else c
                                        val left = margin + drawCol * colW
                                        if (rIdx == 0) {
                                            val bg = Paint().apply { color = Color.parseColor("#F1F5F9") }
                                            canvas.drawRect(left, y, left + colW, y + rowH, bg)
                                        }
                                        canvas.drawRect(left, y, left + colW, y + rowH, borderPaint)
                                        canvas.save()
                                        canvas.translate(left + 4f, y + 5f)
                                        cellLayouts[c].draw(canvas)
                                        canvas.restore()
                                    }
                                    y += rowH
                                }
                                y += 12f
                            }
                        }
                        BlockType.IMAGE_REGION -> {
                            val cropFile = if (blk.imageCropFile.isNotBlank()) resolveCropFile(blk.imageCropFile) else null
                            if (cropFile != null && cropFile.exists()) {
                                val bmp = BitmapFactory.decodeFile(cropFile.absolutePath)
                                if (bmp != null) {
                                    val maxW = contentWidth.toFloat()
                                    val scale = (maxW / bmp.width).coerceAtMost(1f)
                                    val drawW = bmp.width * scale
                                    val drawH = (bmp.height * scale).coerceAtMost(260f)
                                    ensureSpace(drawH + 16f)
                                    val left = margin + (contentWidth - drawW) / 2f
                                    canvas.drawBitmap(bmp, null, RectF(left, y, left + drawW, y + drawH), null)
                                    y += drawH + 12f
                                    bmp.recycle()
                                }
                            }
                        }
                        else -> {
                            if (blk.text.isNotBlank()) {
                                val isHeading = blk.resolvedType() in setOf(
                                    BlockType.HEADING_1, BlockType.HEADING_2, BlockType.HEADING_3
                                )
                                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                    textSize = when (blk.resolvedType()) {
                                        BlockType.HEADING_1 -> 18f
                                        BlockType.HEADING_2 -> 14.5f
                                        BlockType.HEADING_3 -> 12.5f
                                        else -> 11f
                                    }
                                    typeface = if (isHeading) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                                    color = Color.parseColor("#0F172A")
                                }
                                val layout = StaticLayout.Builder.obtain(blk.text, 0, blk.text.length, tp, contentWidth)
                                    .setAlignment(
                                        when (blk.resolvedAlignment()) {
                                            BlockAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                                            BlockAlignment.END -> Layout.Alignment.ALIGN_OPPOSITE
                                            else -> Layout.Alignment.ALIGN_NORMAL
                                        }
                                    ).build()
                                ensureSpace(layout.height + 10f)
                                canvas.save()
                                canvas.translate(margin, y)
                                layout.draw(canvas)
                                canvas.restore()
                                y += layout.height + 10f
                            }
                        }
                    }
                }

                if (!page.pageNumberText.isNullOrBlank()) {
                    val fp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = 9f
                        color = Color.GRAY
                        textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText(page.pageNumberText, pageWidth / 2f, pageHeight - 20f, fp)
                }
                pdfDoc.finishPage(pdfPage)
            }

            FileOutputStream(outputFile).use { fos ->
                pdfDoc.writeTo(fos)
            }
        } finally {
            runCatching { pdfDoc.close() }
        }
    }

    private fun writeZipText(zip: ZipOutputStream, entryName: String, content: String) {
        zip.putNextEntry(ZipEntry(entryName))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun computeImageEmuDimensions(file: File?): Pair<Long, Long> {
        if (file == null || !file.exists()) return 4500000L to 3000000L
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        val w = opts.outWidth.coerceAtLeast(100)
        val h = opts.outHeight.coerceAtLeast(100)
        val maxWidthEmu = 5200000L
        val cy = (maxWidthEmu * h.toLong() / w.toLong()).coerceIn(900000L, 6200000L)
        return maxWidthEmu to cy
    }

    private fun sanitizeHex(hex: String): String {
        val clean = hex.trim().removePrefix("#")
        return if (clean.matches(Regex("^[0-9A-Fa-f]{6}$"))) clean else "0F172A"
    }

    private fun excelColumnName(index: Int): String {
        var idx = index
        val sb = StringBuilder()
        while (idx >= 0) {
            sb.insert(0, ('A' + (idx % 26)))
            idx = idx / 26 - 1
        }
        return sb.toString()
    }

    private fun csvRow(cells: List<String>): String =
        cells.joinToString(",") { cell ->
            val escaped = cell.replace("\"", "\"\"")
            "\"$escaped\""
        }

    private fun escapeXml(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> {
                    // Strip invalid XML control chars
                    if (ch.code == 0x9 || ch.code == 0xA || ch.code == 0xD || ch.code >= 0x20) {
                        append(ch)
                    }
                }
            }
        }
    }
}
