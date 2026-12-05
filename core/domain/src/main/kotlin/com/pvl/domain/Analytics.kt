package com.pvl.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class Direction { EXPENSE, INCOME }

data class FuelRecord(val month: YearMonth, val currency: String, val paid: BigDecimal?, val quantity: BigDecimal, val unit: QuantityUnit, val unitPrice: BigDecimal?)
data class CostRecord(val month: YearMonth, val currency: String, val amount: BigDecimal?, val direction: Direction, val category: String)

data class MoneyBucket(val fuel: BigDecimal, val expense: BigDecimal, val income: BigDecimal, val unknownCount: Int) {
    val gross: BigDecimal get() = fuel.add(expense)
    val net: BigDecimal get() = gross.subtract(income)
    operator fun plus(o: MoneyBucket) = MoneyBucket(fuel.add(o.fuel), expense.add(o.expense), income.add(o.income), unknownCount + o.unknownCount)
    companion object { val ZERO = MoneyBucket(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0) }
}

data class StationLeaderboardEntry(
    val stationName: String,
    val segmentCount: Int,
    val totalDistanceM: Long,
    val weightedEconomy: BigDecimal,
)

data class AnomalySignal(
    val latestEconomy: BigDecimal,
    val baselineEconomy: BigDecimal,
    val dropFraction: BigDecimal,
)

data class ServicePrediction(
    val avgDailyMetres: BigDecimal,
    val remainingMetres: Long,
    val daysRemaining: Long,
    val estimatedDate: LocalDate,
)

data class TripAnalyticsItem(
    val categoryName: String?,
    val distanceM: Long?,
    val estimate: BigDecimal?,
    val currency: String?,
)

data class TripTaxSummary(
    val workCount: Int,
    val workDistanceM: Long,
    val workEstimate: BigDecimal,
    val privateCount: Int,
    val privateDistanceM: Long,
    val unratedWorkCount: Int,
)

/** FR-15 aggregations. Currencies are never mixed; unknown amounts are counted, not treated as zero. */
object Analytics {
    private val workRegex = Regex("(?i).*(work|business|office|client).*")

    fun byCurrencyMonth(fuels: List<FuelRecord>, costs: List<CostRecord>): Map<String, Map<YearMonth, MoneyBucket>> {
        val out = HashMap<String, HashMap<YearMonth, MoneyBucket>>()
        fun add(cur: String, m: YearMonth, b: MoneyBucket) { val mm = out.getOrPut(cur) { HashMap() }; mm[m] = (mm[m] ?: MoneyBucket.ZERO) + b }
        fuels.forEach { f -> add(f.currency, f.month, if (f.paid == null) MoneyBucket.ZERO.copy(unknownCount = 1) else MoneyBucket.ZERO.copy(fuel = f.paid)) }
        costs.forEach { c ->
            val b = when {
                c.amount == null -> MoneyBucket.ZERO.copy(unknownCount = 1)
                c.direction == Direction.INCOME -> MoneyBucket.ZERO.copy(income = c.amount)
                else -> MoneyBucket.ZERO.copy(expense = c.amount)
            }
            add(c.currency, c.month, b)
        }
        return out.mapValues { it.value.toSortedMap() }
    }

    fun totals(byMonth: Map<YearMonth, MoneyBucket>, from: YearMonth? = null, to: YearMonth? = null): MoneyBucket =
        byMonth.filterKeys { (from == null || it >= from) && (to == null || it <= to) }.values.fold(MoneyBucket.ZERO) { a, b -> a + b }

    fun byCategory(costs: List<CostRecord>, currency: String): Map<String, BigDecimal> =
        costs.filter { it.currency == currency && it.direction == Direction.EXPENSE && it.amount != null }
            .groupBy { it.category }.mapValues { (_, l) -> l.fold(BigDecimal.ZERO) { a, c -> a.add(c.amount) } }
            .toList().sortedByDescending { it.second }.toMap()

    data class FillStats(val count: Int, val total: BigDecimal, val min: BigDecimal?, val max: BigDecimal?)

    fun fillStats(fuels: List<FuelRecord>): Map<QuantityUnit, FillStats> = fuels.groupBy { it.unit }.mapValues { (_, l) ->
        FillStats(l.size, l.fold(BigDecimal.ZERO) { a, f -> a.add(f.quantity) }, l.minOfOrNull { it.quantity }, l.maxOfOrNull { it.quantity })
    }

