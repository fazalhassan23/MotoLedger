package com.personal.vehicleledger.importexport

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.personal.vehicleledger.data.MediaStoreManager
import com.pvl.domain.csv.CsvParser
import com.pvl.domain.gpx.GpxCodec
import com.pvl.domain.gpx.GpxPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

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
