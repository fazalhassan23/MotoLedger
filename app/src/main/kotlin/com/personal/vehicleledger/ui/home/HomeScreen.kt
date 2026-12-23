package com.personal.vehicleledger.ui.home

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.HomeLayout
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.*
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.personal.vehicleledger.ui.theme.LedgerTone
import com.pvl.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun HomeScreen(
    state: MainUiState,
    onSelectVehicle: (String) -> Unit,
    onAddFuel: () -> Unit,
    onAddCost: () -> Unit,
    onOpenTrips: () -> Unit,
    onOpenLiveTrip: () -> Unit = onOpenTrips,
    onOpenGarage: () -> Unit,
    onAddVehicle: () -> Unit = onOpenGarage,
    onOpenReminders: () -> Unit,
    onOpenBackup: () -> Unit = {},
    onSnoozeBackupReminder: () -> Unit = {},
    onOpenImport: () -> Unit,
    onSetVehicleHeroPhoto: (String, Uri) -> Unit = { _, _ -> },
    onRemoveVehicleHeroPhoto: (String) -> Unit = {},
    onEditFuel: (String) -> Unit = {},
    onEditCost: (String) -> Unit = {},
    onOpenExplore: () -> Unit = {},
) {
    val active = state.activeVehicle
    var selectedTankId by remember(active?.id, state.tanks) { mutableStateOf(state.tanks.firstOrNull()?.id) }
    val curMonth = YearMonth.now()
    val prevMonth = curMonth.minusMonths(1)
    val isGarage = HomeLayout.fromStored(state.prefs.homeLayout) == HomeLayout.GARAGE

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val vId = active?.id
        if (uri != null && vId != null) {
            onSetVehicleHeroPhoto(vId, uri)
        }
    }
    var showPhotoMenu by remember(active?.id) { mutableStateOf(false) }

    if (isGarage && active != null) {
        GarageHomeContent(
            state = state,
            active = active,
            selectedTankId = selectedTankId,
            onSelectTank = { selectedTankId = it },
            curMonth = curMonth,
            prevMonth = prevMonth,
            onSelectVehicle = onSelectVehicle,
            onAddFuel = onAddFuel,
            onAddCost = onAddCost,
            onOpenTrips = onOpenTrips,
            onOpenLiveTrip = onOpenLiveTrip,
            onOpenGarage = onOpenGarage,
            onOpenReminders = onOpenReminders,
            onEditFuel = onEditFuel,
            onEditCost = onEditCost,
            onOpenExplore = onOpenExplore,
            onOpenBackup = onOpenBackup,
            onSnoozeBackupReminder = onSnoozeBackupReminder,
            onChangePhotoClick = {
                if (state.activeHeroPhotoPath != null) {
                    showPhotoMenu = true
                } else {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            },
        )
        if (showPhotoMenu) {
            AlertDialog(
                onDismissRequest = { showPhotoMenu = false },
                title = { Text("Vehicle photo") },
                text = { Text("Choose a new photo for ${active.name} or remove the saved photo.") },
                confirmButton = {
                    PrimaryButton(onClick = {
                        showPhotoMenu = false
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("Choose photo") }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            showPhotoMenu = false
                            onRemoveVehicleHeroPhoto(active.id)
                        }) { Text("Remove photo", color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { showPhotoMenu = false }) { Text(stringResource(R.string.action_cancel)) }
                    }
                },
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp),
    ) {
        item {
            ScreenHeader(stringResource(R.string.home_title), subtitle = stringResource(R.string.home_subtitle)) {
                VehicleSwitcherBar(
                    vehicles = state.vehicles,
                    activeVehicle = active,
                    onSelectVehicle = onSelectVehicle,
                    compact = true,
                )
            }
        }

        state.activeSession?.let { session ->
            item { ActiveTripCard(session, onOpenLiveTrip) }
        }

        if (active == null) {
            if (state.isLoading) return@LazyColumn
            item {
                EmptyStateCard(
                    title = "Welcome to MotoLedger",
                    message = "Keep track of fuel, costs, services and trips. No account needed, and everything stays on your phone.",
                    actionLabel = stringResource(R.string.home_add_first_vehicle),
                    onAction = onAddVehicle,
                )
            }
            item { WelcomeAction(stringResource(R.string.import_title), Icons.Default.UploadFile, onOpenImport) }
            item { WelcomeAction("Restore a MotoLedger backup", Icons.Default.Restore, onOpenBackup) }
            return@LazyColumn
        }

        val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
        val tank = state.tanks.firstOrNull { it.id == selectedTankId } ?: state.tanks.firstOrNull()
        item {
            ActiveVehicleHeroCard(
                vehicle = active,
                tank = tank,
                odometer = state.latestOdoM?.let { formatDistance(it, distUnit) },
                fillCount = state.fuels.count { tank == null || it.tankId == tank.id },
                onClick = onOpenGarage,
            )
        }

        if (state.tanks.size > 1) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.tanks.forEach { t ->
                        FilterChip(
                            selected = t.id == tank?.id,
                            onClick = { selectedTankId = t.id },
                            label = { Text("${t.name} (${humanizeFuel(t.fuelFamily)})") },
                        )
                    }
                }
            }
        }

        item {
            QuickActions(
                fuelLabel = stringResource(R.string.home_add_fuel),
                costLabel = stringResource(R.string.home_add_cost),
                tripLabel = stringResource(R.string.home_trip),
                onAddFuel = onAddFuel,
                onAddCost = onAddCost,
                onOpenTrips = onOpenTrips,
            )
        }

        backupReminderItem(state, onOpenBackup, onSnoozeBackupReminder)

        // Economy & Odometer Calculations
        val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
        val validSegs = state.segments.filter { (tank == null || it.tankId == tank.id) && it.quality == SegmentQuality.MEASURED.name }
        val domainSegs = validSegs.map {
            ConsumptionSegment(it.startFuelId, it.endFuelId, 0, it.distanceM, it.distanceM, it.consumedDecimal?.toDecimalOrNull(), SegmentQuality.MEASURED)
        }
        val latestEcon = domainSegs.lastOrNull()?.economy(econUnit)
        val prevEcon = if (domainSegs.size >= 2) domainSegs[domainSegs.size - 2].economy(econUnit) else null
        val weightedEcon = ConsumptionEngine.weightedEconomy(domainSegs, econUnit, includeEstimated = false)
        val improved = if (latestEcon != null && prevEcon != null) Economy.improved(prevEcon, latestEcon, econUnit) else null
        val lastFuel = state.fuels.firstOrNull { tank == null || it.tankId == tank.id }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                EconomyCard(
                    label = stringResource(R.string.home_latest),
                    icon = Icons.Default.Speed,
                    tone = LedgerTheme.colors.odometer,
                    economy = latestEcon,
                    unit = econUnit,
                    privacyMode = state.prefs.privacyMode,
                    supportingText = lastFuel?.let { formatDay(it.localDatetime, currentLocale()) } ?: stringResource(R.string.home_no_fills),
                    improved = improved,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                EconomyCard(
                    label = stringResource(R.string.home_weighted_avg),
                    icon = Icons.AutoMirrored.Filled.ShowChart,
                    tone = LedgerTheme.colors.economy,
                    economy = weightedEcon,
                    unit = econUnit,
                    privacyMode = state.prefs.privacyMode,
                    supportingText = if (validSegs.isEmpty()) {
                        stringResource(R.string.home_needs_full_fills)
                    } else {
                        pluralStringResource(R.plurals.home_measured_fills, validSegs.size, validSegs.size)
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }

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

            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val cardModifier = Modifier.weight(1f).fillMaxHeight()
                SpendingCard(stringResource(R.string.home_this_month), curMonth, curB, active.currency, state.prefs.privacyMode, cardModifier)
                SpendingCard(stringResource(R.string.home_last_month), prevMonth, prevB, active.currency, state.prefs.privacyMode, cardModifier)
            }
        }

        item { EfficiencyDropCard(domainSegs, econUnit) }
        item { EconomyTrendCard(domainSegs, state.fuels, econUnit) }

        if (state.tanks.size > 1) {
            item { BiFuelCostCard(state, active.currency, distUnit) }
        }

        item { UpcomingServiceCard(state, distUnit, onOpenReminders) }
        item { RecentEntriesCard(state, onEditFuel, onEditCost) }
        item { StationSummaryCard(state, active.currency, onOpenExplore) }
    }
}

