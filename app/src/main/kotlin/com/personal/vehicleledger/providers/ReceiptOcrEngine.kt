package com.personal.vehicleledger.providers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.pvl.domain.ReceiptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import kotlin.coroutines.resume

data class OcrScanResult(
    val rawText: String,
    val candidates: ReceiptParser.Candidates,
    val note: String,
)

/**
 * FR-07 offline receipt OCR engine using bundled ML Kit Latin text recognizer.
 * Normalizes EXIF rotation and scales bitmaps cleanly; never uploads receipts.
 */
class ReceiptOcrEngine(
    private val context: Context,
    private val recognizeText: suspend (Bitmap) -> String = ::recognizeWithMlKit,
) {
    suspend fun scanUri(uri: Uri): OcrScanResult? = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        val bmp = decodeRotatedBounded(bytes) ?: return@withContext null
        val rawText = recognizeText(bmp)
        val candidates = ReceiptParser.parse(rawText)
        val note = if (candidates.consistent) {
            "Consistent match (Q × Price ≈ Total). Confirm before saving."
        } else {
            "Could not verify consistent quantity × price = total (handwritten, blurry, or Bengali script requires manual entry)."
        }
        OcrScanResult(rawText, candidates, note)
    }

    /** Captures and parses an instrument-cluster photo into a plausible odometer reading. */
    suspend fun scanOdometerUri(uri: Uri): Pair<String, BigDecimal?> = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext ("" to null)
        val bmp = decodeRotatedBounded(bytes) ?: return@withContext ("" to null)
        val rawText = recognizeText(bmp)
        rawText to ReceiptParser.parseOdometer(rawText)
    }

    private fun decodeRotatedBounded(bytes: ByteArray, maxDim: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
        val rawBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null

        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val deg = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (deg == 0f) return rawBmp
        val m = Matrix().apply { postRotate(deg) }
        return Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true).also {
            if (it != rawBmp) rawBmp.recycle()
        }
    }
}

private suspend fun recognizeWithMlKit(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val image = InputImage.fromBitmap(bitmap, 0)
    recognizer.process(image)
        .addOnSuccessListener { visionText ->
            recognizer.close()
            if (cont.isActive) cont.resume(visionText.text)
        }
        .addOnFailureListener {
            recognizer.close()
            if (cont.isActive) cont.resume("")
        }
}
