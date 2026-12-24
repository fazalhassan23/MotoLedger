package com.personal.vehicleledger.providers

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * The parts that use Google's libraries, for GitHub and Google Play. The fdroid flavor has the same
 * declarations without them.
 */
object DeviceServices {
    const val TEXT_READER = "ML Kit"
    const val PHOTO_PRIVACY =
        "Receipt and odometer photos are read on this phone by Google ML Kit. The photos aren't sent to Google, but ML Kit sends it technical data about its own use."

    fun locationUpdates(context: Context, onLocation: (Location) -> Unit): LocationUpdates = FusedUpdates(context, onLocation)

    @SuppressLint("MissingPermission")
    suspend fun lastLocation(context: Context): Location? = suspendCancellableCoroutine { cont ->
        runCatching {
            LocationServices.getFusedLocationProviderClient(context).lastLocation
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }.onFailure { if (cont.isActive) cont.resume(null) }
    }

    /** Returns an empty text if nothing can be read. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun readText(context: Context, bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { visionText ->
                recognizer.close()
                if (cont.isActive) cont.resume(visionText.text)
            }
            .addOnFailureListener {
                recognizer.close()
                if (cont.isActive) cont.resume("")
            }
    }
}

/** Google Play Services location, or Android's own GPS where that can't be used. */
private class FusedUpdates(context: Context, private val onLocation: (Location) -> Unit) : LocationUpdates {
    private val gps = GpsUpdates(context, onLocation)
    private val client by lazy { LocationServices.getFusedLocationProviderClient(context) }
    private var callback: LocationCallback? = null

    @SuppressLint("MissingPermission")
    override fun start() {
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_INTERVAL_MS).build()
            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) = result.locations.forEach(onLocation)
            }
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            this.callback = callback
        } catch (e: SecurityException) {
            throw e
        } catch (_: Throwable) {
            gps.start()
        }
    }

    override fun stop() {
        callback?.let { client.removeLocationUpdates(it) }
        callback = null
        gps.stop()
    }
}
