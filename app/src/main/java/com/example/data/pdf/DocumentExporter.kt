package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.StudyMediaStorage
import com.example.data.model.LearningTable
import com.example.data.model.StudyNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentExporter(
    private val context: Context,
    private val mediaStorage: StudyMediaStorage
) {

    suspend fun exportNoteToPdf(
        note: StudyNote,
        tables: List<LearningTable>,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val contentWidth = (pageWidth - margin * 2).toInt()
        val bottomLimit = pageHeight - 48f

        val baseTypeface = ResourcesCompat.getFont(context, R.font.vazirmatn) ?: Typeface.DEFAULT
        val boldTypeface = Typeface.create(baseTypeface, Typeface.BOLD)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldTypeface
            textSize = 18f
            color = Color.WHITE
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = baseTypeface
            textSize = 10.5f
            color = Color.parseColor("#DCEBF7")
        }
        val sectionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldTypeface
            textSize = 13.5f
            color = Color.parseColor("#0F2942")
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = baseTypeface
            textSize = 11f
            color = Color.parseColor("#1E293B")
        }
        val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = baseTypeface
            textSize = 9.5f
            color = Color.parseColor("#475569")
        }
        val tableHeaderTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldTypeface
            textSize = 9.5f
            color = Color.WHITE
        }
        val tableCellTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = baseTypeface
            textSize = 9.5f
            color = Color.parseColor("#1E293B")
        }

        val pdf = PdfDocument()
        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 0f

        fun drawFooter(targetCanvas: Canvas, number: Int) {
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = baseTypeface
                textSize = 9f
                color = Color.parseColor("#64748B")
            }
            targetCanvas.drawLine(margin, pageHeight - 34f, pageWidth - margin, pageHeight - 34f, Paint().apply {
                color = Color.parseColor("#CBD5E1")
                strokeWidth = 0.8f
            })
            val footerLayout = buildRtlLayout("جزوه‌یار علمی • صفحه $number", footerPaint, contentWidth)
            targetCanvas.save()
            targetCanvas.translate(margin, pageHeight - 28f)
            footerLayout.draw(targetCanvas)
            targetCanvas.restore()
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > bottomLimit) {
                drawFooter(canvas, pageNum)
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = margin
            }
        }

        // Draw top hero header banner
        val headerHeight = 96f
        val headerPaint = Paint().apply { color = Color.parseColor("#0F2942") }
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), headerHeight, headerPaint)
        val accentPaint = Paint().apply { color = Color.parseColor("#14B8A6") }
        canvas.drawRect(0f, headerHeight - 4f, pageWidth.toFloat(), headerHeight, accentPaint)

        val titleLayout = buildRtlLayout(note.title, titlePaint, contentWidth)
        canvas.save()
        canvas.translate(margin, 20f)
        titleLayout.draw(canvas)
        canvas.restore()

        val metaText = buildString {
            if (note.subject.isNotBlank()) append("درس: ${note.subject}  •  ")
            append("پوشه: ${note.folderName}")
        }
        val metaLayout = buildRtlLayout(metaText, subtitlePaint, contentWidth)
        canvas.save()
        canvas.translate(margin, 20f + titleLayout.height + 6f)
        metaLayout.draw(canvas)
        canvas.restore()

        y = headerHeight + 20f

        fun drawSectionHeading(heading: String) {
            ensureSpace(34f)
            val barPaint = Paint().apply { color = Color.parseColor("#0D9488") }
            canvas.drawRoundRect(
                RectF(pageWidth - margin - 4f, y + 2f, pageWidth - margin, y + 18f),
                2f,
                2f,
                barPaint
            )
            val layout = buildRtlLayout(heading, sectionPaint, contentWidth - 12)
            canvas.save()
            canvas.translate(margin, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + 10f
        }

        fun drawParagraphsRtl(text: String, paint: TextPaint, extraGap: Float = 8f) {
            val paragraphs = text.split("\n")
            for (para in paragraphs) {
                val clean = para.trim()
                if (clean.isEmpty()) {
                    y += 6f
                    continue
                }
                val layout = buildRtlLayout(clean, paint, contentWidth)
                if (y + layout.height <= bottomLimit) {
                    canvas.save()
                    canvas.translate(margin, y)
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.height + extraGap
                } else {
                    // Draw line by line across page breaks
                    for (lineIdx in 0 until layout.lineCount) {
                        val lineStart = layout.getLineStart(lineIdx)
                        val lineEnd = layout.getLineEnd(lineIdx)
                        val lineText = clean.substring(lineStart, lineEnd)
                        val lineLayout = buildRtlLayout(lineText, paint, contentWidth)
                        ensureSpace(lineLayout.height + 4f)
                        canvas.save()
                        canvas.translate(margin, y)
                        lineLayout.draw(canvas)
                        canvas.restore()
                        y += lineLayout.height + 2f
                    }
                    y += extraGap
                }
            }
        }

        // 1. Summary Section
        drawSectionHeading("خلاصه جامع علمی")
        drawParagraphsRtl(note.summaryText, bodyPaint, extraGap = 8f)

        // 2. Key Points
        if (note.keyPoints.isNotEmpty()) {
            y += 6f
            drawSectionHeading("نکات کلیدی و امتحانی")
            note.keyPoints.forEachIndexed { idx, point ->
                drawParagraphsRtl("${idx + 1}. $point", bodyPaint, extraGap = 5f)
            }
        }

        // 3. Glossary
        if (note.glossaryItems.isNotEmpty()) {
            y += 6f
            drawSectionHeading("واژه‌نامه اصطلاحات علمی")
            note.glossaryItems.forEach { item ->
                drawParagraphsRtl("• ${item.term}: ${item.definition}", bodyPaint, extraGap = 5f)
            }
        }

        // 4. Learning Tables
        if (tables.isNotEmpty()) {
            y += 8f
            drawSectionHeading("جداول یادگیری و مرور")
            tables.forEach { table ->
                val tableTitleLayout = buildRtlLayout(table.title, sectionPaint, contentWidth)
                ensureSpace(tableTitleLayout.height + 42f)
                canvas.save()
                canvas.translate(margin, y)
                tableTitleLayout.draw(canvas)
                canvas.restore()
                y += tableTitleLayout.height + 8f

                val colCount = table.headers.size.coerceAtLeast(1)
                val colWidth = contentWidth.toFloat() / colCount
                val cellPadding = 6f
                val cellTextWidth = (colWidth - cellPadding * 2).toInt().coerceAtLeast(24)

                fun drawTableRow(cells: List<String>, isHeader: Boolean, rowIndex: Int) {
                    // RTL column order: index 0 appears on the right
                    val orderedCells = (0 until colCount).map { i -> cells.getOrElse(i) { "" } }.reversed()
                    val layouts = orderedCells.map { cellText ->
                        buildRtlLayout(
                            cellText.ifBlank { "—" },
                            if (isHeader) tableHeaderTextPaint else tableCellTextPaint,
                            cellTextWidth,
                            Layout.Alignment.ALIGN_CENTER
                        )
                    }
                    val rowHeight = (layouts.maxOfOrNull { it.height } ?: 16) + cellPadding * 2
                    ensureSpace(rowHeight + 2f)

                    val bgPaint = Paint().apply {
                        color = when {
                            isHeader -> Color.parseColor("#0F2942")
                            rowIndex % 2 == 0 -> Color.parseColor("#F8FAFC")
                            else -> Color.WHITE
                        }
                    }
                    val borderPaint = Paint().apply {
                        color = Color.parseColor("#CBD5E1")
                        style = Paint.Style.STROKE
                        strokeWidth = 0.8f
                    }

                    for (c in 0 until colCount) {
                        val left = margin + c * colWidth
                        val rect = RectF(left, y, left + colWidth, y + rowHeight)
                        canvas.drawRect(rect, bgPaint)
                        canvas.drawRect(rect, borderPaint)

                        val layout = layouts[c]
                        val textY = y + (rowHeight - layout.height) / 2f
                        canvas.save()
                        canvas.translate(left + cellPadding, textY)
                        layout.draw(canvas)
                        canvas.restore()
                    }
                    y += rowHeight
                }

                drawTableRow(table.headers, isHeader = true, rowIndex = -1)
                table.rows.forEachIndexed { idx, row ->
                    drawTableRow(row.cells, isHeader = false, rowIndex = idx)
                }
                y += 14f
            }
        }

        // 5. Images
        if (note.imageEntries.isNotEmpty()) {
            val loadedImages = note.imageEntries.mapNotNull { entry ->
                mediaStorage.loadBitmap(entry.localPath)?.let { bmp -> entry to bmp }
            }
            if (loadedImages.isNotEmpty()) {
                y += 6f
                drawSectionHeading("تصاویر و نمودارهای علمی")
                loadedImages.forEach { (entry, bmp) ->
                    val maxImgW = contentWidth.toFloat()
                    val maxImgH = 260f
                    val scale = minOf(maxImgW / bmp.width.toFloat(), maxImgH / bmp.height.toFloat(), 1f)
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val captionText = entry.caption.ifBlank { "تصویر علمی جزوه" }
                    val capLayout = buildRtlLayout(captionText, captionPaint, contentWidth, Layout.Alignment.ALIGN_CENTER)

                    ensureSpace(drawH + capLayout.height + 24f)

                    val left = margin + (contentWidth - drawW) / 2f
                    val destRect = RectF(left, y, left + drawW, y + drawH)
                    canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), destRect, Paint(Paint.FILTER_BITMAP_FLAG))
                    canvas.drawRect(destRect, Paint().apply {
                        color = Color.parseColor("#CBD5E1")
                        style = Paint.Style.STROKE
                        strokeWidth = 1f
                    })
                    y += drawH + 6f

                    canvas.save()
                    canvas.translate(margin, y)
                    capLayout.draw(canvas)
                    canvas.restore()
                    y += capLayout.height + 16f
                }
            }
        }

        drawFooter(canvas, pageNum)
        pdf.finishPage(page)

        val safeName = if (outputFileName.endsWith(".pdf", ignoreCase = true)) {
            outputFileName
        } else {
            "$outputFileName.pdf"
        }
        val outFile = mediaStorage.createExportFile(safeName)
        FileOutputStream(outFile).use { out ->
            pdf.writeTo(out)
        }
        pdf.close()
        outFile
    }

    suspend fun exportNoteToDocx(
        note: StudyNote,
        tables: List<LearningTable>,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val safeName = if (outputFileName.endsWith(".docx", ignoreCase = true)) {
            outputFileName
        } else {
            "$outputFileName.docx"
        }
        val outFile = mediaStorage.createExportFile(safeName)

        // Prepare images to embed
        val embeddedImages = mutableListOf<EmbeddedDocxImage>()
        note.imageEntries.forEachIndexed { index, entry ->
            val bmp = mediaStorage.loadBitmap(entry.localPath)
            if (bmp != null) {
                val baos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.PNG, 92, baos)
                val bytes = baos.toByteArray()
                val maxWidthPx = 480.0
                val scale = minOf(maxWidthPx / bmp.width.toDouble(), 1.0)
                val emuPerPx = 9525L
                val widthEmu = (bmp.width * scale * emuPerPx).toLong().coerceAtLeast(914400L)
                val heightEmu = (bmp.height * scale * emuPerPx).toLong().coerceAtLeast(600000L)
                embeddedImages.add(
                    EmbeddedDocxImage(
                        rId = "rIdImg${index + 1}",
                        fileName = "image_${index + 1}.png",
                        bytes = bytes,
                        widthEmu = widthEmu,
                        heightEmu = heightEmu,
                        caption = entry.caption.ifBlank { "تصویر علمی ${index + 1}" }
                    )
                )
            }
        }

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            writeZipText(zip, "[Content_Types].xml", buildContentTypesXml())
            writeZipText(zip, "_rels/.rels", buildRootRelsXml())
            writeZipText(zip, "word/_rels/document.xml.rels", buildDocumentRelsXml(embeddedImages))
            writeZipText(zip, "word/styles.xml", buildStylesXml())
            writeZipText(zip, "word/document.xml", buildDocumentXml(note, tables, embeddedImages))

            embeddedImages.forEach { img ->
                zip.putNextEntry(ZipEntry("word/media/${img.fileName}"))
                zip.write(img.bytes)
                zip.closeEntry()
            }
        }
        outFile
    }

    private fun buildRtlLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
    ): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(alignment)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setLineSpacing(2f, 1.15f)
            .setIncludePad(false)
            .build()
    }

    private fun writeZipText(zip: ZipOutputStream, entryName: String, content: String) {
        zip.putNextEntry(ZipEntry(entryName))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun xmlEscape(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                '\n', '\r', '\t' -> sb.append(ch)
                else -> if (ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun buildContentTypesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="xml" ContentType="application/xml"/>
          <Default Extension="png" ContentType="image/png"/>
          <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
          <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
        </Types>
    """.trimIndent()

    private fun buildRootRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
        </Relationships>
    """.trimIndent()

    private fun buildDocumentRelsXml(images: List<EmbeddedDocxImage>): String {
        val rels = buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            appendLine("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            appendLine("""  <Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            images.forEach { img ->
                appendLine("""  <Relationship Id="${img.rId}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/${img.fileName}"/>""")
            }
            appendLine("</Relationships>")
        }
        return rels
    }

    private fun buildStylesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:docDefaults>
            <w:rPrDefault>
              <w:rPr>
                <w:rFonts w:ascii="Tahoma" w:hAnsi="Tahoma" w:cs="Vazirmatn"/>
                <w:sz w:val="22"/>
                <w:szCs w:val="22"/>
                <w:rtl/>
              </w:rPr>
            </w:rPrDefault>
            <w:pPrDefault>
              <w:pPr>
                <w:bidi/>
              </w:pPr>
            </w:pPrDefault>
          </w:docDefaults>
          <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
            <w:name w:val="Normal"/>
            <w:pPr>
              <w:bidi/>
              <w:spacing w:after="120" w:line="280" w:lineRule="auto"/>
            </w:pPr>
          </w:style>
        </w:styles>
    """.trimIndent()

    private fun buildDocumentXml(
        note: StudyNote,
        tables: List<LearningTable>,
        images: List<EmbeddedDocxImage>
    ): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine(
            """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" """ +
                """xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
                """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """ +
                """xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">"""
        )
        appendLine("<w:body>")

        // Title
        appendLine(rtlParagraph(note.title, fontSizeHalfPt = 36, bold = true, colorHex = "0F2942", spaceAfter = 100))
        val meta = buildString {
            if (note.subject.isNotBlank()) append("درس: ${note.subject} | ")
            append("پوشه: ${note.folderName}")
        }
        appendLine(rtlParagraph(meta, fontSizeHalfPt = 20, bold = false, colorHex = "0D9488", spaceAfter = 220))

        // Summary
        appendLine(rtlParagraph("خلاصه جامع علمی", fontSizeHalfPt = 28, bold = true, colorHex = "0F2942", spaceAfter = 120))
        note.summaryText.split("\n").forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty()) {
                appendLine(rtlParagraph(trimmed, fontSizeHalfPt = 22, bold = false, colorHex = "1E293B", spaceAfter = 100))
            }
        }

        // Key points
        if (note.keyPoints.isNotEmpty()) {
            appendLine(rtlParagraph("نکات کلیدی و امتحانی", fontSizeHalfPt = 28, bold = true, colorHex = "0F2942", spaceAfter = 120))
            note.keyPoints.forEachIndexed { idx, pt ->
                appendLine(rtlParagraph("${idx + 1}. $pt", fontSizeHalfPt = 22, bold = false, colorHex = "1E293B", spaceAfter = 80))
            }
        }

        // Glossary
        if (note.glossaryItems.isNotEmpty()) {
            appendLine(rtlParagraph("واژه‌نامه اصطلاحات علمی", fontSizeHalfPt = 28, bold = true, colorHex = "0F2942", spaceAfter = 120))
            note.glossaryItems.forEach { item ->
                appendLine(rtlParagraph("• ${item.term}: ${item.definition}", fontSizeHalfPt = 22, bold = false, colorHex = "1E293B", spaceAfter = 80))
            }
        }

        // Learning Tables
        if (tables.isNotEmpty()) {
            appendLine(rtlParagraph("جداول یادگیری و مرور", fontSizeHalfPt = 28, bold = true, colorHex = "0F2942", spaceAfter = 140))
            tables.forEach { table ->
                appendLine(rtlParagraph(table.title, fontSizeHalfPt = 24, bold = true, colorHex = "0D9488", spaceAfter = 100))
                appendLine(buildWordTableXml(table))
                appendLine(rtlParagraph("", fontSizeHalfPt = 16, bold = false, colorHex = "1E293B", spaceAfter = 120))
            }
        }

        // Embedded Images
        if (images.isNotEmpty()) {
            appendLine(rtlParagraph("تصاویر و نمودارهای علمی", fontSizeHalfPt = 28, bold = true, colorHex = "0F2942", spaceAfter = 140))
            images.forEachIndexed { idx, img ->
                appendLine(buildWordImageParagraph(img, docPrId = idx + 1))
                appendLine(rtlParagraph(img.caption, fontSizeHalfPt = 19, bold = false, colorHex = "475569", spaceAfter = 180, center = true))
            }
        }

        appendLine("""<w:sectPr><w:bidi/></w:sectPr>""")
        appendLine("</w:body>")
        appendLine("</w:document>")
    }

    private fun rtlParagraph(
        text: String,
        fontSizeHalfPt: Int,
        bold: Boolean,
        colorHex: String,
        spaceAfter: Int,
        center: Boolean = false
    ): String {
        val jc = if (center) """<w:jc w:val="center"/>""" else """<w:jc w:val="right"/>"""
        val boldTag = if (bold) "<w:b/><w:bCs/>" else ""
        return """
            <w:p>
              <w:pPr>
                <w:bidi/>
                $jc
                <w:spacing w:after="$spaceAfter" w:line="280" w:lineRule="auto"/>
              </w:pPr>
              <w:r>
                <w:rPr>
                  <w:rFonts w:ascii="Tahoma" w:hAnsi="Tahoma" w:cs="Vazirmatn"/>
                  $boldTag
                  <w:color w:val="$colorHex"/>
                  <w:sz w:val="$fontSizeHalfPt"/>
                  <w:szCs w:val="$fontSizeHalfPt"/>
                  <w:rtl/>
                </w:rPr>
                <w:t xml:space="preserve">${xmlEscape(text)}</w:t>
              </w:r>
            </w:p>
        """.trimIndent()
    }

    private fun buildWordTableXml(table: LearningTable): String {
        val cols = table.headers.size.coerceAtLeast(1)
        val colWidthDxa = 9000 / cols
        return buildString {
            appendLine("<w:tbl>")
            appendLine(
                """
                <w:tblPr>
                  <w:bidiVisual/>
                  <w:tblW w:w="9000" w:type="dxa"/>
                  <w:tblBorders>
                    <w:top w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
                    <w:bottom w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
                    <w:left w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
                    <w:right w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
                    <w:insideH w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
                    <w:insideV w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
                  </w:tblBorders>
                </w:tblPr>
                """.trimIndent()
            )
            append("<w:tblGrid>")
            repeat(cols) { append("""<w:gridCol w:w="$colWidthDxa"/>""") }
            appendLine("</w:tblGrid>")

            // Header row
            appendLine("<w:tr><w:trPr><w:tblHeader/></w:trPr>")
            table.headers.forEach { header ->
                appendLine(tableCellXml(header, colWidthDxa, isHeader = true, shaded = false))
            }
            appendLine("</w:tr>")

            // Data rows
            table.rows.forEachIndexed { rowIdx, row ->
                appendLine("<w:tr>")
                for (c in 0 until cols) {
                    val cellText = row.cells.getOrElse(c) { "—" }
                    appendLine(tableCellXml(cellText, colWidthDxa, isHeader = false, shaded = rowIdx % 2 == 0))
                }
                appendLine("</w:tr>")
            }
            appendLine("</w:tbl>")
        }
    }

    private fun tableCellXml(text: String, widthDxa: Int, isHeader: Boolean, shaded: Boolean): String {
        val fill = when {
            isHeader -> "0F2942"
            shaded -> "F1F5F9"
            else -> "FFFFFF"
        }
        val textColor = if (isHeader) "FFFFFF" else "1E293B"
        val boldTag = if (isHeader) "<w:b/><w:bCs/>" else ""
        return """
            <w:tc>
              <w:tcPr>
                <w:tcW w:w="$widthDxa" w:type="dxa"/>
                <w:shd w:val="clear" w:color="auto" w:fill="$fill"/>
                <w:tcMar>
                  <w:top w:w="80" w:type="dxa"/>
                  <w:bottom w:w="80" w:type="dxa"/>
                  <w:left w:w="100" w:type="dxa"/>
                  <w:right w:w="100" w:type="dxa"/>
                </w:tcMar>
              </w:tcPr>
              <w:p>
                <w:pPr><w:bidi/><w:jc w:val="center"/></w:pPr>
                <w:r>
                  <w:rPr>
                    <w:rFonts w:ascii="Tahoma" w:hAnsi="Tahoma" w:cs="Vazirmatn"/>
                    $boldTag
                    <w:color w:val="$textColor"/>
                    <w:sz w:val="20"/>
                    <w:szCs w:val="20"/>
                    <w:rtl/>
                  </w:rPr>
                  <w:t xml:space="preserve">${xmlEscape(text)}</w:t>
                </w:r>
              </w:p>
            </w:tc>
        """.trimIndent()
    }

    private fun buildWordImageParagraph(img: EmbeddedDocxImage, docPrId: Int): String = """
        <w:p>
          <w:pPr><w:jc w:val="center"/><w:spacing w:after="60"/></w:pPr>
          <w:r>
            <w:drawing>
              <wp:inline distT="0" distB="0" distL="0" distR="0">
                <wp:extent cx="${img.widthEmu}" cy="${img.heightEmu}"/>
                <wp:docPr id="$docPrId" name="${xmlEscape(img.fileName)}"/>
                <a:graphic>
                  <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                    <pic:pic>
                      <pic:nvPicPr>
                        <pic:cNvPr id="$docPrId" name="${xmlEscape(img.fileName)}"/>
                        <pic:cNvPicPr/>
                      </pic:nvPicPr>
                      <pic:blipFill>
                        <a:blip r:embed="${img.rId}"/>
                        <a:stretch><a:fillRect/></a:stretch>
                      </pic:blipFill>
                      <pic:spPr>
                        <a:xfrm>
                          <a:off x="0" y="0"/>
                          <a:ext cx="${img.widthEmu}" cy="${img.heightEmu}"/>
                        </a:xfrm>
                        <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
                      </pic:spPr>
                    </pic:pic>
                  </a:graphicData>
                </a:graphic>
              </wp:inline>
            </w:drawing>
          </w:r>
        </w:p>
    """.trimIndent()

    private data class EmbeddedDocxImage(
        val rId: String,
        val fileName: String,
        val bytes: ByteArray,
        val widthEmu: Long,
        val heightEmu: Long,
        val caption: String
    )
}
