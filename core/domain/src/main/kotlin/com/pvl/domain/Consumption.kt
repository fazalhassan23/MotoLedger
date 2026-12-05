package com.pvl.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

enum class FillKind { FULL, PARTIAL, VIRTUAL, UNKNOWN }
enum class SegmentQuality { MEASURED, ESTIMATED, INVALID }

/** Input to the consumption engine: one fill on one tank, in canonical units. */
data class FillInput(
    val id: String,
    val localDateTime: String,          // ISO local date-time; ordering key with [ordinal]
    val ordinal: Int,
    val logicalOdoM: Long,
    val quantity: BigDecimal,           // canonical (L, kg, m³, kWh)
    val kind: FillKind,
    val missedPrevious: Boolean = false,
    val excludedDistanceM: Long = 0,
    val beforeLevel: BigDecimal? = null, // canonical quantity in tank before fill
    val afterLevel: BigDecimal? = null,  // canonical quantity in tank after fill
    val capacity: BigDecimal? = null,    // canonical capacity at event
    val paid: BigDecimal? = null,        // net amount actually paid
    val currency: String = "BDT",
)

data class ConsumptionSegment(
    val startId: String,
    val endId: String,
    val startOdoM: Long,
    val endOdoM: Long,
    val distanceM: Long,
    val consumed: BigDecimal?,
    val quality: SegmentQuality,
    val reason: String? = null,
    val costEstimate: BigDecimal? = null,
    val currency: String? = null,
    val priceModel: String? = null,
) {
    fun economy(unit: EconomyUnit): BigDecimal? =
        if (quality == SegmentQuality.INVALID || consumed == null) null else Economy.compute(distanceM, consumed, unit)
}

/**
 * ALG-02 full-tank / virtual-level interval engine. Pure and deterministic: the same fills always
 * produce the same segments. Weighted averages must use [weightedTotals], never a mean of ratios.
 */
object ConsumptionEngine {
    const val ALGORITHM_VERSION = 1
    private val LEVEL_TOLERANCE = BigDecimal("0.05") // 5% metered overfill tolerance, flagged elsewhere

    fun sort(fills: List<FillInput>) = fills.sortedWith(compareBy<FillInput>({ it.localDateTime }, { it.ordinal }, { it.logicalOdoM }))

    /** Post-fill level when it can be established; FULL without capacity returns null but is still an anchor. */
    fun postLevel(f: FillInput): BigDecimal? = when (f.kind) {
        FillKind.FULL -> f.capacity
        FillKind.VIRTUAL -> f.afterLevel ?: f.beforeLevel?.add(f.quantity, MC)
        else -> null
    }

    private fun isAnchor(f: FillInput) = f.kind == FillKind.FULL || (f.kind == FillKind.VIRTUAL && postLevel(f) != null)

    fun calculate(fills: List<FillInput>): List<ConsumptionSegment> {
        val sorted = sort(fills)
        val out = mutableListOf<ConsumptionSegment>()
        var anchor: FillInput? = null
        val pending = mutableListOf<FillInput>() // fills after anchor (excluding closing)

        for (f in sorted) {
            if (f.missedPrevious) {
                anchor?.let { a ->
                    out += ConsumptionSegment(a.id, f.id, a.logicalOdoM, f.logicalOdoM, f.logicalOdoM - a.logicalOdoM, null,
                        SegmentQuality.INVALID, "MISSED_PREVIOUS_FILL")
                }
                pending.clear()
                anchor = if (isAnchor(f)) f else null
                continue
            }
            val a = anchor
            if (a == null) {
                if (isAnchor(f)) anchor = f
                continue
            }
            if (!isAnchor(f)) { pending += f; continue }

            out += closeSegment(a, pending, f)
            pending.clear()
            anchor = f
        }
        return out
    }

    private fun closeSegment(a: FillInput, between: List<FillInput>, b: FillInput): ConsumptionSegment {
        val after = between + b
        val excluded = after.sumOf { it.excludedDistanceM }
        val d = b.logicalOdoM - a.logicalOdoM - excluded
        val purchased = after.fold(BigDecimal.ZERO) { s, x -> s.add(x.quantity, MC) }
        val bothFull = a.kind == FillKind.FULL && b.kind == FillKind.FULL
        var reason: String? = null
        val q: BigDecimal? = if (bothFull) {
            if (a.capacity != null && b.capacity != null && a.capacity.compareTo(b.capacity) != 0) { reason = "CAPACITY_CHANGED"; null }
            else purchased
        } else {
            val la = postLevel(a); val lb = postLevel(b)
            when {
                la == null || lb == null -> { reason = "LEVEL_OR_CAPACITY_UNKNOWN"; null }
                a.capacity != null && b.capacity != null && a.capacity.compareTo(b.capacity) != 0 -> { reason = "CAPACITY_CHANGED"; null }
                else -> purchased.add(la, MC).subtract(lb, MC)
            }
        }
        val quality = when {
            q == null -> SegmentQuality.INVALID
            d <= 0 -> { reason = if (d == 0L) "ZERO_DISTANCE" else "NEGATIVE_DISTANCE"; SegmentQuality.INVALID }
            q.signum() <= 0 -> { reason = "NON_POSITIVE_QUANTITY"; SegmentQuality.INVALID }
            bothFull -> SegmentQuality.MEASURED
            else -> SegmentQuality.ESTIMATED
        }
        val (cost, currency) = if (quality != SegmentQuality.INVALID && q != null) estimateCost(a, between, q) else (null to null)
        return ConsumptionSegment(a.id, b.id, a.logicalOdoM, b.logicalOdoM, d.coerceAtLeast(0), if (quality == SegmentQuality.INVALID) null else q,
            quality, reason, cost, currency, if (cost != null) "WEIGHTED_OPENING_INTERMEDIATE_V1" else null)
    }

