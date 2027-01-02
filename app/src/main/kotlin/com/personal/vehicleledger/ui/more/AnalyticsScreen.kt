package com.personal.vehicleledger.ui.more

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.TopBarVehicleSwitcher
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatDay
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.components.formatMonth
import com.personal.vehicleledger.ui.components.humanizeFuel
import com.personal.vehicleledger.ui.home.EfficiencyDropCard
import com.personal.vehicleledger.ui.home.economyChartPoints
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.*
import com.pvl.domain.report.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

private enum class AnalyticsRange(val label: String) {
    D30("30D"),
    D90("90D"),
    YTD("YTD"),
    Y1("1Y"),
    ALL("All"),
}

@Composable
fun AnalyticsScreen(state: MainUiState, onSelectVehicle: (String) -> Unit = {}, onAddVehicle: () -> Unit = {}, onBack: () -> Unit) {
    val active = state.activeVehicle
    Scaffold(
        topBar = {
            LedgerTopBar(
                title = "Analytics",
                onBack = onBack,
                actions = {
                    TopBarVehicleSwitcher(state.vehicles, active, onSelectVehicle)
                },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { NoVehicleState(onAddVehicle) }
            return@Scaffold
        }
        var selectedRange by remember { mutableStateOf(AnalyticsRange.ALL) }
        var selectedTankId by remember(active.id, state.tanks) { mutableStateOf(state.tanks.firstOrNull()?.id) }
        val tank = state.tanks.firstOrNull { it.id == selectedTankId } ?: state.tanks.firstOrNull()
        val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
        val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)

        val today = LocalDate.now()
        val cutoffDate: LocalDate? = remember(selectedRange, today) {
            when (selectedRange) {
                AnalyticsRange.D30 -> today.minusDays(30)
                AnalyticsRange.D90 -> today.minusDays(90)
                AnalyticsRange.YTD -> LocalDate.of(today.year, 1, 1)
                AnalyticsRange.Y1 -> today.minusYears(1)
                AnalyticsRange.ALL -> null
            }
        }
        val filteredFuels = remember(state.fuels, cutoffDate) {
            if (cutoffDate == null) state.fuels
            else state.fuels.filter { f ->
                runCatching { LocalDate.parse(f.localDatetime.take(10)) >= cutoffDate }.getOrDefault(false)
            }
        }
        val filteredFuelIds = remember(filteredFuels) { filteredFuels.map { it.id }.toSet() }
        val filteredCosts = remember(state.costs, cutoffDate) {
            val actual = state.costs.filter { it.status == "ACTUAL" }
            if (cutoffDate == null) actual
            else actual.filter { c ->
                runCatching { LocalDate.parse(c.localDatetime.take(10)) >= cutoffDate }.getOrDefault(false)
            }
        }
        val filteredTrips = remember(state.trips, cutoffDate) {
            if (cutoffDate == null) state.trips
            else state.trips.filter { t ->
                runCatching { LocalDate.parse(t.startLocal.take(10)) >= cutoffDate }.getOrDefault(false)
            }
        }

        val catNameById = remember(state.costCategories) { state.costCategories.associate { it.id to it.name } }
        val tripCatNameById = remember(state.tripCategories) { state.tripCategories.associate { it.id to it.name } }
        val stationByFuelId = remember(state.fuels) { state.fuels.associate { it.id to it.stationLabel } }

        val fuelRecs = remember(filteredFuels) {
            filteredFuels.mapNotNull { f ->
                val ym = runCatching { YearMonth.parse(f.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
                FuelRecord(ym, f.currency, f.paidDecimal?.toDecimalOrNull(), f.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO, QuantityUnit.L, f.unitPriceDecimal?.toDecimalOrNull())
            }
        }
        val costRecs = remember(filteredCosts, catNameById) {
            filteredCosts.mapNotNull { c ->
                val ym = runCatching { YearMonth.parse(c.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
                val catLabel = catNameById[c.categoryId] ?: c.categoryId
                CostRecord(ym, c.currency, c.amountDecimal?.toDecimalOrNull(), Direction.valueOf(c.direction), catLabel)
            }
        }
        val byMonth = remember(fuelRecs, costRecs, active.currency) { Analytics.byCurrencyMonth(fuelRecs, costRecs)[active.currency].orEmpty() }
        val totals = remember(byMonth) { Analytics.totals(byMonth) }
        val measuredSegs = remember(state.segments, tank?.id, cutoffDate, filteredFuelIds) {
            state.segments.filter {
                (tank == null || it.tankId == tank.id) &&
                    (cutoffDate == null || it.endFuelId in filteredFuelIds)
            }.filter { it.quality == SegmentQuality.MEASURED.name && it.consumedDecimal != null }.map { s ->
                ConsumptionSegment(s.startFuelId, s.endFuelId, 0L, 0L, s.distanceM, s.consumedDecimal?.toDecimalOrNull(), SegmentQuality.MEASURED, s.reason, s.costEstimateDecimal?.toDecimalOrNull(), s.currency, s.priceModel)
            }
        }
        val totalSpanM = measuredSegs.sumOf { it.distanceM }
        val runningCostPerKm = if (totalSpanM > 0 && totals.net.signum() > 0) Analytics.perKm(totals.net, totalSpanM) else null
        val leaderboard = remember(measuredSegs, stationByFuelId, econUnit) { Analytics.stationLeaderboard(measuredSegs, stationByFuelId, econUnit) }
        val categorySpend = remember(costRecs, active.currency) { Analytics.byCategory(costRecs, active.currency) }
        val tripTaxSummary = remember(filteredTrips, tripCatNameById, active.currency) {
            Analytics.summarizeTripsByClass(
                filteredTrips.map { t ->
                    TripAnalyticsItem(t.categoryId?.let { tripCatNameById[it] }, t.distanceM, t.estimateDecimal?.toDecimalOrNull(), t.currency)
                },
                active.currency,
            )
        }
        val odoPts = remember(state.odoObservations) { datedOdometer(state.odoObservations) }
        val nextPredictedService = remember(state.reminders, odoPts, today) {
            state.reminders.filter { (it.status == "ACTIVE" || it.status == "UNRESOLVED") && it.dueOdoM != null }
                .mapNotNull { r -> Analytics.predictServiceEta(odoPts, r.dueOdoM!!, today)?.let { r to it } }
                .minByOrNull { it.second.daysRemaining }
        }

        val locale = currentLocale()
        val econPts = remember(measuredSegs, state.fuels, econUnit, locale) { economyChartPoints(measuredSegs, state.fuels, econUnit, locale) }
        val spendPts = remember(byMonth, locale) { byMonth.entries.map { (m, b) -> ChartPoint(formatMonth(m, locale), b.gross.toDouble()) } }
        val pricePts = remember(filteredFuels, tank?.id, locale) {
            filteredFuels.filter { tank == null || it.tankId == tank.id }.reversed().mapNotNull { f ->
                f.unitPriceDecimal?.toDecimalOrNull()?.let { ChartPoint(formatDay(f.localDatetime, locale), it.toDouble()) }
            }
        }

        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AnalyticsRange.entries.forEach { range ->
                    FilterChip(
                        selected = selectedRange == range,
                        onClick = { selectedRange = range },
                        label = { Text(range.label) },
                    )
                }
            }
            if (state.tanks.size > 1) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.tanks.forEach { t ->
                        FilterChip(
                            selected = t.id == tank?.id,
                            onClick = { selectedTankId = t.id },
                            label = { Text("${t.name} (${humanizeFuel(t.fuelFamily)})") },
                        )
                    }
                }
            }
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconSquircle(Icons.Default.Analytics, LedgerTheme.colors.economy.container, LedgerTheme.colors.economy.content)
                        Column {
                            Text(if (selectedRange == AnalyticsRange.ALL) "All-time totals" else "${selectedRange.label} totals", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Fuel fills: ${filteredFuels.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Text("Fuel spend: ${formatMoney(totals.fuel, active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Other expenses: ${formatMoney(totals.expense, active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Income: ${formatMoney(totals.income, active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Net spend: ${formatMoney(totals.net, active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (runningCostPerKm != null && !state.prefs.privacyMode) {
                        val perUnit = if (distUnit == DistanceUnit.MI) {
                            totals.net.divide(distUnit.fromMetres(totalSpanM), MC)
                        } else runningCostPerKm
                        Text(
                            "Running cost (measured intervals): ${perUnit.setScale(2, RoundingMode.HALF_EVEN).plain()} ${active.currency}/${distUnit.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LedgerTheme.colors.economy.content,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (totals.unknownCount > 0) Text("Entries without an amount: ${totals.unknownCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            EfficiencyDropCard(measuredSegs, econUnit)

            nextPredictedService?.let { (rem, pred) ->
                PremiumCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Next services", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        val daily = formatDistance(pred.avgDailyMetres.toLong(), distUnit)
                        Text("${rem.title}: around ${formatDay(pred.estimatedDate.toString(), locale)}, at your usual $daily a day", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (categorySpend.isNotEmpty()) {
                val totalCat = categorySpend.values.fold(BigDecimal.ZERO, BigDecimal::add).coerceAtLeast(BigDecimal.ONE)
                PremiumCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Expense Breakdown by Category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        categorySpend.entries.forEach { (cat, amt) ->
                            val frac = amt.divide(totalCat, MC).toFloat().coerceIn(0f, 1f)
                            val pct = (frac * 100f).roundToInt()
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(cat, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text("${formatMoney(amt, active.currency, state.prefs.privacyMode)} ($pct%)", style = MaterialTheme.typography.bodySmall)
                                }
                                LinearProgressIndicator(
                                    progress = { frac },
                                    color = MaterialTheme.colorScheme.secondary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainer,
                                    drawStopIndicator = {},
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                )
                            }
                        }
                    }
                }
            }

            if (filteredTrips.isNotEmpty()) {
                PremiumCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Work and private distance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Work/Business: ${tripTaxSummary.workCount} trips • ${formatDistance(tripTaxSummary.workDistanceM, distUnit)}" +
                                if (!state.prefs.privacyMode && tripTaxSummary.workEstimate.signum() > 0) " • Est. ${formatMoney(tripTaxSummary.workEstimate, active.currency)}" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Private/Other: ${tripTaxSummary.privateCount} trips • ${formatDistance(tripTaxSummary.privateDistanceM, distUnit)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (tripTaxSummary.unratedWorkCount > 0) {
                            Text("${tripTaxSummary.unratedWorkCount} work trip(s) have no reimbursement rate set.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (leaderboard.isNotEmpty()) {
                PremiumCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Fuel economy by station", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        leaderboard.take(8).forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${idx + 1}. ${row.stationName}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text("${row.segmentCount} fills • ${formatDistance(row.totalDistanceM, distUnit)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    "${row.weightedEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()} ${econUnit.label}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = LedgerTheme.colors.economy.content,
                                )
                            }
                        }
                    }
                }
            }

            ChartWithTableToggle("Fuel Economy History", econUnit.label, econPts)
            ChartWithTableToggle("Monthly Gross Spending", active.currency, spendPts, isBar = true)
            ChartWithTableToggle("Fuel Unit Price Trend", "${active.currency}/${tank?.canonicalUnit ?: "unit"}", pricePts)
        }
    }
}
