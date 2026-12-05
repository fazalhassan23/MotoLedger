package com.pvl.domain

import java.math.BigDecimal
import java.math.RoundingMode

data class StationPriceView(
    val stationId: String, val name: String, val point: GeoPoint?, val price: BigDecimal?, val currency: String?,
    val unit: QuantityUnit?, val fuel: FuelFamily?, val observedMs: Long?,
)

/** ALG-06 station ranking: only valid, fresh prices of the same fuel/unit/currency are compared. */
object StationRanking {
    data class Ranked(val station: StationPriceView, val straightLineM: Double?, val stale: Boolean, val comparable: Boolean)

    fun rank(
        stations: List<StationPriceView>, from: GeoPoint?, fuel: FuelFamily, unit: QuantityUnit, currency: String,
        nowMs: Long, freshnessMs: Long = 24 * 3600_000L, sortByPrice: Boolean,
    ): List<Ranked> {
        val ranked = stations.map { s ->
            val stale = s.observedMs == null || nowMs - s.observedMs > freshnessMs
            val comparable = s.price != null && s.fuel == fuel && s.unit == unit && s.currency == currency && !stale
            Ranked(s, if (from != null && s.point != null) Geo.haversine(from, s.point) else null, stale, comparable)
        }
        return if (sortByPrice) ranked.filter { it.comparable }.sortedBy { it.station.price } + ranked.filter { !it.comparable }
        else ranked.sortedWith(compareBy(nullsLast()) { it.straightLineM })
    }

    /** Area average: arithmetic mean of the latest eligible price per station. */
    fun areaAverage(ranked: List<Ranked>): BigDecimal? {
        val p = ranked.filter { it.comparable }.mapNotNull { it.station.price }
        if (p.isEmpty()) return null
        return p.fold(BigDecimal.ZERO) { a, b -> a.add(b) }.divide(BigDecimal(p.size), MC)
    }
}

/** ALG-06 range-based refuel stop planning along a route. Never promises availability. */
object StopPlanner {
    data class Candidate(val stationId: String, val name: String, val alongM: Double, val offRouteM: Double, val pricePerCanonical: BigDecimal?)
    data class PlannedStop(val candidate: Candidate, val arriveLevel: BigDecimal, val refillQuantity: BigDecimal, val cost: BigDecimal?)
    data class Gap(val fromAlongM: Double, val toAlongM: Double)
    data class Plan(
        val stops: List<PlannedStop>, val gaps: List<Gap>, val fuelNeeded: BigDecimal, val estimatedCost: BigDecimal?,
        val assumptions: List<String>,
    )

    /**
     * Greedy farthest-reachable strategy: from the current position, choose the farthest candidate
     * reachable on usable fuel (level − reserve); refill to capacity; repeat. A segment without
     * any reachable candidate is reported as a [Gap].
     */
    fun plan(
        routeLengthM: Double, perKm: BigDecimal, startLevel: BigDecimal, capacity: BigDecimal, reserve: BigDecimal,
        candidates: List<Candidate>, corridorM: Double, defaultPrice: BigDecimal?,
    ): Plan {
        val assumptions = mutableListOf("Consumption ${perKm.multiply(BigDecimal(100)).setScale(2, RoundingMode.HALF_EVEN).plain()} per 100 km", "Refill to full capacity at each stop", "Distances along route are provider geometry; station detours are straight-line off-route distance")
        val usableMaxKm = { level: BigDecimal -> level.subtract(reserve, MC).max(BigDecimal.ZERO).divide(perKm, MC).toDouble() }
        val inCorridor = candidates.filter { it.offRouteM <= corridorM }.sortedBy { it.alongM }
        val stops = mutableListOf<PlannedStop>(); val gaps = mutableListOf<Gap>()
        var pos = 0.0; var level = startLevel
        var guard = 0
        while (guard++ < 1000) {
            val reachM = pos + usableMaxKm(level) * 1000
            if (reachM >= routeLengthM) break
            val next = inCorridor.filter { it.alongM > pos && it.alongM <= reachM }.maxByOrNull { it.alongM }
            if (next == null) { gaps += Gap(pos, routeLengthM); break }
            val used = perKm.multiply(BigDecimal((next.alongM - pos) / 1000.0), MC)
            val arrive = level.subtract(used, MC)
            val refill = capacity.subtract(arrive, MC).max(BigDecimal.ZERO)
            val price = next.pricePerCanonical ?: defaultPrice
            stops += PlannedStop(next, arrive, refill, price?.multiply(refill, MC))
            pos = next.alongM; level = capacity
        }
        val needed = perKm.multiply(BigDecimal(routeLengthM / 1000.0), MC)
        return Plan(stops, gaps, needed, defaultPrice?.multiply(needed, MC), assumptions)
    }
}

/** ALG-07 receipt & odometer text parsing. Produces ranked candidates that always require review. */
object ReceiptParser {
    data class Candidates(
        val quantity: BigDecimal?, val unitPrice: BigDecimal?, val total: BigDecimal?, val consistent: Boolean,
        val dateText: String?, val stationLine: String?, val allNumbers: List<BigDecimal>,
        val odometer: BigDecimal? = null,
    )