    /**
     * ALG-03 burned-fuel cost: opening + intermediate purchase effective rates weighted by quantity,
     * multiplied by consumed quantity. Null when any rate is missing or currencies mix.
     */
    private fun estimateCost(a: FillInput, between: List<FillInput>, q: BigDecimal): Pair<BigDecimal?, String?> {
        val priced = listOf(a) + between
        if (priced.any { it.paid == null || it.quantity.signum() <= 0 }) return null to null
        if (priced.map { it.currency }.distinct().size != 1) return null to null
        val totalQ = priced.fold(BigDecimal.ZERO) { s, x -> s.add(x.quantity, MC) }
        val totalPaid = priced.fold(BigDecimal.ZERO) { s, x -> s.add(x.paid!!, MC) }
        val rate = totalPaid.divide(totalQ, MC)
        return rate.multiply(q, MC) to a.currency
    }

    data class Totals(val distanceM: Long, val quantity: BigDecimal, val segments: Int)

    fun weightedTotals(segments: List<ConsumptionSegment>, includeEstimated: Boolean = true): Totals {
        val ok = segments.filter { it.quality == SegmentQuality.MEASURED || (includeEstimated && it.quality == SegmentQuality.ESTIMATED) }
        return Totals(ok.sumOf { it.distanceM }, ok.fold(BigDecimal.ZERO) { s, x -> s.add(x.consumed!!, MC) }, ok.size)
    }

    fun weightedEconomy(segments: List<ConsumptionSegment>, unit: EconomyUnit, includeEstimated: Boolean = true): BigDecimal? {
        val t = weightedTotals(segments, includeEstimated)
        return Economy.compute(t.distanceM, t.quantity, unit)
    }

    /** Level sanity: 0 <= level <= capacity * (1 + tolerance). */
    fun levelWithinCapacity(level: BigDecimal, capacity: BigDecimal?): Boolean =
        level.signum() >= 0 && (capacity == null || level <= capacity.multiply(BigDecimal.ONE.add(LEVEL_TOLERANCE), MC))
}

/** ALG-03 price triangle resolution for a fuel purchase. */
object PriceMath {
    enum class Source { ENTERED, DERIVED, MISSING }

    data class Resolution(
        val quantity: BigDecimal?,
        val unitPrice: BigDecimal?,
        val paid: BigDecimal?,
        val unitPriceSource: Source,
        val paidSource: Source,
        val conflict: Boolean,
        val conflictDelta: BigDecimal? = null,
    )

    fun fractionDigits(currency: String): Int = try { Currency.getInstance(currency).defaultFractionDigits.coerceAtLeast(0) } catch (_: Exception) { 2 }

    /**
     * Given any two of quantity / unit price / paid, derive the third. When all three are present,
     * flag a conflict if |q*p - paid| exceeds one minor unit plus quantity rounding tolerance.
     * Discount: [discount] is subtracted from gross (q*p) exactly once to give net paid.
     */
    fun resolve(quantity: BigDecimal?, unitPrice: BigDecimal?, paid: BigDecimal?, currency: String, discount: BigDecimal? = null): Resolution {
        val fd = fractionDigits(currency)
        val minor = BigDecimal.ONE.movePointLeft(fd)
        val disc = discount ?: BigDecimal.ZERO
        return when {
            quantity != null && unitPrice != null && paid != null -> {
                val expected = quantity.multiply(unitPrice, MC).subtract(disc, MC)
                // tolerance: one minor unit + price * 0.005 (half of last displayed quantity digit at 2dp)
                val tol = minor.add(unitPrice.multiply(BigDecimal("0.005"), MC), MC)
                val delta = expected.subtract(paid, MC)
                Resolution(quantity, unitPrice, paid, Source.ENTERED, Source.ENTERED, delta.abs() > tol, delta)
            }
            quantity != null && unitPrice != null -> {
                val net = quantity.multiply(unitPrice, MC).subtract(disc, MC).setScale(fd, RoundingMode.HALF_EVEN)
                Resolution(quantity, unitPrice, net, Source.ENTERED, Source.DERIVED, false)
            }
            quantity != null && paid != null -> {
                val p = if (quantity.signum() == 0) null else paid.add(disc, MC).divide(quantity, MC).setScale(4, RoundingMode.HALF_EVEN).stripTrailingZeros()
                Resolution(quantity, p, paid, if (p == null) Source.MISSING else Source.DERIVED, Source.ENTERED, false)
            }
            unitPrice != null && paid != null -> {
                val q = if (unitPrice.signum() == 0) null else paid.add(disc, MC).divide(unitPrice, MC).setScale(3, RoundingMode.HALF_EVEN)
                Resolution(q, unitPrice, paid, Source.ENTERED, Source.ENTERED, false)
            }
            else -> Resolution(quantity, unitPrice, paid, if (unitPrice != null) Source.ENTERED else Source.MISSING,
                if (paid != null) Source.ENTERED else Source.MISSING, false)
        }
    }

    /** Net effective unit price = paid / quantity, null when unavailable. */
    fun effectiveUnitPrice(paid: BigDecimal?, quantity: BigDecimal?): BigDecimal? =
        if (paid == null || quantity == null || quantity.signum() == 0) null else paid.divide(quantity, MC)

    fun percentDiscount(gross: BigDecimal, percent: BigDecimal, currency: String): BigDecimal =
        gross.multiply(percent, MC).divide(BigDecimal(100), MC).setScale(fractionDigits(currency), RoundingMode.HALF_EVEN)
}
