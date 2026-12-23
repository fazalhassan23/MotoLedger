package com.personal.vehicleledger.ui.home

import com.personal.vehicleledger.data.db.ConsumptionSegmentEntity
import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.pvl.domain.*
import java.math.BigDecimal
import java.time.YearMonth

/** Fuel economy of one tank, or of every tank when none is selected. */
internal data class EconomySummary(
    val segments: List<ConsumptionSegment>,
    val latest: BigDecimal?,
    val weighted: BigDecimal?,
    /** Null until there are two measured intervals to compare. */
    val improved: Boolean?,
)

internal fun economySummary(segments: List<ConsumptionSegmentEntity>, tankId: String?, unit: EconomyUnit): EconomySummary {
    val measured = segments
        .filter { (tankId == null || it.tankId == tankId) && it.quality == SegmentQuality.MEASURED.name }
        .map {
            ConsumptionSegment(it.startFuelId, it.endFuelId, 0, it.distanceM, it.distanceM, it.consumedDecimal?.toDecimalOrNull(), SegmentQuality.MEASURED)
        }
    val latest = measured.lastOrNull()?.economy(unit)
    val previous = if (measured.size >= 2) measured[measured.size - 2].economy(unit) else null
    return EconomySummary(
        segments = measured,
        latest = latest,
        weighted = ConsumptionEngine.weightedEconomy(measured, unit, includeEstimated = false),
        improved = if (latest != null && previous != null) Economy.improved(previous, latest, unit) else null,
    )
}

/** Spending in one month. Records of other months and currencies are skipped before their amounts are read. */
internal fun monthSpending(
    fuels: List<FuelEntryEntity>,
    costs: List<CostEntryEntity>,
    currency: String,
    month: YearMonth,
): MoneyBucket {
    val prefix = month.toString()
    val fuelRecords = fuels.filter { it.currency == currency && it.localDatetime.startsWith(prefix) }.map {
        FuelRecord(month, currency, it.paidDecimal?.toDecimalOrNull(), it.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO, QuantityUnit.L, it.unitPriceDecimal?.toDecimalOrNull())
    }
    val costRecords = costs.filter { it.status == "ACTUAL" && it.currency == currency && it.localDatetime.startsWith(prefix) }.map {
        CostRecord(month, currency, it.amountDecimal?.toDecimalOrNull(), Direction.valueOf(it.direction), it.categoryId)
    }
    return Analytics.byCurrencyMonth(fuelRecords, costRecords)[currency]?.get(month) ?: MoneyBucket.ZERO
}
