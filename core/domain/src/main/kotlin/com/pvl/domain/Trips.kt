package com.pvl.domain

import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDateTime
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoPoint(val lat: Double, val lon: Double) {
    init { require(lat in -90.0..90.0 && lon in -180.0..180.0) { "Invalid coordinate" } }
}

object Geo {
    private const val R = 6_371_008.8 // mean Earth radius, metres

    fun haversine(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat); val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Minimum distance from [p] to polyline and distance along the route at the projection (equirectangular local approx). */
    fun projectOnto(p: GeoPoint, line: List<GeoPoint>): Pair<Double, Double>? {
        if (line.size < 2) return null
        var best = Double.MAX_VALUE; var along = 0.0; var cum = 0.0
        for (i in 0 until line.size - 1) {
            val a = line[i]; val b = line[i + 1]
            val lat0 = Math.toRadians((a.lat + b.lat) / 2)
            fun xy(g: GeoPoint) = Pair(Math.toRadians(g.lon) * cos(lat0) * R, Math.toRadians(g.lat) * R)
            val (ax, ay) = xy(a); val (bx, by) = xy(b); val (px, py) = xy(p)
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
            val cx = ax + t * dx; val cy = ay + t * dy
            val d = sqrt((px - cx).pow(2) + (py - cy).pow(2))
            val segLen = haversine(a, b)
            if (d < best) { best = d; along = cum + t * segLen }
            cum += segLen
        }
        return best to along
    }

    fun length(line: List<GeoPoint>): Double = line.zipWithNext().sumOf { (a, b) -> haversine(a, b) }
}

/** A raw GPS sample. [elapsedMs] is monotonic (elapsedRealtime) for durations; [epochMs] for wall time. */
data class GpsSample(
    val epochMs: Long, val elapsedMs: Long, val lat: Double, val lon: Double,
    val accuracyM: Float?, val speedMps: Float?, val altitudeM: Double?, val segment: Int,
)

data class FilterConfig(
    val maxAccuracyM: Float = 50f,
    val gapMs: Long = 120_000,
    val maxPlausibleSpeedMps: Double = 70.0, // ~250 km/h, conservative for road vehicles
    val movingSpeedMps: Double = 1.0,
    val stopRadiusM: Double = 50.0,
    val stopMinMs: Long = 180_000,
    val minMoveM: Double = 10.0,
    val stillMs: Long = 15_000,
)

data class SampleDecision(val sample: GpsSample, val accepted: Boolean, val reason: String?)

data class TripStats(
    val distanceM: Double, val activeMs: Long, val movingMs: Long, val maxSpeedMps: Double?,
    val avgSpeedMps: Double?, val movingAvgSpeedMps: Double?, val stops: List<Stop>,
)

data class Stop(val startEpochMs: Long, val endEpochMs: Long, val lat: Double, val lon: Double)

/**
 * Notices that a segment began at a wrong place, such as an old cached fix. Every true fix after it
 * looks like an impossible jump, so without this the trip would record nothing until [FilterConfig.gapMs].
 */
class WrongStartDetector(private val cfg: FilterConfig = FilterConfig()) {
    private val jumps = mutableListOf<GpsSample>()

    /**
     * Takes each [decision] in order, with the samples [accepted] before it. Once [CONFIRMING_FIXES] rejected
     * fixes agree with each other against a segment's only accepted sample, returns them: they are the true
     * start, and that sample should be dropped.
     */
    fun onDecision(accepted: List<GpsSample>, decision: SampleDecision): List<GpsSample>? {
        if (decision.accepted) jumps.clear()
        if (decision.reason != "IMPOSSIBLE_JUMP") return null
        val sample = decision.sample
        when (jumps.lastOrNull()?.let { TripMath.filterSample(it, sample, cfg).reason }) {
            null -> jumps += sample
            "IMPOSSIBLE_JUMP" -> { jumps.clear(); jumps += sample }
            else -> return null
        }
        val start = accepted.lastOrNull() ?: return null
        val onlySampleInSegment = accepted.getOrNull(accepted.size - 2)?.segment != start.segment
        if (!onlySampleInSegment || jumps.size < CONFIRMING_FIXES) return null
        return jumps.toList().also { jumps.clear() }
    }

    companion object {
        const val CONFIRMING_FIXES = 3
    }
}