    /** Per-distance expenditure; null when distance unknown or zero. */
    fun perKm(amount: BigDecimal, distanceM: Long): BigDecimal? = if (distanceM <= 0) null else amount.divide(BigDecimal(distanceM).divide(BigDecimal(1000), MC), MC)

    /** Ranks stations by weighted fuel economy achieved on intervals powered by each station's fill. */
    fun stationLeaderboard(
        segments: List<ConsumptionSegment>,
        stationByFuelId: Map<String, String?>,
        unit: EconomyUnit,
    ): List<StationLeaderboardEntry> {
        val measured = segments.filter { it.quality == SegmentQuality.MEASURED && it.consumed != null && it.distanceM > 0 }
        val displayNames = HashMap<String, String>()
        val grouped = LinkedHashMap<String, MutableList<ConsumptionSegment>>()
        for (seg in measured) {
            val raw = stationByFuelId[seg.startId]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val key = raw.lowercase()
            displayNames.putIfAbsent(key, raw)
            grouped.getOrPut(key) { mutableListOf() }.add(seg)
        }
        val entries = grouped.mapNotNull { (key, list) ->
            val weighted = ConsumptionEngine.weightedEconomy(list, unit) ?: return@mapNotNull null
            StationLeaderboardEntry(
                stationName = displayNames[key] ?: key,
                segmentCount = list.size,
                totalDistanceM = list.sumOf { it.distanceM },
                weightedEconomy = weighted,
            )
        }
        return if (unit.lowerIsBetter) entries.sortedBy { it.weightedEconomy } else entries.sortedByDescending { it.weightedEconomy }
    }

    /** Detects when the latest measured interval worsens by >= [threshold] relative to prior weighted baseline. */
    fun detectConsumptionAnomaly(
        segments: List<ConsumptionSegment>,
        unit: EconomyUnit,
        threshold: BigDecimal = BigDecimal("0.15"),
    ): AnomalySignal? {
        val measured = segments.filter { it.quality == SegmentQuality.MEASURED && it.consumed != null && it.distanceM > 0 }
        if (measured.size < 4) return null
        val baseline = ConsumptionEngine.weightedEconomy(measured.dropLast(1), unit) ?: return null
        val latest = measured.last().economy(unit) ?: return null
        if (baseline.signum() <= 0) return null
        val diff = if (unit.lowerIsBetter) latest.subtract(baseline, MC) else baseline.subtract(latest, MC)
        val fraction = diff.divide(baseline, MC)
        return if (fraction >= threshold) AnomalySignal(latest, baseline, fraction) else null
    }

    /** Predicts due date for an odometer-target reminder using trailing average daily travel. */
    fun predictServiceEta(
        odoPoints: List<Pair<LocalDate, Long>>,
        dueOdoM: Long,
        today: LocalDate,
    ): ServicePrediction? {
        val sorted = odoPoints.sortedBy { it.first }
        if (sorted.size < 2) return null
        val first = sorted.first()
        val last = sorted.last()
        val spanDays = ChronoUnit.DAYS.between(first.first, last.first)
        val spanM = last.second - first.second
        if (spanDays < 7L || spanM <= 0L) return null
        val dailyM = BigDecimal(spanM).divide(BigDecimal(spanDays), MC)
        val remM = (dueOdoM - last.second).coerceAtLeast(0L)
        val daysRem = if (remM == 0L) 0L else BigDecimal(remM).divide(dailyM, 0, RoundingMode.HALF_EVEN).toLong()
        return ServicePrediction(dailyM, remM, daysRem, today.plusDays(daysRem))
    }

    /** Aggregates trip distance and reimbursement estimates by Work/Business vs Private classification. */
    fun summarizeTripsByClass(trips: List<TripAnalyticsItem>, currency: String): TripTaxSummary {
        var workCount = 0
        var workDist = 0L
        var workEst = BigDecimal.ZERO
        var privCount = 0
        var privDist = 0L
        var unratedWork = 0
        for (t in trips) {
            val isWork = t.categoryName?.let { workRegex.matches(it.trim()) } == true
            val d = t.distanceM ?: 0L
            if (isWork) {
                workCount++
                workDist += d
                if (t.estimate != null && (t.currency == null || t.currency == currency)) {
                    workEst = workEst.add(t.estimate, MC)
                } else if (t.estimate == null) {
                    unratedWork++
                }
            } else {
                privCount++
                privDist += d
            }
        }
        return TripTaxSummary(workCount, workDist, workEst, privCount, privDist, unratedWork)
    }
}
