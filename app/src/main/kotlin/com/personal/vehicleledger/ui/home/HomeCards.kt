package com.personal.vehicleledger.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.BackupReminder
import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.data.db.ReminderEntity
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.*
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.personal.vehicleledger.ui.theme.LedgerTone
import com.pvl.domain.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale

private const val MAX_RECENT_ENTRIES = 5
private const val MAX_CHART_POINTS = 12

/** A fuel or cost record reduced to what the "Recent entries" list shows. */
internal data class RecentEntry(
    val id: String,
    val isFuel: Boolean,
    val title: String,
    val localDatetime: String,
    val amount: String?,
    val currency: String,
    val isIncome: Boolean,
)

/** The newest entries across fuel and costs together, newest first. */
internal fun recentEntries(
    fuels: List<FuelEntryEntity>,
    costs: List<CostEntryEntity>,
    limit: Int = MAX_RECENT_ENTRIES,
): List<RecentEntry> {
    // Only the newest few of each can make the list, so the rest are never formatted.
    val fuelEntries = fuels.sortedByDescending { it.localDatetime }.take(limit).map {
        RecentEntry(it.id, true, "${formatQuantity(it.originalQuantity, it.originalUnit)} ${humanizeFuel(it.fuelType)}", it.localDatetime, it.paidDecimal, it.currency, false)
    }
    val costEntries = costs.sortedByDescending { it.localDatetime }.take(limit).map {
        RecentEntry(it.id, false, it.title, it.localDatetime, it.amountDecimal, it.currency, it.direction == Direction.INCOME.name)
    }
    return (fuelEntries + costEntries).sortedByDescending { it.localDatetime }.take(limit)
}

/** Open reminders with their current state, most pressing first. */
internal fun openReminders(
    reminders: List<ReminderEntity>,
    today: LocalDate,
    latestOdoM: Long?,
): List<Pair<ReminderEntity, ReminderState>> = reminders
    .filter { it.status == "ACTIVE" || it.status == "UNRESOLVED" }
    .map { r ->
        val spec = ReminderSpec(
            r.dueDate?.let(LocalDate::parse), r.dueOdoM, r.warningDays, r.warningDistanceM,
            r.anchorDate?.let(LocalDate::parse), r.anchorOdoM, r.repeatMonths, r.repeatDistanceM,
        )
        r to Reminders.evaluate(spec, today, latestOdoM)
    }
    .sortedByDescending { (_, status) -> status.severity }

/** Economy per measured interval, labelled with the date of the fill that closed it. */
internal fun economyChartPoints(
    segments: List<ConsumptionSegment>,
    fuels: List<FuelEntryEntity>,
    unit: EconomyUnit,
    locale: Locale,
): List<ChartPoint> {
    val closingIds = segments.mapTo(HashSet()) { it.endId }
    val dateById = fuels.filter { it.id in closingIds }.associate { it.id to it.localDatetime }
    return segments.mapNotNull { segment ->
        val economy = segment.economy(unit) ?: return@mapNotNull null
        ChartPoint(dateById[segment.endId]?.let { formatDay(it, locale) }.orEmpty(), economy.toDouble())
    }
}

@Composable
internal fun EconomyTrendCard(segments: List<ConsumptionSegment>, fuels: List<FuelEntryEntity>, unit: EconomyUnit) {
    val locale = currentLocale()
    val points = remember(segments, fuels, unit, locale) {
        economyChartPoints(segments.takeLast(MAX_CHART_POINTS), fuels, unit, locale)
    }
    if (points.size >= 2) ChartWithTableToggle(stringResource(R.string.home_fuel_economy), unit.label, points)
}

/** Suggests a backup when [BackupReminder] says the records are at risk; otherwise adds nothing. */
internal fun LazyListScope.backupReminderItem(state: MainUiState, onBackUp: () -> Unit, onNotNow: () -> Unit) {
    val status = BackupReminder.evaluate(state.prefs, entryCount = state.fuels.size + state.costs.size + state.trips.size)
    if (status == BackupReminder.Status.NotNeeded) return
    item { BackupReminderCard(status, onBackUp, onNotNow) }
}

@Composable
private fun BackupReminderCard(status: BackupReminder.Status, onBackUp: () -> Unit, onNotNow: () -> Unit) {
    val tone = LedgerTheme.colors.fuel
    PremiumCard(containerColor = tone.container) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (status is BackupReminder.Status.Outdated) "Last backup was ${status.days} days ago" else "Your records aren't backed up",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "They are kept only on this phone. Save a copy somewhere else in case it is lost or broken.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(onClick = onBackUp) { Text("Back up") }
                TextButton(onClick = onNotNow, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Not now") }
            }
        }
    }
}

