package com.personal.vehicleledger.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.VehicleSwitcherBar
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.pvl.domain.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun HomeScreen(
    state: MainUiState,
    onSelectVehicle: (String) -> Unit,
    onAddFuel: () -> Unit,
    onAddCost: () -> Unit,
    onOpenTrips: () -> Unit,
    onOpenGarage: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenImport: () -> Unit,
) {
    val active = state.activeVehicle
    val curMonth = YearMonth.now()
    val prevMonth = curMonth.minusMonths(1)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item {
            VehicleSwitcherBar(
                vehicles = state.vehicles,
                activeVehicle = active,
                onSelectVehicle = onSelectVehicle,
            )
        }

        if (state.activeSession != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenTrips() },
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.GpsFixed, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Trip session: ${state.activeSession.status}", fontWeight = FontWeight.SemiBold)
                            Text("Tap to manage or recover active GPS trip", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        if (active == null) {
            item {
                EmptyStateCard(
                    title = "Welcome to Personal Vehicle Ledger",
                    message = "Offline-first fuel, cost, maintenance, and trip tracking. Add a vehicle or import your Fuelio backup to begin.",
                    actionLabel = "Add First Vehicle",
                    onAction = onOpenGarage,
                )
            }
            item {
                OutlinedButton(onClick = onOpenImport, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Import Fuelio Backup / CSV")
                }
            }
            return@LazyColumn
        }

        // Quick Actions
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddFuel, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.LocalGasStation, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("+ Fuel")
                }
                FilledTonalButton(onClick = onAddCost, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Receipt, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("+ Cost")
                }
                OutlinedButton(onClick = onOpenTrips, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Route, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Trip")
                }
            }
        }

        // Economy Card
        item {
            val tank = state.tanks.firstOrNull()
            val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
            val validSegs = state.segments.filter { it.quality == SegmentQuality.MEASURED.name }
            val domainSegs = validSegs.map {
                ConsumptionSegment(it.startFuelId, it.endFuelId, 0, it.distanceM, it.distanceM, it.consumedDecimal?.toDecimalOrNull(), SegmentQuality.MEASURED)
            }
            val latestEcon = domainSegs.lastOrNull()?.economy(econUnit)
            val prevEcon = if (domainSegs.size >= 2) domainSegs[domainSegs.size - 2].economy(econUnit) else null
            val weightedEcon = ConsumptionEngine.weightedEconomy(domainSegs, econUnit, includeEstimated = false)
            val improved = if (latestEcon != null && prevEcon != null) Economy.improved(prevEcon, latestEcon, econUnit) else null
            val lastFuel = state.fuels.firstOrNull()

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Fuel Economy (${econUnit.label})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (improved != null) {
                            Icon(
                                if (improved) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                                contentDescription = if (improved) "Improved" else "Worsened",
                                tint = if (improved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Latest", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (state.prefs.privacyMode) "•••" else latestEcon?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: "Unavailable",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Weighted Average", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (state.prefs.privacyMode) "•••" else weightedEcon?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: "Unavailable",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    val lastOdo = state.latestOdoM?.let { formatDistance(it, DistanceUnit.valueOf(active.distanceUnit)) } ?: "Unknown"
                    Text(
                        "Latest odometer: $lastOdo • Last fill: ${lastFuel?.localDatetime?.take(10) ?: "None"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Monthly Spending Comparison
        item {
            val fuelRecs = state.fuels.mapNotNull { f ->
                val ym = runCatching { YearMonth.parse(f.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
                val q = f.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO
                FuelRecord(ym, f.currency, f.paidDecimal?.toDecimalOrNull(), q, QuantityUnit.L, f.unitPriceDecimal?.toDecimalOrNull())
            }
            val costRecs = state.costs.filter { it.status == "ACTUAL" }.mapNotNull { c ->
                val ym = runCatching { YearMonth.parse(c.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
                CostRecord(ym, c.currency, c.amountDecimal?.toDecimalOrNull(), Direction.valueOf(c.direction), c.categoryId)
            }
            val byMonth = Analytics.byCurrencyMonth(fuelRecs, costRecs)[active.currency].orEmpty()
            val curB = byMonth[curMonth] ?: MoneyBucket.ZERO
            val prevB = byMonth[prevMonth] ?: MoneyBucket.ZERO

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Spending (${active.currency})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("This Month ($curMonth)", style = MaterialTheme.typography.labelSmall)
                            Text("Fuel: ${formatMoney(curB.fuel.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                            Text("Other: ${formatMoney(curB.expense.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                            Text("Income: ${formatMoney(curB.income.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                            Text("Net: ${formatMoney(curB.net.plain(), active.currency, state.prefs.privacyMode)}", fontWeight = FontWeight.SemiBold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Previous ($prevMonth)", style = MaterialTheme.typography.labelSmall)
                            Text("Fuel: ${formatMoney(prevB.fuel.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                            Text("Other: ${formatMoney(prevB.expense.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                            Text("Net: ${formatMoney(prevB.net.plain(), active.currency, state.prefs.privacyMode)}", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Reminders Summary
        item {
            val today = LocalDate.now()
            val dueCount = state.reminders.filter { it.status == "ACTIVE" }.count { r ->
                val spec = ReminderSpec(r.dueDate?.let(LocalDate::parse), r.dueOdoM, r.warningDays, r.warningDistanceM, r.anchorDate?.let(LocalDate::parse), r.anchorOdoM, r.repeatMonths, r.repeatDistanceM)
                val sev = Reminders.evaluate(spec, today, state.latestOdoM).severity
                sev == ReminderSeverity.DUE || sev == ReminderSeverity.URGENT
            }
            OutlinedCard(modifier = Modifier.fillMaxWidth().clickable { onOpenReminders() }) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = if (dueCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (dueCount > 0) "$dueCount due or urgent reminder(s)" else "All reminders up to date (${state.reminders.size} total)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        // Local station summary
        item {
            val priced = state.stationPrices.filter { it.currency == active.currency }
            val cheapest = priced.minByOrNull { it.priceDecimal.toDecimalOrNull() ?: BigDecimal("9999999") }
            val stationName = cheapest?.let { p -> state.stations.firstOrNull { it.id == p.stationId }?.name }
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Local Stations & Prices", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (cheapest != null && stationName != null) {
                        Text("Cheapest saved: $stationName • ${cheapest.priceDecimal} ${cheapest.currency}/${cheapest.unit}", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Live regional prices unavailable (not configured). Save local stations in Explore.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Recent Activity
        item {
            Text("Recent Activity", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        val recentFuel = state.fuels.take(3).map { "Fuel • ${it.localDatetime.take(10)} • ${it.originalQuantity} ${it.originalUnit}" to formatMoney(it.paidDecimal, it.currency, state.prefs.privacyMode) }
        val recentCost = state.costs.take(3).map { "${it.title} • ${it.localDatetime.take(10)}" to formatMoney(it.amountDecimal, it.currency, state.prefs.privacyMode) }
        val combined = recentFuel + recentCost
        if (combined.isEmpty()) {
            item { Text("No entries yet. Use + Fuel or + Cost above.", style = MaterialTheme.typography.bodySmall) }
        } else {
            items(combined) { (label, amt) ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Text(amt, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                }
                HorizontalDivider()
            }
        }
    }
}
