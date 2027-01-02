package com.personal.vehicleledger.tracking

import com.personal.vehicleledger.data.db.TripPointEntity
import com.pvl.domain.FilterConfig
import com.pvl.domain.Geo
import com.pvl.domain.GeoPoint
import com.pvl.domain.GpsSample

/** Distance, moving time and stops of the trip being recorded, added up point by point. */
internal class LiveTripTotals {
    private val accepted = mutableListOf<GpsSample>()
    private var stopAnchor: GpsSample? = null
    private var anchorCountedAsStop = false

    val samples: List<GpsSample> get() = accepted
    val lastSample: GpsSample? get() = accepted.lastOrNull()
    var distanceM = 0.0
        private set
    var movingMs = 0L
        private set
    var stops = 0
        private set
    val movingAvgSpeedMps: Double? get() = if (movingMs > 0L) distanceM / (movingMs / 1000.0) else null

    fun clear() = restore(emptyList(), distanceM = 0.0, movingMs = 0L, stops = 0)

    /** Continues from a trip that was already under way. */
    fun restore(samples: List<GpsSample>, distanceM: Double, movingMs: Long, stops: Int) {
        accepted.clear()
        accepted += samples
        this.distanceM = distanceM
        this.movingMs = movingMs
        this.stops = stops
        stopAnchor = samples.lastOrNull()
        anchorCountedAsStop = false
    }

    /** Takes in [sample] and returns the speed there, if known. */
    fun add(sample: GpsSample, config: FilterConfig): Double? {
        var speedMps = sample.speedMps?.toDouble()
        val previous = lastSample
        if (previous != null && previous.segment == sample.segment) {
            val elapsedMs = sample.elapsedMs - previous.elapsedMs
            if (elapsedMs in 1L..config.gapMs) {
                val stepM = distanceBetween(previous, sample)
                val stepSpeedMps = stepM / (elapsedMs / 1000.0)
                distanceM += stepM
                if (speedMps == null) speedMps = stepSpeedMps
                if (stepSpeedMps >= config.movingSpeedMps) movingMs += elapsedMs
            }
        }
        countStop(sample, config)
        accepted += sample
        return speedMps
    }

    /** A stop counts once, as soon as it has lasted long enough within a small circle. */
    private fun countStop(sample: GpsSample, config: FilterConfig) {
        val anchor = stopAnchor
        if (anchor == null || sample.segment != anchor.segment || distanceBetween(anchor, sample) > config.stopRadiusM) {
            stopAnchor = sample
            anchorCountedAsStop = false
        } else if (!anchorCountedAsStop && sample.elapsedMs - anchor.elapsedMs >= config.stopMinMs) {
            stops++
            anchorCountedAsStop = true
        }
    }

    fun removeLastSample(): GpsSample = accepted.removeAt(accepted.lastIndex)

    private fun distanceBetween(a: GpsSample, b: GpsSample) = Geo.haversine(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))
}

internal fun TripPointEntity.toGpsSample() = GpsSample(
    epochMs = capturedMs,
    elapsedMs = (elapsedNanos ?: (capturedMs * 1_000_000L)) / 1_000_000L,
    lat = latitude,
    lon = longitude,
    accuracyM = accuracyM,
    speedMps = speedMps,
    altitudeM = altitudeM,
    segment = segmentNo,
)