/** For people who already have records somewhere and don't want to start from nothing. */
@Composable
private fun WelcomeAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    SecondaryButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun QuickActions(
    fuelLabel: String,
    costLabel: String,
    tripLabel: String,
    onAddFuel: () -> Unit,
    onAddCost: () -> Unit,
    onOpenTrips: () -> Unit,
) {
    val padding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(onClick = onAddFuel, modifier = Modifier.weight(1.2f), contentPadding = padding) {
            Text(fuelLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SecondaryButton(onClick = onAddCost, modifier = Modifier.weight(1f), contentPadding = padding) {
            Text(costLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SecondaryButton(onClick = onOpenTrips, modifier = Modifier.weight(0.9f), contentPadding = padding) {
            Text(tripLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EconomyCard(
    label: String,
    icon: ImageVector,
    tone: LedgerTone,
    economy: BigDecimal?,
    unit: EconomyUnit,
    privacyMode: Boolean,
    supportingText: String,
    modifier: Modifier = Modifier,
    improved: Boolean? = null,
) {
    PremiumCard(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconSquircle(icon, tone.container, tone.content, size = 30.dp, iconSize = 16.dp, cornerRadius = 9.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (privacyMode) "•••" else economy?.let(::formatNumber) ?: stringResource(R.string.status_unavailable),
                    // "Unavailable" is a word, not a reading, so it does not get the large number style.
                    style = if (economy != null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                )
                if (economy != null) {
                    Text(unit.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (improved != null && !privacyMode) {
                    Icon(
                        if (improved) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                        contentDescription = stringResource(if (improved) R.string.home_economy_better else R.string.home_economy_worse),
                        tint = if (improved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(supportingText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SpendingCard(
    label: String,
    month: YearMonth,
    spending: MoneyBucket,
    currency: String,
    privacyMode: Boolean,
    modifier: Modifier = Modifier,
) {
    PremiumCard(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatMonth(month, currentLocale()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text("Net: ${formatMoney(spending.net, currency, privacyMode)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            listOf("Fuel" to spending.fuel, "Other" to spending.expense, "Income" to spending.income).forEach { (name, amount) ->
                Text(
                    "$name: ${formatMoney(amount, currency, privacyMode)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UpcomingServiceCard(state: MainUiState, distanceUnit: DistanceUnit, onOpenReminders: () -> Unit) {
    val open = openReminders(state.reminders, LocalDate.now(), state.latestOdoM)
    val dueCount = open.count { (_, status) -> status.severity >= ReminderSeverity.URGENT }
    PremiumCard(onClick = onOpenReminders) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.home_upcoming_service), style = MaterialTheme.typography.titleMedium)
                    Text(
                        reminderSummary(open.size, dueCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (dueCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(stringResource(R.string.home_view_all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            }
            open.take(3).forEachIndexed { index, (reminder, status) ->
                if (index > 0) CardDivider()
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconSquircle(Icons.Default.Build, LedgerTheme.colors.neutral.container, LedgerTheme.colors.neutral.content, size = 34.dp, iconSize = 17.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(reminder.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(reminderDueText(reminder, distanceUnit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill(humanizeStatus(status.severity.name), reminderTone(status.severity))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GarageHomeContent(
    state: MainUiState,
    active: VehicleEntity,
    selectedTankId: String?,
    onSelectTank: (String) -> Unit,
    curMonth: YearMonth,
    prevMonth: YearMonth,
    onSelectVehicle: (String) -> Unit,
    onAddFuel: () -> Unit,
    onAddCost: () -> Unit,
    onOpenTrips: () -> Unit,
    onOpenLiveTrip: () -> Unit = onOpenTrips,
    onOpenGarage: () -> Unit,
    onOpenReminders: () -> Unit,
    onEditFuel: (String) -> Unit,
    onEditCost: (String) -> Unit,
    onOpenExplore: () -> Unit,
    onOpenBackup: () -> Unit,
    onSnoozeBackupReminder: () -> Unit,
    onChangePhotoClick: () -> Unit,
) {
    val tank = state.tanks.firstOrNull { it.id == selectedTankId } ?: state.tanks.firstOrNull()
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
    val validSegs = state.segments.filter { (tank == null || it.tankId == tank.id) && it.quality == SegmentQuality.MEASURED.name }
    val domainSegs = validSegs.map {
        ConsumptionSegment(it.startFuelId, it.endFuelId, 0, it.distanceM, it.distanceM, it.consumedDecimal?.toDecimalOrNull(), SegmentQuality.MEASURED)
    }
    val latestEcon = domainSegs.lastOrNull()?.economy(econUnit)
    val prevEcon = if (domainSegs.size >= 2) domainSegs[domainSegs.size - 2].economy(econUnit) else null
    val weightedEcon = ConsumptionEngine.weightedEconomy(domainSegs, econUnit, includeEstimated = false)
    val improved = if (latestEcon != null && prevEcon != null) Economy.improved(prevEcon, latestEcon, econUnit) else null
    val lastFuel = state.fuels.firstOrNull { tank == null || it.tankId == tank.id }
    val lastOdo = state.latestOdoM?.let { formatDistance(it, distUnit) } ?: "Unknown"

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

    val heroBitmap by produceState<ImageBitmap?>(initialValue = null, active.id, state.activeHeroPhotoPath) {
        val path = state.activeHeroPhotoPath
        value = if (path == null) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp),
    ) {
        // Top bar with vehicle switcher & garage access
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VehicleSwitcherBar(
                    vehicles = state.vehicles,
                    activeVehicle = active,
                    onSelectVehicle = onSelectVehicle,
                    compact = true,
                )
                TextButton(
                    onClick = onOpenGarage,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Default.Garage, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Garage")
                }
            }
        }

        state.activeSession?.let { session ->
            item { ActiveTripCard(session, onOpenLiveTrip) }
        }

        // Photo-led Garage Hero Card (~185 dp at 360 dp width, grows naturally for longer text / font scale)
        item {
            val subtitle = listOfNotNull(
                active.make?.takeIf { it.isNotBlank() },
                active.model?.takeIf { it.isNotBlank() },
                active.modelYear?.toString(),
            ).joinToString(" ").ifBlank { tank?.let { humanizeFuel(it.fuelFamily) } ?: humanizeCode(active.kind) }

            val latestEconStr = if (state.prefs.privacyMode) {
                "•••"
            } else {
                latestEcon?.let { "${formatNumber(it)} ${econUnit.label}" }
                    ?: stringResource(R.string.status_unavailable)
            }
            val curSpendStr = formatMoney(curB.net, active.currency, state.prefs.privacyMode)

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF0E2A20),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 185.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 185.dp)) {
                    heroBitmap?.let { bitmap ->
                        Image(
                            bitmap = bitmap,
                            contentDescription = active.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                    // High-contrast scrim for readability over bright or dark photos
                    Box(
                        modifier = Modifier.matchParentSize().background(
                            Brush.horizontalGradient(
                                colors = if (heroBitmap != null) {
                                    listOf(
                                        Color(0xE60B1E17),
                                        Color(0x990B1E17),
                                        Color(0x1A0B1E17),
                                    )
                                } else {
                                    listOf(
                                        Color(0xE60B1E17),
                                        Color(0xB80B1E17),
                                        Color(0x4D0B1E17),
                                    )
                                },
                            ),
                        ),
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 185.dp).padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    active.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD0E3DC),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "Odo: $lastOdo",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                                TextButton(
                                    onClick = onChangePhotoClick,
                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = Color(0xFFB7E4C7), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Change vehicle photo", color = Color(0xFFB7E4C7), style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            if (heroBitmap == null) {
                                Box(
                                    modifier = Modifier
                                        .size(92.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0x33FFFFFF))
                                        .clickable(onClick = onChangePhotoClick),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = vehicleIconForKind(active.kind),
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(42.dp),
                                    )
                                }
                            } else {
                                Spacer(Modifier.width(96.dp))
                            }
                        }

                        // Slim bottom strip inside the same hero
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xAA081611),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "This month: $curSpendStr",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${stringResource(R.string.home_latest)}: $latestEconStr",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFB7E4C7),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.tanks.size > 1) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.tanks.forEach { t ->
                        FilterChip(
                            selected = t.id == tank?.id,
                            onClick = { onSelectTank(t.id) },
                            label = { Text("${t.name} (${humanizeFuel(t.fuelFamily)})") },
                        )
                    }
                }
            }
        }

        // Next Service Reminder directly below the hero
        item {
            val open = openReminders(state.reminders, LocalDate.now(), state.latestOdoM)
            val nextRem = open.firstOrNull()
            PremiumCard(onClick = onOpenReminders) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconSquircle(Icons.Default.Build, LedgerTheme.colors.neutral.container, LedgerTheme.colors.neutral.content, size = 36.dp, iconSize = 18.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.home_upcoming_service), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (nextRem != null) {
                            Text("${nextRem.first.title} • ${reminderDueText(nextRem.first, distUnit)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text(reminderSummary(open.size, dueCount = 0), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(stringResource(R.string.home_view_all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
                }
                if (nextRem != null) {
                    nextRem.second.progress?.let { p ->
                        LinearProgressIndicator(
                            progress = { p.toFloat().coerceIn(0f, 1f) },
                            color = reminderTone(nextRem.second.severity).content,
                            trackColor = MaterialTheme.colorScheme.surfaceContainer,
                            drawStopIndicator = {},
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp).height(5.dp).clip(RoundedCornerShape(3.dp)),
                        )
                    }
                }
            }
        }

        item {
            QuickActions(
                fuelLabel = "Add fuel",
                costLabel = "Add cost",
                tripLabel = stringResource(R.string.nav_trips),
                onAddFuel = onAddFuel,
                onAddCost = onAddCost,
                onOpenTrips = onOpenTrips,
            )
        }

        backupReminderItem(state, onOpenBackup, onSnoozeBackupReminder)

        item { RecentEntriesCard(state, onEditFuel, onEditCost) }

        // Compact lower details: Weighted economy, Last fill, Month comparison
        item {
            PremiumCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.home_weighted_avg), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (state.prefs.privacyMode) "•••" else weightedEcon?.let { "${formatNumber(it)} ${econUnit.label}" } ?: stringResource(R.string.status_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Last fill", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(lastFuel?.let { formatDay(it.localDatetime, currentLocale()) } ?: "None", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${stringResource(R.string.home_last_month)} (${formatMonth(prevMonth, currentLocale())})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatMoney(prevB.net, active.currency, state.prefs.privacyMode), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item { EfficiencyDropCard(domainSegs, econUnit) }
        item { EconomyTrendCard(domainSegs, state.fuels, econUnit) }

        if (state.tanks.size > 1) {
            item { BiFuelCostCard(state, active.currency, distUnit) }
        }

        item { StationSummaryCard(state, active.currency, onOpenExplore) }
    }
}
