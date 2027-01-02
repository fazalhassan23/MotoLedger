package com.personal.vehicleledger.ui.more

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.formatDistancePlain
import com.pvl.domain.*
import com.pvl.domain.report.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.WeekFields
import java.util.Locale

internal enum class ReportRangePreset(val label: String) {
    LAST_30D("30D"),
    LAST_90D("90D"),
    YTD("YTD"),
    LAST_1Y("1Y"),
    ALL("All"),
}

internal fun buildReportDataset(
    state: MainUiState,
    active: VehicleEntity,
    selectedRange: ReportRangePreset,
    today: LocalDate = LocalDate.now(),
): ReportDataset {
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val econUnit = state.tanks.firstOrNull()?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
    val odoById = state.odoObservations.associateBy { it.id }
    val catById = state.costCategories.associateBy { it.id }
    val tripCatById = state.tripCategories.associateBy { it.id }
    val wf = WeekFields.of(Locale.getDefault())

    val rangeStart: LocalDate? = when (selectedRange) {
        ReportRangePreset.LAST_30D -> today.minusDays(29)
        ReportRangePreset.LAST_90D -> today.minusDays(89)
        ReportRangePreset.YTD -> LocalDate.of(today.year, 1, 1)
        ReportRangePreset.LAST_1Y -> today.minusYears(1).plusDays(1)
        ReportRangePreset.ALL -> null
    }
    val rangeLabel = when (selectedRange) {
        ReportRangePreset.ALL -> "All Recorded History"
        else -> "${selectedRange.label} ($rangeStart to $today)"
    }

    fun inRange(isoDatePrefix: String): Boolean {
        val start = rangeStart ?: return true
        val d = runCatching { LocalDate.parse(isoDatePrefix.take(10)) }.getOrNull() ?: return false
        return d in start..today
    }
    val filteredFuels = state.fuels.filter { inRange(it.localDatetime) }
    val fuelIds = filteredFuels.map { it.id }.toSet()
    val filteredSegments = if (rangeStart == null) state.segments else state.segments.filter {
        it.startFuelId in fuelIds && it.endFuelId in fuelIds
    }
    val filteredActualCosts = state.costs.filter { it.status == "ACTUAL" && inRange(it.localDatetime) }
    val filteredTrips = state.trips.filter { inRange(it.startLocal) }
    val filteredOdos = state.odoObservations.filter { it.valid == 1 && inRange(it.localDatetime) }.map { it.logicalM }
    val odoSpanM = if (filteredOdos.size >= 2) (filteredOdos.max() - filteredOdos.min()).takeIf { it > 0L } else null

    return ReportDataset(
        vehicleName = active.name,
        makeModelYear = listOfNotNull(active.make, active.model, active.modelYear?.toString()).joinToString(" ").ifEmpty { null },
        vin = active.vin,
        plate = active.plate,
        insuranceRef = active.insuranceRef,
        currency = active.currency,
        distanceUnit = distUnit,
        economyUnit = econUnit,
        dateRangeLabel = rangeLabel,
        generatedOn = today,
        fuels = filteredFuels.map { f ->
            ReportFuelItem(
                date = f.localDatetime.take(10),
                odoDisplay = odoById[f.odoId]?.let { formatDistancePlain(it.logicalM, distUnit) } ?: "-",
                quantity = f.originalQuantity.toDecimalOrNull() ?: BigDecimal.ZERO,
                unit = runCatching { QuantityUnit.valueOf(f.originalUnit) }.getOrDefault(QuantityUnit.L),
                paid = f.paidDecimal?.toDecimalOrNull(),
                currency = f.currency,
                fillKind = f.fillKind,
                station = f.stationLabel,
                notes = f.notes,
            )
        },
        segments = filteredSegments.map { s ->
            ConsumptionSegment(s.startFuelId, s.endFuelId, 0, s.distanceM, s.distanceM, s.consumedDecimal?.toDecimalOrNull(), SegmentQuality.valueOf(s.quality), s.reason, s.costEstimateDecimal?.toDecimalOrNull(), s.currency, s.priceModel)
        },
        costs = filteredActualCosts.map { c ->
            ReportCostItem(
                date = c.localDatetime.take(10),
                title = c.title,
                category = catById[c.categoryId]?.name ?: "Other",
                amount = c.amountDecimal?.toDecimalOrNull(),
                currency = c.currency,
                direction = Direction.valueOf(c.direction),
                odoDisplay = c.odoId?.let { odoById[it] }?.let { formatDistancePlain(it.logicalM, distUnit) },
                notes = c.notes,
            )
        },
        trips = filteredTrips.map { t ->
            val d = runCatching { LocalDate.parse(t.startLocal.take(10)) }.getOrNull()
            val wk = d?.let { "${it.get(wf.weekBasedYear())}-W${"%02d".format(it.get(wf.weekOfWeekBasedYear()))}" } ?: "Unknown"
            ReportTripItem(
                date = t.startLocal.take(10),
                weekKey = wk,
                category = t.categoryId?.let { tripCatById[it]?.name } ?: "Unclassified",
                distanceM = t.distanceM,
                activeDurationMs = t.activeDurationMs,
                startLabel = t.startLabel,
                endLabel = t.endLabel,
                estimateAmount = t.estimateDecimal?.toDecimalOrNull(),
                currency = t.currency,
                notes = t.notes,
            )
        },
        fuelRecordsForAnalytics = filteredFuels.mapNotNull { f ->
            val ym = runCatching { YearMonth.parse(f.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            val qUnit = runCatching { QuantityUnit.valueOf(f.quantityUnit) }.getOrDefault(QuantityUnit.L)
            FuelRecord(ym, f.currency, f.paidDecimal?.toDecimalOrNull(), f.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO, qUnit, f.unitPriceDecimal?.toDecimalOrNull())
        },
        costRecordsForAnalytics = filteredActualCosts.mapNotNull { c ->
            val ym = runCatching { YearMonth.parse(c.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            CostRecord(ym, c.currency, c.amountDecimal?.toDecimalOrNull(), Direction.valueOf(c.direction), catById[c.categoryId]?.name ?: "Other")
        },
        totalDistanceM = odoSpanM,
        periodStart = rangeStart,
        periodEnd = today,
        capital = TcoCapitalProfile(
            purchasePrice = active.purchasePriceDecimal?.toDecimalOrNull(),
            purchaseDate = active.purchaseDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            currentResaleValue = active.resaleValueDecimal?.toDecimalOrNull(),
        ),
        tankSegments = state.tanks.map { t ->
            val tEcon = runCatching { EconomyUnit.valueOf(t.economyUnit) }.getOrDefault(EconomyUnit.KM_PER_L)
            val tSegs = filteredSegments.filter { it.tankId == t.id }.map { s ->
                ConsumptionSegment(s.startFuelId, s.endFuelId, 0, s.distanceM, s.distanceM, s.consumedDecimal?.toDecimalOrNull(), SegmentQuality.valueOf(s.quality), s.reason, s.costEstimateDecimal?.toDecimalOrNull(), s.currency, s.priceModel)
            }
            ReportTankEfficiency(
                tankName = t.name,
                fuelFamily = t.fuelFamily,
                economyUnit = tEcon,
                canonicalUnit = t.canonicalUnit,
                segments = tSegs,
            )
        },
        fuelDatesById = state.fuels.associate { it.id to it.localDatetime.take(10) },
    )
}
