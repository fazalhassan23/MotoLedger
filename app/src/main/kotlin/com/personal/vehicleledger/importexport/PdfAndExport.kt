package com.personal.vehicleledger.importexport

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.personal.vehicleledger.data.MediaStoreManager
import com.pvl.domain.CostClass
import com.pvl.domain.TcoSummary
import com.pvl.domain.csv.CsvParser
import com.pvl.domain.gpx.GpxCodec
import com.pvl.domain.gpx.GpxPoint
import com.pvl.domain.plain
import com.pvl.domain.report.ReportChartSeries
import com.pvl.domain.report.ReportDocument
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
        val bannerPaint = Paint().apply { color = Color.rgb(15, 76, 92); style = Paint.Style.FILL; isAntiAlias = true }
        val bannerTitlePaint = Paint().apply {
            color = Color.WHITE; textSize = 15.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val bannerSubPaint = Paint().apply { color = Color.rgb(214, 232, 238); textSize = 9f; isAntiAlias = true }
        val cardFillPaint = Paint().apply { color = Color.rgb(246, 249, 251); style = Paint.Style.FILL; isAntiAlias = true }
        val zebraPaint = Paint().apply { color = Color.rgb(244, 247, 250); style = Paint.Style.FILL }
        val headingPaint = Paint().apply {
            color = Color.rgb(15, 76, 92); textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val headerRowPaint = Paint().apply {
            color = Color.BLACK; textSize = 9.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isAntiAlias = true
        }
        val bodyPaint = Paint().apply { color = Color.DKGRAY; textSize = 9f; isAntiAlias = true }
        val smallLabelPaint = Paint().apply { color = Color.rgb(90, 102, 114); textSize = 7.5f; isAntiAlias = true }
        val linePaint = Paint().apply { color = Color.rgb(212, 220, 228); strokeWidth = 0.75f }
        val barPaint = Paint().apply { color = Color.rgb(15, 76, 92); style = Paint.Style.FILL; isAntiAlias = true }
        val chartLinePaint = Paint().apply {
            color = Color.rgb(16, 124, 92); strokeWidth = 2f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; isAntiAlias = true
        }
        val dotPaint = Paint().apply { color = Color.rgb(16, 124, 92); style = Paint.Style.FILL; isAntiAlias = true }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN

        fun drawFooter() {
            canvas.drawText("MotoLedger • Verified Offline Dossier", MARGIN, PAGE_HEIGHT - 18f, smallLabelPaint)
            canvas.drawText("Page $pageNum", PAGE_WIDTH - MARGIN - 42f, PAGE_HEIGHT - 18f, smallLabelPaint)
        }

        fun newPage() {
            drawFooter()
            pdf.finishPage(page)
            pageNum++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = MARGIN + 16f
        }

        fun ensureSpace(need: Float, onNewPage: (() -> Unit)? = null) {
            if (y + need > PAGE_HEIGHT - MARGIN - 26f) {
                newPage()
                onNewPage?.invoke()
            }
        }

        fun drawRow(cells: List<String>, paint: Paint, shaded: Boolean = false) {
            if (cells.isEmpty()) return
            if (shaded) {
                canvas.drawRect(MARGIN, y - 10f, PAGE_WIDTH - MARGIN, y + 3.5f, zebraPaint)
            }
            val colW = CONTENT_WIDTH / cells.size
            cells.forEachIndexed { i, text ->
                val maxChars = ((colW - 6f) / 5.2f).toInt().coerceAtLeast(4)
                val trimmed = if (text.length > maxChars) text.take(maxChars - 1) + "…" else text
                canvas.drawText(trimmed, MARGIN + i * colW, y, paint)
            }
            y += 14f
        }

        fun drawChartCard(chart: ReportChartSeries) {
            if (chart.points.isEmpty()) return
            ensureSpace(158f)
            val cardRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 142f)
            canvas.drawRoundRect(cardRect, 8f, 8f, cardFillPaint)
            canvas.drawText("${chart.title} (${chart.unit})", MARGIN + 10f, y + 16f, headerRowPaint)

            val vals = chart.points.map { it.second }
            val minV = vals.minOrNull() ?: 0.0
            val maxV = vals.maxOrNull() ?: 1.0
            val span = (maxV - minV).let { if (it < 1e-6) 1.0 else it }
            val stats = "Min ${"%.1f".format(minV)} • Max ${"%.1f".format(maxV)} • Latest ${"%.1f".format(vals.last())}"
            canvas.drawText(stats, MARGIN + 10f, y + 28f, smallLabelPaint)

            val plotLeft = MARGIN + 38f
            val plotRight = PAGE_WIDTH - MARGIN - 14f
            val plotTop = y + 38f
            val plotBottom = y + 122f
            val plotW = (plotRight - plotLeft).coerceAtLeast(40f)
            val plotH = (plotBottom - plotTop).coerceAtLeast(30f)

            for (step in 0..2) {
                val frac = step / 2f
                val gy = plotBottom - frac * plotH
                canvas.drawLine(plotLeft, gy, plotRight, gy, linePaint)
                val labelV = if (chart.isBar) (maxV.coerceAtLeast(1.0) * frac) else (minV + span * frac)
                canvas.drawText("%.0f".format(labelV), MARGIN + 8f, gy + 3f, smallLabelPaint)
            }

            if (chart.isBar) {
                val ceiling = maxV.coerceAtLeast(1.0)
                val slotW = plotW / chart.points.size.coerceAtLeast(1)
                val barW = (slotW * 0.6f).coerceIn(4f, 24f)
                chart.points.forEachIndexed { idx, (_, v) ->
                    val bh = ((v.coerceAtLeast(0.0) / ceiling) * plotH).toFloat()
                    val bx = plotLeft + idx * slotW + (slotW - barW) / 2f
                    canvas.drawRect(bx, plotBottom - bh, bx + barW, plotBottom, barPaint)
                }
            } else {
                val path = Path()
                chart.points.forEachIndexed { idx, (_, v) ->
                    val px = if (chart.points.size <= 1) plotLeft + plotW / 2f
                    else plotLeft + (idx.toFloat() / (chart.points.size - 1)) * plotW
                    val py = plotBottom - (((v - minV) / span) * plotH).toFloat()
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    canvas.drawCircle(px, py, 2.2f, dotPaint)
                }
                canvas.drawPath(path, chartLinePaint)
            }
            canvas.drawText(chart.points.first().first, plotLeft, y + 135f, smallLabelPaint)
            if (chart.points.size > 1) {
                val lastLbl = chart.points.last().first
                canvas.drawText(lastLbl, (plotRight - lastLbl.length * 4.2f).coerceAtLeast(plotLeft + 40f), y + 135f, smallLabelPaint)
            }
            y += 152f
        }

        fun drawTcoCharts(tco: TcoSummary) {
            fun colorFor(cls: CostClass): Int = when (cls) {
                CostClass.FUEL -> Color.rgb(230, 126, 34)
                CostClass.VARIABLE -> Color.rgb(22, 160, 133)
                CostClass.FIXED -> Color.rgb(79, 70, 229)
                CostClass.DEPRECIATION -> Color.rgb(225, 29, 72)
            }
            if (tco.slices.isNotEmpty()) {
                ensureSpace(158f)
                val cardRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 144f)
                canvas.drawRoundRect(cardRect, 8f, 8f, cardFillPaint)
                canvas.drawText("Cost Breakdown (${tco.currency})", MARGIN + 10f, y + 16f, headerRowPaint)

                val cx = MARGIN + 72f
                val cy = y + 80f
                val r = 40f
                val arcRect = RectF(cx - r, cy - r, cx + r, cy + r)
                val arcPaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 18f; isAntiAlias = true }
                val total = tco.slices.fold(BigDecimal.ZERO) { sum, slice -> sum.add(slice.amount, MathContext.DECIMAL128) }
                var startAngle = -90f
                tco.slices.forEach { s ->
                    val sweep = if (total.signum() > 0) s.amount.divide(total, MathContext.DECIMAL128)
                        .multiply(BigDecimal("360"), MathContext.DECIMAL128).toFloat() else 0f
                    arcPaint.color = colorFor(s.costClass)
                    canvas.drawArc(arcRect, startAngle, sweep, false, arcPaint)
                    startAngle += sweep
                }

                var ly = y + 40f
                val lx = MARGIN + 140f
                val swatchPaint = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
                tco.slices.forEach { s ->
                    swatchPaint.color = colorFor(s.costClass)
                    canvas.drawCircle(lx, ly - 3f, 4f, swatchPaint)
                    val amt = s.amount.setScale(2, RoundingMode.HALF_EVEN).plain()
                    canvas.drawText("${s.label}: $amt ${tco.currency} (${s.sharePercent.plain()}%)", lx + 10f, ly, bodyPaint)
                    ly += 16f
                }
                y += 154f
            }

            val visible = tco.monthlySeries.takeLast(12)
            if (visible.isNotEmpty()) {
                ensureSpace(158f)
                val cardRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 144f)
                canvas.drawRoundRect(cardRect, 8f, 8f, cardFillPaint)
                canvas.drawText("Monthly Spend (Stacked ${tco.currency})", MARGIN + 10f, y + 16f, headerRowPaint)

                val plotLeft = MARGIN + 38f
                val plotRight = PAGE_WIDTH - MARGIN - 14f
                val plotTop = y + 32f
                val plotBottom = y + 120f
                val plotW = (plotRight - plotLeft).coerceAtLeast(40f)
                val plotH = (plotBottom - plotTop).coerceAtLeast(30f)
                val maxVal = visible.maxOf { it.gross }.max(BigDecimal.ONE)
                val slotW = plotW / visible.size
                val barW = (slotW * 0.56f).coerceIn(6f, 24f)
                val segPaint = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }

                canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, linePaint)
                visible.forEachIndexed { idx, pt ->
                    val bx = plotLeft + idx * slotW + (slotW - barW) / 2f
                    var curBot = plotBottom
                    val fH = pt.fuel.divide(maxVal, MathContext.DECIMAL128).toFloat() * plotH
                    val vH = pt.variable.divide(maxVal, MathContext.DECIMAL128).toFloat() * plotH
                    val fxH = pt.fixed.divide(maxVal, MathContext.DECIMAL128).toFloat() * plotH
                    if (fH > 0.5f) {
                        segPaint.color = colorFor(CostClass.FUEL)
                        canvas.drawRect(bx, curBot - fH, bx + barW, curBot, segPaint)
                        curBot -= fH
                    }
                    if (vH > 0.5f) {
                        segPaint.color = colorFor(CostClass.VARIABLE)
                        canvas.drawRect(bx, curBot - vH, bx + barW, curBot, segPaint)
                        curBot -= vH
                    }
                    if (fxH > 0.5f) {
                        segPaint.color = colorFor(CostClass.FIXED)
                        canvas.drawRect(bx, curBot - fxH, bx + barW, curBot, segPaint)
                    }
                }
                canvas.drawText("Fuel (Orange) • Variable (Teal) • Fixed (Indigo)", plotLeft, y + 135f, smallLabelPaint)
                y += 154f
            }
        }

        // Page 1 Branded Header Banner
        val bannerRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 52f)
        canvas.drawRoundRect(bannerRect, 10f, 10f, bannerPaint)
        canvas.drawText(doc.title, MARGIN + 14f, y + 24f, bannerTitlePaint)
        canvas.drawText("MotoLedger • Verified Offline Dossier", MARGIN + 14f, y + 40f, bannerSubPaint)
        y += 64f

        doc.metadata.forEach { (k, v) ->
            ensureSpace(14f)
            canvas.drawText("$k: $v", MARGIN, y, bodyPaint)
            y += 13f
        }
        y += 6f
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 14f

        if (doc.isEmpty) {
            canvas.drawText("No records available for the selected filters.", MARGIN, y, bodyPaint)
            y += 16f
        } else {
            doc.tcoSummary?.let { drawTcoCharts(it) }
            doc.charts.forEach { ch -> drawChartCard(ch) }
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
                        drawRow(sec.headers, headerRowPaint, shaded = false)
                        canvas.drawLine(MARGIN, y - 10f, PAGE_WIDTH - MARGIN, y - 10f, linePaint)
                    }
                    ensureSpace(28f)
                    drawTableHeader()
                    sec.rows.forEachIndexed { idx, row ->
                        ensureSpace(16f) {
                            canvas.drawText("${sec.title} (cont.)", MARGIN, y, headingPaint)
                            y += 15f
                            drawTableHeader()
                        }
                        drawRow(row, bodyPaint, shaded = idx % 2 == 1)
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

        drawFooter()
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
            doc.tcoSummary?.let { tco ->
                if (tco.slices.isNotEmpty()) {
                    lines += true to "[TCO Breakdown] " + tco.slices.joinToString(", ") { "${it.label}: ${it.sharePercent.plain()}%" }
                }
            }
            doc.charts.forEach { ch ->
                val summary = ch.points.joinToString(", ") { "${it.first}:${"%.1f".format(it.second)}" }.take(70)
                lines += true to "[Chart] ${ch.title} (${ch.unit}): $summary"
            }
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
        val dir = File(context.cacheDir, MediaStoreManager.SHARED_DIR).apply { mkdirs() }
        val file = File(dir, filename.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        FileOutputStream(file).use(writeContent)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Same as [writeCacheFileAndShareIntent], for files that take long enough to write to freeze the screen. */
    suspend fun prepareShareIntent(
        context: Context,
        filename: String,
        mimeType: String,
        writeContent: (OutputStream) -> Unit,
    ): Intent = withContext(Dispatchers.IO) { writeCacheFileAndShareIntent(context, filename, mimeType, writeContent) }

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