@Composable
internal fun ActiveTripCard(session: TrackingSessionEntity, onOpen: () -> Unit) {
    val isRecoverable = session.status == "RECOVERABLE"
    PremiumCard(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f),
        onClick = onOpen,
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconSquircle(Icons.Default.GpsFixed, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (isRecoverable) "Interrupted GPS trip detected" else "Trip session: ${humanizeStatus(session.status)}",
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (isRecoverable) "Tap to resume or save your recorded route" else "Tap to manage or finish active GPS recording",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
internal fun EfficiencyDropCard(segments: List<ConsumptionSegment>, unit: EconomyUnit) {
    val anomaly = remember(segments, unit) { Analytics.detectConsumptionAnomaly(segments, unit) } ?: return
    val danger = LedgerTheme.colors.danger
    val dropPct = formatNumber(anomaly.dropFraction.multiply(BigDecimal(100), MC), maxDecimals = 1)
    PremiumCard(containerColor = danger.container, borderColor = danger.content.copy(alpha = 0.5f)) {
        Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = danger.content)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Efficiency Drop Detected (-$dropPct%)", style = MaterialTheme.typography.titleSmall, color = danger.content)
                Text(
                    "Latest ${formatNumber(anomaly.latestEconomy)} vs baseline ${formatNumber(anomaly.baselineEconomy)} ${unit.label}. Check tyre pressure, air filter, or fuel station.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun BiFuelCostCard(state: MainUiState, currency: String, distanceUnit: DistanceUnit) {
    PremiumCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bi-Fuel Running Cost Comparison", style = MaterialTheme.typography.titleMedium)
            state.tanks.forEachIndexed { index, tank ->
                if (index > 0) CardDivider()
                val segments = state.segments.filter { it.tankId == tank.id && it.quality == SegmentQuality.MEASURED.name && it.distanceM > 0 }
                val distanceM = segments.sumOf { it.distanceM }
                val cost = segments.mapNotNull { it.costEstimateDecimal?.toDecimalOrNull() }.fold(BigDecimal.ZERO, BigDecimal::add)
                val costPerKm = if (distanceM > 0 && cost.signum() > 0) Analytics.perKm(cost, distanceM) else null
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${tank.name} (${humanizeFuel(tank.fuelFamily)})", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${segments.size} measured fills • ${formatDistance(distanceM, distanceUnit)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        when {
                            state.prefs.privacyMode -> "•••"
                            costPerKm != null -> "${costPerKm.setScale(2, RoundingMode.HALF_EVEN).plain()} $currency/${distanceUnit.label}"
                            else -> stringResource(R.string.status_unavailable)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = LedgerTheme.colors.economy.content,
                    )
                }
            }
        }
    }
}

@Composable
internal fun StationSummaryCard(state: MainUiState, currency: String, onOpenExplore: () -> Unit) {
    val cheapest = remember(state.stationPrices, currency) {
        state.stationPrices.filter { it.currency == currency && it.priceDecimal.toDecimalOrNull() != null }
            .minByOrNull { it.priceDecimal.toDecimalOrNull()!! }
    }
    val stationName = cheapest?.let { price -> state.stations.firstOrNull { it.id == price.stationId }?.name }
    PremiumCard(onClick = onOpenExplore) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconSquircle(Icons.Default.LocalGasStation, LedgerTheme.colors.economy.container, LedgerTheme.colors.economy.content)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.home_stations), style = MaterialTheme.typography.titleSmall)
                Text(
                    if (cheapest != null && stationName != null) {
                        "Best saved: $stationName • ${cheapest.priceDecimal} ${cheapest.currency}/${cheapest.unit}"
                    } else {
                        stringResource(R.string.home_stations_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun RecentEntriesCard(state: MainUiState, onEditFuel: (String) -> Unit, onEditCost: (String) -> Unit) {
    val entries = remember(state.fuels, state.costs) { recentEntries(state.fuels, state.costs) }
    PremiumCard {
        Text(
            stringResource(R.string.home_recent_entries),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
        )
        if (entries.isEmpty()) {
            Text(
                stringResource(R.string.home_recent_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
        }
        entries.forEachIndexed { index, entry ->
            if (index > 0) CardDivider(Modifier.padding(horizontal = 16.dp))
            RecentEntryRow(entry, state.prefs.privacyMode) { if (entry.isFuel) onEditFuel(entry.id) else onEditCost(entry.id) }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun RecentEntryRow(entry: RecentEntry, privacyMode: Boolean, onClick: () -> Unit) {
    val tone: LedgerTone = when {
        entry.isFuel -> LedgerTheme.colors.fuel
        entry.isIncome -> LedgerTheme.colors.economy
        else -> LedgerTheme.colors.odometer
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconSquircle(
            icon = when {
                entry.isFuel -> Icons.Default.LocalGasStation
                entry.isIncome -> Icons.Default.Savings
                else -> Icons.Default.Receipt
            },
            backgroundColor = tone.container,
            iconTint = tone.content,
            size = 34.dp,
            iconSize = 17.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                formatDay(entry.localDatetime, currentLocale()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            (if (entry.isIncome) "+" else "") + formatMoney(entry.amount, entry.currency, privacyMode),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (entry.isIncome) LedgerTheme.colors.economy.content else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** "Everything is up to date", or how many reminders need attention. */
@Composable
internal fun reminderSummary(openCount: Int, dueCount: Int): String = when {
    dueCount > 0 -> pluralStringResource(R.plurals.home_reminders_due, dueCount, dueCount)
    openCount > 0 -> stringResource(R.string.home_reminders_ok)
    else -> stringResource(R.string.home_reminders_none)
}

@Composable
internal fun reminderTone(severity: ReminderSeverity): LedgerTone = when (severity) {
    ReminderSeverity.DUE -> LedgerTheme.colors.danger
    ReminderSeverity.URGENT, ReminderSeverity.UPCOMING -> LedgerTheme.colors.fuel
    ReminderSeverity.NONE -> LedgerTheme.colors.neutral
}

@Composable
internal fun reminderDueText(reminder: ReminderEntity, unit: DistanceUnit): String =
    listOfNotNull(
        reminder.dueOdoM?.let { formatDistance(it, unit) },
        reminder.dueDate?.let { formatDay(it, currentLocale()) },
    ).joinToString(" • ").ifEmpty { "Scheduled" }

@Composable
internal fun CardDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier = modifier, color = MaterialTheme.colorScheme.outlineVariant)
}