/**
 * Picks the GPS fixes worth recording: every one at least [FilterConfig.minMoveM] from the last. While the phone
 * stays put, only the latest fix is remembered. It is recorded when the phone moves on or recording ends, so the
 * trip shows how long the stop lasted, and also after each [FilterConfig.stopMinMs], so the stop is counted
 * while it lasts. That is longer than [FilterConfig.gapMs], so GPS wobble in between never adds distance.
 */
class StillnessFilter(private val cfg: FilterConfig = FilterConfig()) {
    private var last: GpsSample? = null
    private var latestStill: GpsSample? = null

    fun toRecord(sample: GpsSample): List<GpsSample> {
        if (!hasValidPosition(sample)) return listOf(sample)
        val from = last
        if (from == null || from.segment != sample.segment || distance(from, sample) >= cfg.minMoveM) {
            return listOfNotNull(finish(), sample).also { last = sample }
        }
        val isUsable = (sample.accuracyM ?: 0f) <= cfg.maxAccuracyM && sample.elapsedMs > from.elapsedMs
        if (!isUsable) return emptyList()
        if (sample.elapsedMs - from.elapsedMs >= cfg.stopMinMs) {
            last = sample
            latestStill = null
            return listOf(sample)
        }
        latestStill = sample
        return emptyList()
    }

    /** Starts over, and returns the last fix of a stop that is still to be recorded. */
    fun finish(): GpsSample? {
        val from = last
        val still = latestStill
        last = null
        latestStill = null
        return still?.takeIf { from != null && it.elapsedMs - from.elapsedMs >= cfg.stillMs }
    }

    private fun hasValidPosition(s: GpsSample) = s.lat in -90.0..90.0 && s.lon in -180.0..180.0

    private fun distance(a: GpsSample, b: GpsSample) = Geo.haversine(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))
}

/** ALG-05 trip filtering and statistics. */
object TripMath {
    /** Accepts/rejects a single sample relative to the last accepted sample. */
    fun filterSample(prev: GpsSample?, s: GpsSample, cfg: FilterConfig = FilterConfig()): SampleDecision {
        val reason = when {
            s.lat !in -90.0..90.0 || s.lon !in -180.0..180.0 -> "INVALID_COORDINATE"
            s.accuracyM != null && s.accuracyM > cfg.maxAccuracyM -> "LOW_ACCURACY"
            prev != null && s.segment == prev.segment && s.elapsedMs <= prev.elapsedMs -> "OUT_OF_ORDER"
            // The same place again after a while is a stop, not a repeated fix.
            prev != null && s.lat == prev.lat && s.lon == prev.lon && s.segment == prev.segment &&
                s.elapsedMs - prev.elapsedMs < cfg.stillMs -> "DUPLICATE"
            prev != null && s.segment == prev.segment && s.elapsedMs - prev.elapsedMs < cfg.gapMs -> {
                val d = Geo.haversine(GeoPoint(prev.lat, prev.lon), GeoPoint(s.lat, s.lon))
                val dt = (s.elapsedMs - prev.elapsedMs) / 1000.0
                val slack = (s.accuracyM ?: 0f) + (prev.accuracyM ?: 0f)
                if ((d - slack) / dt > cfg.maxPlausibleSpeedMps) "IMPOSSIBLE_JUMP" else null
            }
            else -> null
        }
        return SampleDecision(s, reason == null, reason)
    }

    /** Accepts/rejects samples: accuracy, duplicates, out-of-order (within same segment) and implausible jumps. */
    fun filter(samples: List<GpsSample>, cfg: FilterConfig = FilterConfig()): List<SampleDecision> {
        val out = mutableListOf<SampleDecision>()
        var last: GpsSample? = null
        for (s in samples) {
            val dec = filterSample(last, s, cfg)
            out += dec
            if (dec.accepted) last = s
        }
        return out
    }

