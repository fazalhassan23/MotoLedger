package com.personal.vehicleledger.providers

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper

/** How often a recording asks for a position. */
const val LOCATION_INTERVAL_MS = 5_000L

/** A source of positions for a trip recording. Both methods run on any thread; positions arrive on the main thread. */
interface LocationUpdates {
    /** Throws a [SecurityException] without location permission. */
    fun start()

    fun stop()
}

/** Android's own GPS, which needs no Google Play Services. */
class GpsUpdates(context: Context, onLocation: (Location) -> Unit) : LocationUpdates {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val listener = LocationListener { onLocation(it) }

    @SuppressLint("MissingPermission")
    override fun start() {
        // A device without GPS, such as some tablets, still has a network position.
        val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull { it in manager.allProviders } ?: return
        // No minimum distance: a phone that stays put must still report, or its stop goes unnoticed.
        // StillnessFilter keeps those fixes from being written one by one.
        manager.requestLocationUpdates(provider, LOCATION_INTERVAL_MS, 0f, listener, Looper.getMainLooper())
    }

    override fun stop() = manager.removeUpdates(listener)
}
