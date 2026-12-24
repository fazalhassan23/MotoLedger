package com.personal.vehicleledger.providers

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The parts that use Google's libraries in the standard flavor, here with free software only, as
 * F-Droid requires.
 */
object DeviceServices {
    const val TEXT_READER = "Tesseract"
    const val PHOTO_PRIVACY = "Receipt and odometer photos are read on this phone and are not sent anywhere."

    private const val LANGUAGE = "eng"

    fun locationUpdates(context: Context, onLocation: (Location) -> Unit): LocationUpdates = GpsUpdates(context, onLocation)

    @SuppressLint("MissingPermission")
    suspend fun lastLocation(context: Context): Location? = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(LocationManager::class.java)
        manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** Returns an empty text if nothing can be read. */
    suspend fun readText(context: Context, bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        runCatching {
            val dataDir = installLanguageData(context)
            val reader = TessBaseAPI()
            try {
                check(reader.init(dataDir.path, LANGUAGE))
                reader.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                reader.setImage(bitmap)
                reader.getUTF8Text().orEmpty()
            } finally {
                reader.recycle()
            }
        }.getOrDefault("")
    }

    /** Tesseract reads its language data from a file, so it is copied out of the app once per app version. */
    private fun installLanguageData(context: Context): File {
        val dataDir = File(context.noBackupFilesDir, "tesseract")
        val file = File(dataDir, "tessdata/$LANGUAGE.traineddata")
        val asset = "tessdata/$LANGUAGE.traineddata"
        val installedAt = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        if (file.lastModified() < installedAt) {
            file.parentFile?.mkdirs()
            // Copied under another name first, so a half-finished copy is never used.
            val copy = File(file.path + ".part")
            context.assets.open(asset).use { input -> copy.outputStream().use { input.copyTo(it) } }
            check(copy.renameTo(file))
        }
        return dataDir
    }
}