    private val number = Regex("(?<![\\d/:-])(\\d{1,6}(?:[.,]\\d{1,3})?)(?![\\d/:-])")
    private val litreHint = Regex("(?i)(\\d+[.,]\\d+|\\d+)\\s*(?:l|ltr|litre|liter|lit|kg|m3|m³|scm|kwh|লিটার|কেজি|ঘনমিটার)\\b")
    private val priceHint = Regex("(?i)(rate|price|/l|/kg|/m3|/kwh|per\\s*(?:l|kg|m3|kwh)|unit|টাকা|দর|মূল্য)")
    private val totalHint = Regex("(?i)(total|amount|amt|net|paid|tk|bdt|৳|টাকা|মোট|সর্বমোট)")
    private val odoHint = Regex("(?i)(odo|odometer|mileage|km|mi|meter|মাইল|কিমি)")
    private val odoNum = Regex("\\b(\\d{1,7}(?:[.,]\\d{1})?)\\b")
    private val date = Regex("\\b(\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4})\\b")
    private val card = Regex("\\b\\d{4}[ -]?\\*{2,}|\\*{4}\\s?\\d{4}|\\b\\d{12,19}\\b")

    /** Translates Bengali Unicode digits (০–৯) into ASCII digits (0–9) before parsing. */
    fun normalizeDigits(text: String): String = buildString(text.length) {
        for (ch in text) {
            if (ch in '\u09E6'..'\u09EF') append(('0'.code + (ch.code - '\u09E6'.code)).toChar())
            else append(ch)
        }
    }

    fun parse(text: String): Candidates {
        val norm = normalizeDigits(text)
        val lines = norm.lines().map { it.trim() }.filter { it.isNotEmpty() }
        fun nums(line: String) = if (card.containsMatchIn(line) || date.containsMatchIn(line)) number.findAll(line.replace(date, "")).mapNotNull { it.value.replace(',', '.').toBigDecimalOrNull() }.toList()
            else number.findAll(line).mapNotNull { it.value.replace(',', '.').toBigDecimalOrNull() }.toList()
        val all = lines.filterNot { card.containsMatchIn(it) }.flatMap { nums(it) }.distinct()
        val qtyCandidates = lines.flatMap { l -> litreHint.findAll(l).mapNotNull { it.groupValues[1].replace(',', '.').toBigDecimalOrNull() } }.ifEmpty { all }
        val priceCandidates = lines.filter { priceHint.containsMatchIn(it) }.flatMap { nums(it) }.ifEmpty { all }
        val totalCandidates = lines.filter { totalHint.containsMatchIn(it) }.flatMap { nums(it) }.ifEmpty { all }

        var best: Triple<BigDecimal, BigDecimal, BigDecimal>? = null; var bestErr = BigDecimal("1E9")
        for (q in qtyCandidates) for (p in priceCandidates) for (t in totalCandidates) {
            if (q.signum() <= 0 || p.signum() <= 0 || t.signum() <= 0 || q == t || p == t) continue
            val err = q.multiply(p).subtract(t).abs().divide(t, MC)
            if (err < bestErr) { bestErr = err; best = Triple(q, p, t) }
        }
        val consistent = best != null && bestErr <= BigDecimal("0.01")
        val stationLine = lines.firstOrNull { l -> l.any { it.isLetter() } && !totalHint.containsMatchIn(l) }
        val odoCandidate = lines.filter { odoHint.containsMatchIn(it) }
            .takeIf { it.isNotEmpty() }
            ?.let { parseOdometer(it.joinToString("\n")) }
        return if (consistent) Candidates(best!!.first, best.second, best.third, true, date.find(norm)?.value, stationLine, all, odoCandidate)
        else Candidates(null, null, totalCandidates.maxOrNull(), false, date.find(norm)?.value, stationLine, all, odoCandidate)
    }

    /** Extracts a plausible instrument-cluster odometer reading from normalized OCR text. */
    fun parseOdometer(text: String): BigDecimal? {
        val norm = normalizeDigits(text)
        val lines = norm.lines().map { it.trim() }.filter { it.isNotEmpty() && !card.containsMatchIn(it) }
        val priorityLines = lines.filter { odoHint.containsMatchIn(it) }.ifEmpty { lines }
        val candidates = priorityLines.flatMap { l ->
            val cleaned = l.replace(date, "").replace(Regex("\\d{1,2}:\\d{2}"), "")
            odoNum.findAll(cleaned).mapNotNull { m ->
                m.groupValues[1].replace(',', '.').toBigDecimalOrNull()
            }.filter { v ->
                v >= BigDecimal.ONE && v <= BigDecimal("9999999")
            }.toList()
        }
        // Prefer integer or .1 cluster totals with more digits (e.g., 45231 over small trip/temp numbers)
        return candidates.maxByOrNull { v ->
            val intDigits = v.toBigInteger().toString().length
            intDigits * 1_000_000L + v.toLong()
        }
    }
}
