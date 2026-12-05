package com.personal.vehicleledger.importexport

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.pvl.domain.csv.CsvParser
import com.pvl.domain.gpx.GpxCodec
import com.pvl.domain.gpx.GpxPoint
import com.pvl.domain.report.ReportDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * FR-16 offline paginated PDF renderer.
 * Uses Android [PdfDocument] on device for full Unicode/Bengali font shaping, with a deterministic
 * pure-Kotlin PDF 1.4 multi-page writer fallback when native Android PDF JNI is unavailable (e.g. JVM tests).
 */
object PdfReportRenderer {
    private const val PAGE_WIDTH = 595  // A4 pt
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN

    fun render(doc: ReportDocument, output: OutputStream) {
        val nativeWorked = try {
            val probe = PdfDocument()
            val p = probe.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            probe.finishPage(p)
            probe.close()
            true
        } catch (_: Throwable) {
            false
        }
        if (nativeWorked) renderWithAndroidPdfDocument(doc, output)
        else renderPurePdf14(doc, output)
    }

    private fun renderWithAndroidPdfDocument(doc: ReportDocument, output: OutputStream) {
        val pdf = PdfDocument()
        val titlePaint = Paint().apply {
            color = Color.BLACK; textSize = 16f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val headingPaint = Paint().apply {
            color = Color.rgb(15, 76, 92); textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val headerRowPaint = Paint().apply {
            color = Color.BLACK; textSize = 9.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val bodyPaint = Paint().apply { color = Color.DKGRAY; textSize = 9f; isAntiAlias = true }
        val linePaint = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.75f }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN + 16f

        fun newPage() {
            canvas.drawText("Page $pageNum", PAGE_WIDTH - MARGIN - 45f, PAGE_HEIGHT - 18f, bodyPaint)
            pdf.finishPage(page)
            pageNum++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = MARGIN + 16f
        }

        fun ensureSpace(need: Float, onNewPage: (() -> Unit)? = null) {
            if (y + need > PAGE_HEIGHT - MARGIN - 24f) {
                newPage()
                onNewPage?.invoke()
            }
        }

        fun drawRow(cells: List<String>, paint: Paint) {
            if (cells.isEmpty()) return
            val colW = CONTENT_WIDTH / cells.size
            cells.forEachIndexed { i, text ->
                val maxChars = ((colW - 6f) / 5.2f).toInt().coerceAtLeast(4)
                val trimmed = if (text.length > maxChars) text.take(maxChars - 1) + "…" else text
                canvas.drawText(trimmed, MARGIN + i * colW, y, paint)
            }
            y += 14f
        }

        canvas.drawText(doc.title, MARGIN, y, titlePaint)
        y += 20f
        doc.metadata.forEach { (k, v) ->
            ensureSpace(14f)
            canvas.drawText("$k: $v", MARGIN, y, bodyPaint)
            y += 13f
        }
        y += 6f
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 16f

        if (doc.isEmpty) {
            canvas.drawText("No records available for the selected filters.", MARGIN, y, bodyPaint)
            y += 16f
        } else {
            for (sec in doc.sections) {
                ensureSpace(34f)
                canvas.drawText(sec.title, MARGIN, y, headingPaint)
                y += 16f
                sec.summaryPairs.forEach { (k, v) ->
                    ensureSpace(14f)
                    canvas.drawText("$k: $v", MARGIN + 8f, y, bodyPaint)
                    y += 13f
                }
                if (sec.headers.isNotEmpty()) {
                    fun drawTableHeader() {
                        drawRow(sec.headers, headerRowPaint)
                        canvas.drawLine(MARGIN, y - 10f, PAGE_WIDTH - MARGIN, y - 10f, linePaint)
                    }
                    ensureSpace(28f)
                    drawTableHeader()
                    for (row in sec.rows) {
                        ensureSpace(16f) {
                            canvas.drawText("${sec.title} (cont.)", MARGIN, y, headingPaint)
                            y += 15f
                            drawTableHeader()
                        }
                        drawRow(row, bodyPaint)
                    }
                }
                y += 10f
            }
        }

        doc.disclaimers.forEach { note ->
            ensureSpace(16f)
            canvas.drawText("Note: $note", MARGIN, y, bodyPaint)
            y += 14f
        }

        canvas.drawText("Page $pageNum", PAGE_WIDTH - MARGIN - 45f, PAGE_HEIGHT - 18f, bodyPaint)
        pdf.finishPage(page)
        pdf.writeTo(output)
        pdf.close()
    }

    private fun renderPurePdf14(doc: ReportDocument, output: OutputStream) {
        val lines = mutableListOf<Pair<Boolean, String>>()
        lines += true to doc.title
        doc.metadata.forEach { (k, v) -> lines += false to "$k: $v" }
        lines += false to "----------------------------------------"
        if (doc.isEmpty) {
            lines += false to "No records available for the selected filters."
        } else {
            for (sec in doc.sections) {
                lines += true to sec.title
                sec.summaryPairs.forEach { (k, v) -> lines += false to "  $k: $v" }
                if (sec.headers.isNotEmpty()) {
                    lines += true to sec.headers.joinToString(" | ")
                    sec.rows.forEach { r -> lines += false to r.joinToString(" | ") }
                }
            }
        }
        doc.disclaimers.forEach { lines += false to "Note: $it" }

        val linesPerPage = 52
        val pages = lines.chunked(linesPerPage).ifEmpty { listOf(emptyList()) }
        val objects = mutableListOf<String>()
        // 1: Catalog, 2: Pages, 3: Font Regular, 4: Font Bold
        val pageIds = mutableListOf<Int>()
        val contentIds = mutableListOf<Int>()
        var nextId = 5
        for (i in pages.indices) {
            pageIds += nextId++
            contentIds += nextId++
        }
        objects += "<< /Type /Catalog /Pages 2 0 R >>"
        objects += "<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pages.size} >>"
        objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"
        objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>"

        for (i in pages.indices) {
            val stream = buildString {
                append("BT\n")
                var y = 800
                for ((bold, txt) in pages[i]) {
                    val font = if (bold) "/F2" else "/F1"
                    val size = if (bold) 10 else 9
                    val safe = txt.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)").take(95)
                    append("$font $size Tf 36 $y Td ($safe) Tj -36 ${-y} Td\n")
                    y -= 14
                }
                append("/F1 8 Tf 520 20 Td (Page ${i + 1}) Tj\nET\n")
            }
            objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $PAGE_WIDTH $PAGE_HEIGHT] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${contentIds[i]} 0 R >>"
            objects += "<< /Length ${stream.toByteArray(Charsets.ISO_8859_1).size} >>\nstream\n$stream\nendstream"
        }

        val baos = ByteArrayOutputStream()
        fun writeAscii(s: String) = baos.write(s.toByteArray(Charsets.ISO_8859_1))
        writeAscii("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        objects.forEachIndexed { idx, body ->
            offsets += baos.size()
            writeAscii("${idx + 1} 0 obj\n$body\nendobj\n")
        }
        val xrefPos = baos.size()
        writeAscii("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { off -> writeAscii("%010d 00000 n \n".format(off)) }
        writeAscii("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        output.write(baos.toByteArray())
        output.flush()
    }
}

/** Shares generated reports, CSVs, and GPX exports cleanly via FileProvider. */
object SelectiveExporter {
    fun writeCacheFileAndShareIntent(
        context: Context,
        filename: String,
        mimeType: String,
        writeContent: (OutputStream) -> Unit,
    ): Intent {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, filename.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        FileOutputStream(file).use(writeContent)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun exportGpx(name: String, points: List<GpxPoint>, output: OutputStream) {
        output.bufferedWriter(Charsets.UTF_8).use { w ->
            GpxCodec.write(name, points, w)
        }
    }

    fun exportTabularCsv(headers: List<String>, rows: List<List<String>>, spreadsheetSafe: Boolean, output: OutputStream) {
        output.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write(CsvParser.line(headers, spreadsheetSafe))
            rows.forEach { w.write(CsvParser.line(it, spreadsheetSafe)) }
        }
    }
}