    /**
     * Distance only between consecutive accepted samples in the same segment and within the gap
     * threshold: pauses (new segment) and signal gaps are never bridged.
     */
    fun stats(accepted: List<GpsSample>, cfg: FilterConfig = FilterConfig()): TripStats {
        var dist = 0.0; var active = 0L; var moving = 0L; var maxSpeed: Double? = null
        accepted.zipWithNext().forEach { (a, b) ->
            if (a.segment != b.segment) return@forEach
            val dt = b.elapsedMs - a.elapsedMs
            if (dt <= 0) return@forEach
            active += dt
            if (dt > cfg.gapMs) return@forEach
            val d = Geo.haversine(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))
            dist += d
            val v = d / (dt / 1000.0)
            if (v >= cfg.movingSpeedMps) moving += dt
        }
        accepted.forEach { s -> s.speedMps?.toDouble()?.let { if (maxSpeed == null || it > maxSpeed!!) maxSpeed = it } }
        val avg = if (active > 0) dist / (active / 1000.0) else null
        val mavg = if (moving > 0) dist / (moving / 1000.0) else null
        return TripStats(dist, active, moving, maxSpeed, avg, mavg, stops(accepted, cfg))
    }

    /** Approximate stops: stayed within radius for at least the minimum duration. A pause (new segment) ends a stop. */
    fun stops(accepted: List<GpsSample>, cfg: FilterConfig = FilterConfig()): List<Stop> {
        val out = mutableListOf<Stop>()
        var i = 0
        while (i < accepted.size) {
            val anchor = accepted[i]
            var j = i + 1
            while (j < accepted.size && accepted[j].segment == anchor.segment && Geo.haversine(GeoPoint(anchor.lat, anchor.lon), GeoPoint(accepted[j].lat, accepted[j].lon)) <= cfg.stopRadiusM) j++
            val last = accepted[j - 1]
            if (j - 1 > i && last.elapsedMs - anchor.elapsedMs >= cfg.stopMinMs) {
                out += Stop(anchor.epochMs, last.epochMs, anchor.lat, anchor.lon); i = j
            } else i++
        }
        return out
    }

    /** Ramer–Douglas–Peucker-free simple decimation for display; originals are preserved separately. */
    fun decimate(points: List<GeoPoint>, maxPoints: Int = 1500): List<GeoPoint> {
        if (points.size <= maxPoints) return points
        val step = points.size.toDouble() / maxPoints
        return (0 until maxPoints).map { points[(it * step).toInt()] } + points.last()
    }
}

/** Working-hours trip classification. Handles windows that cross midnight (e.g. 22:00–06:00). */
data class WorkRule(val days: Set<DayOfWeek>, val startMinute: Int, val endMinute: Int) {
    fun isWork(start: LocalDateTime): Boolean {
        val m = start.hour * 60 + start.minute
        return if (startMinute <= endMinute) start.dayOfWeek in days && m in startMinute until endMinute
        else {
            // overnight: evening part belongs to the start day, early part to the previous day's window
            (m >= startMinute && start.dayOfWeek in days) || (m < endMinute && start.dayOfWeek.minus(1) in days)
        }
    }

    companion object {
        fun maskOf(days: Set<DayOfWeek>) = days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }
        fun daysOf(mask: Int) = DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()
    }
}

/** FR-17 calculator. All inputs canonical: km, quantity per km in canonical unit, price per canonical unit. */
object TripCalculator {
    data class Estimate(val quantity: BigDecimal, val cost: BigDecimal?)

    fun required(distanceKm: BigDecimal, economy: BigDecimal, unit: EconomyUnit, pricePerCanonical: BigDecimal?): DomainResult<Estimate> {
        if (distanceKm.signum() <= 0) return DomainResult.Err(DomainError.Validation("distance", "MUST_BE_POSITIVE"))
        val perKm = Economy.quantityPerKm(economy, unit) ?: return DomainResult.Err(DomainError.Validation("economy", "MUST_BE_POSITIVE"))
        if (pricePerCanonical != null && pricePerCanonical.signum() < 0) return DomainResult.Err(DomainError.Validation("price", "NEGATIVE"))
        val q = distanceKm.multiply(perKm, MC)
        return DomainResult.Ok(Estimate(q, pricePerCanonical?.multiply(q, MC)))
    }

    /** Range on usable fuel: level minus reserve (never full capacity when a level is known). */
    fun rangeKm(level: BigDecimal, reserve: BigDecimal?, economy: BigDecimal, unit: EconomyUnit): DomainResult<BigDecimal> {
        val perKm = Economy.quantityPerKm(economy, unit) ?: return DomainResult.Err(DomainError.Validation("economy", "MUST_BE_POSITIVE"))
        val usable = level.subtract(reserve ?: BigDecimal.ZERO, MC)
        if (usable.signum() < 0) return DomainResult.Ok(BigDecimal.ZERO)
        return DomainResult.Ok(usable.divide(perKm, MC))
    }

    fun efficiency(distanceKm: BigDecimal, quantity: BigDecimal, unit: EconomyUnit): DomainResult<BigDecimal> {
        val m = distanceKm.multiply(BigDecimal(1000)).toLong()
        return Economy.compute(m, quantity, unit)?.let { DomainResult.Ok(it) } ?: DomainResult.Err(DomainError.Validation("input", "MUST_BE_POSITIVE"))
    }
}
