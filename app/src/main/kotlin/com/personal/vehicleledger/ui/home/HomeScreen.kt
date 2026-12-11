package com.personal.vehicleledger.ui.home

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.HomeLayout
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.components.*
import com.personal.vehicleledger.ui.theme.PvlBrandColors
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
    onOpenLiveTrip: () -> Unit = onOpenTrips,
    onOpenGarage: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenImport: () -> Unit,
    onSetVehicleHeroPhoto: (String, Uri) -> Unit = { _, _ -> },
    onRemoveVehicleHeroPhoto: (String) -> Unit = {},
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
                    Button(onClick = {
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
        // Top Editorial Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Overview",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
                VehicleSwitcherBar(
                    vehicles = state.vehicles,
                    activeVehicle = active,
                    onSelectVehicle = onSelectVehicle,
                    compact = true,
                )
            }
        }

        if (state.activeSession != null) {
            item {
                PremiumCard(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f),
                    onClick = onOpenLiveTrip,
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconSquircle(Icons.Default.GpsFixed, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val isRecoverable = state.activeSession.status == "RECOVERABLE"
                            Text(
                                if (isRecoverable) "Interrupted GPS trip detected" else "Trip session: ${state.activeSession.status}",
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
        }

        if (active == null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Offline fuel, cost, maintenance, and telemetry cockpit.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                EmptyStateCard(
                    title = "Welcome to MotoLedger",
                    message = "Offline-first fuel, cost, maintenance, and trip tracking. Add a vehicle or import your Fuelio backup to begin.",
                    actionLabel = stringResource(R.string.home_add_first_vehicle),
                    onAction = onOpenGarage,
                )
            }
            item {
                OutlinedButton(
                    onClick = onOpenImport,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Import Fuelio Backup / CSV")
                }
            }
            return@LazyColumn
        }

        // Garage Editorial Title + Primary "+ Fuel" CTA
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        stringResource(R.string.home_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = onAddFuel,
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(stringResource(R.string.home_add_fuel), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Forest-Pine Blueprint Hero Card & Multi-Tank Selector
        val tank = state.tanks.firstOrNull { it.id == selectedTankId } ?: state.tanks.firstOrNull()
        item {
            ActiveVehicleHeroCard(
                vehicle = active,
                tank = tank,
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
                            label = { Text("${t.name} (${t.fuelFamily})") },
                        )
                    }
                }
            }
        }

        // Secondary Quick Actions ("+ Cost" and "Trip")
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = onAddCost,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f).height(40.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Icons.Default.Receipt, contentDescription = null, modifier = Modifier.size(16.dp), tint = PvlBrandColors.ExpenseVioletFg)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.home_add_cost), style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onOpenTrips,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f).height(40.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Icons.Default.Route, contentDescription = null, modifier = Modifier.size(16.dp), tint = PvlBrandColors.EconGreenFg)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.home_trip), style = MaterialTheme.typography.labelLarge)
                }
            }
        }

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
        val lastOdo = state.latestOdoM?.let { formatDistance(it, DistanceUnit.valueOf(active.distanceUnit)) } ?: "Unknown"

        // 2x2 KPI Bento Grid — Row 1: Latest Economy + Weighted Average
        item {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PremiumCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.home_latest), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconSquircle(Icons.Default.Speed, PvlBrandColors.OdoBlueBg, PvlBrandColors.OdoBlueFg, size = 30.dp, iconSize = 16.dp, cornerRadius = 9.dp)
                        }
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                if (state.prefs.privacyMode) "•••" else latestEcon?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: stringResource(R.string.status_unavailable),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(econUnit.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 3.dp))
                        }
                        Text(
                            "Odo: $lastOdo • ${lastFuel?.localDatetime?.take(10) ?: "None"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                PremiumCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.home_weighted_avg), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconSquircle(Icons.AutoMirrored.Filled.ShowChart, PvlBrandColors.EconGreenBg, PvlBrandColors.EconGreenFg, size = 30.dp, iconSize = 16.dp, cornerRadius = 9.dp)
                        }
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                if (state.prefs.privacyMode) "•••" else weightedEcon?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: stringResource(R.string.status_unavailable),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            if (improved != null) {
                                Icon(
                                    if (improved) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                                    contentDescription = if (improved) "Improved" else "Worsened",
                                    tint = if (improved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp).padding(bottom = 2.dp),
                                )
                            }
                        }
                        Text(
                            if (validSegs.isEmpty()) "Add 2 full fills" else "${validSegs.size} measured fills • ${econUnit.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 2x2 KPI Bento Grid — Row 2: This Month & Previous Month Spending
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
                PremiumCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("This Month ($curMonth)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconSquircle(Icons.Default.LocalGasStation, PvlBrandColors.FuelPeachBg, PvlBrandColors.FuelPeachFg, size = 28.dp, iconSize = 15.dp, cornerRadius = 8.dp)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text("Fuel: ${formatMoney(curB.fuel.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                        Text("Other: ${formatMoney(curB.expense.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                        Text("Income: ${formatMoney(curB.income.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                        Text("Net: ${formatMoney(curB.net.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }

                PremiumCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Previous ($prevMonth)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconSquircle(Icons.Default.AccountBalanceWallet, PvlBrandColors.ExpenseVioletBg, PvlBrandColors.ExpenseVioletFg, size = 28.dp, iconSize = 15.dp, cornerRadius = 8.dp)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text("Fuel: ${formatMoney(prevB.fuel.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                        Text("Other: ${formatMoney(prevB.expense.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(14.dp))
                        Text("Net: ${formatMoney(prevB.net.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Consumption Anomaly Alert Banner (>= 4 measured fills with >= 15% drop)
        val anomaly = Analytics.detectConsumptionAnomaly(domainSegs, econUnit)
        if (anomaly != null) {
            item {
                val dropPct = anomaly.dropFraction.multiply(BigDecimal(100), MC).setScale(1, RoundingMode.HALF_EVEN).plain()
                PremiumCard(
                    containerColor = PvlBrandColors.DangerRedBg.copy(alpha = 0.45f),
                    borderColor = PvlBrandColors.DangerRedFg.copy(alpha = 0.5f),
                ) {
                    Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        IconSquircle(Icons.Default.WarningAmber, PvlBrandColors.DangerRedBg, PvlBrandColors.DangerRedFg)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Efficiency Drop Detected (-$dropPct%)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = PvlBrandColors.DangerRedFg)
                            Text(
                                "Latest ${anomaly.latestEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()} vs baseline ${anomaly.baselineEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()} ${econUnit.label}. Check tyre pressure, air filter, or fuel station.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        // Inline Fuel Economy Trend Chart (right below KPI grid!)
        if (domainSegs.size >= 2) {
            item {
                val recentSegPts = domainSegs.takeLast(12).mapIndexedNotNull { idx, seg ->
                    seg.economy(econUnit)?.let { ChartPoint("#${idx + 1}", it.toDouble()) }
                }
                if (recentSegPts.size >= 2) {
                    ChartWithTableToggle("Fuel Economy (${econUnit.label})", econUnit.label, recentSegPts)
                }
            }
        }

        // Bi-Fuel Running Cost Comparison Card (multi-tank vehicles only)
        if (state.tanks.size > 1) {
            item {
                PremiumCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Bi-Fuel Running Cost Comparison", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        state.tanks.forEachIndexed { idx, t ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            val tSegs = state.segments.filter { it.tankId == t.id && it.quality == SegmentQuality.MEASURED.name && it.distanceM > 0 }
                            val totalDistM = tSegs.sumOf { it.distanceM }
                            val totalCost = tSegs.mapNotNull { it.costEstimateDecimal?.toDecimalOrNull() }.fold(BigDecimal.ZERO, BigDecimal::add)
                            val costPerKm = if (totalDistM > 0 && totalCost.signum() > 0) Analytics.perKm(totalCost, totalDistM) else null
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text("${t.name} (${t.fuelFamily})", fontWeight = FontWeight.SemiBold)
                                    Text("${tSegs.size} measured segs • ${formatDistance(totalDistM, DistanceUnit.valueOf(active.distanceUnit))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    if (state.prefs.privacyMode) "•••" else costPerKm?.let { "${it.setScale(2, RoundingMode.HALF_EVEN).plain()} ${active.currency}/${DistanceUnit.valueOf(active.distanceUnit).label}" } ?: "Unavailable",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = PvlBrandColors.EconGreenFg,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Upcoming Service & Reminders Card
        item {
            val today = LocalDate.now()
            val evaluated = state.reminders.map { r ->
                val spec = ReminderSpec(r.dueDate?.let(LocalDate::parse), r.dueOdoM, r.warningDays, r.warningDistanceM, r.anchorDate?.let(LocalDate::parse), r.anchorOdoM, r.repeatMonths, r.repeatDistanceM)
                r to Reminders.evaluate(spec, today, state.latestOdoM)
            }
            val dueCount = evaluated.count { (r, st) ->
                (r.status == "ACTIVE" || r.status == "UNRESOLVED") && (st.severity == ReminderSeverity.DUE || st.severity == ReminderSeverity.URGENT)
            }
            PremiumCard(onClick = onOpenReminders) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(stringResource(R.string.home_upcoming_service), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                if (dueCount > 0) "$dueCount due or urgent reminder(s)" else "All reminders up to date (${state.reminders.size} total)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (dueCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(stringResource(R.string.home_view_all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
                    }

                    evaluated.take(3).forEachIndexed { i, (r, st) ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconSquircle(Icons.Default.Build, PvlBrandColors.ServiceStoneBg, PvlBrandColors.ServiceStoneFg, size = 34.dp, iconSize = 17.dp, cornerRadius = 10.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(r.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val dueStr = r.dueOdoM?.let { formatDistance(it, DistanceUnit.valueOf(active.distanceUnit)) } ?: r.dueDate ?: "Scheduled"
                                Text(dueStr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val (pillBg, pillFg) = when (st.severity) {
                                ReminderSeverity.URGENT, ReminderSeverity.DUE -> PvlBrandColors.DangerRedBg to PvlBrandColors.DangerRedFg
                                ReminderSeverity.UPCOMING -> PvlBrandColors.FuelPeachBg to PvlBrandColors.FuelPeachFg
                                else -> PvlBrandColors.ServiceStoneBg to PvlBrandColors.ServiceStoneFg
                            }
                            StatusPill(st.severity.name, pillBg, pillFg)
                        }
                    }
                }
            }
        }

        // Local Station Summary Card
        item {
            val priced = state.stationPrices.filter { it.currency == active.currency }
            val cheapest = priced.minByOrNull { it.priceDecimal.toDecimalOrNull() ?: BigDecimal("9999999") }
            val stationName = cheapest?.let { p -> state.stations.firstOrNull { it.id == p.stationId }?.name }
            PremiumCard {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconSquircle(Icons.Default.EvStation, PvlBrandColors.EconGreenBg, PvlBrandColors.EconGreenFg)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Local Stations & Prices", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (cheapest != null && stationName != null) {
                            Text("Best saved: $stationName • ${cheapest.priceDecimal} ${cheapest.currency}/${cheapest.unit}", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("Save local stations & fuel prices in Explore (${state.stations.size} saved).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Grouped Recent Activity Card
        item {
            val recentFuel = state.fuels.take(3).map {
                Triple(true, "Fuel • ${it.localDatetime.take(10)} • ${it.originalQuantity} ${it.originalUnit}", formatMoney(it.paidDecimal, it.currency, state.prefs.privacyMode))
            }
            val recentCost = state.costs.take(3).map {
                Triple(false, "${it.title} • ${it.localDatetime.take(10)}", formatMoney(it.amountDecimal, it.currency, state.prefs.privacyMode))
            }
            val combined = recentFuel + recentCost
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.home_recent_entries), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (combined.isEmpty()) {
                        Text("No entries yet. Use + Fuel or + Cost above.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        combined.forEachIndexed { idx, (isFuel, label, amt) ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconSquircle(
                                    icon = if (isFuel) Icons.Default.LocalGasStation else Icons.Default.Receipt,
                                    backgroundColor = if (isFuel) PvlBrandColors.FuelPeachBg else PvlBrandColors.OdoBlueBg,
                                    iconTint = if (isFuel) PvlBrandColors.FuelPeachFg else PvlBrandColors.OdoBlueFg,
                                    size = 34.dp,
                                    iconSize = 17.dp,
                                    cornerRadius = 10.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(8.dp))
                                Text(amt, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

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

        if (state.activeSession != null) {
            item {
                PremiumCard(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f),
                    onClick = onOpenLiveTrip,
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconSquircle(Icons.Default.GpsFixed, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val isRecoverable = state.activeSession.status == "RECOVERABLE"
                            Text(
                                if (isRecoverable) "Interrupted GPS trip detected" else "Trip session: ${state.activeSession.status}",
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
        }

        // Photo-led Garage Hero Card (~185 dp at 360 dp width, grows naturally for longer text / font scale)
        item {
            val subtitle = listOfNotNull(
                active.make?.takeIf { it.isNotBlank() },
                active.model?.takeIf { it.isNotBlank() },
                active.modelYear?.toString(),
            ).joinToString(" ").ifBlank { tank?.fuelFamily ?: active.kind }

            val latestEconStr = if (state.prefs.privacyMode) {
                "•••"
            } else {
                latestEcon?.setScale(2, RoundingMode.HALF_EVEN)?.plain()?.let { "$it ${econUnit.label}" }
                    ?: stringResource(R.string.status_unavailable)
            }
            val curSpendStr = formatMoney(curB.net.plain(), active.currency, state.prefs.privacyMode)

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF0E2A20),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 185.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 185.dp)) {
                    if (heroBitmap != null) {
                        Image(
                            bitmap = heroBitmap,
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
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "This month: $curSpendStr",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${stringResource(R.string.home_latest)}: $latestEconStr",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFB7E4C7),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                            label = { Text("${t.name} (${t.fuelFamily})") },
                        )
                    }
                }
            }
        }

        // Next Service Reminder directly below the hero
        item {
            val today = LocalDate.now()
            val evaluated = state.reminders.map { r ->
                val spec = ReminderSpec(r.dueDate?.let(LocalDate::parse), r.dueOdoM, r.warningDays, r.warningDistanceM, r.anchorDate?.let(LocalDate::parse), r.anchorOdoM, r.repeatMonths, r.repeatDistanceM)
                r to Reminders.evaluate(spec, today, state.latestOdoM)
            }
            val nextRem = evaluated.firstOrNull { (r, _) -> r.status == "ACTIVE" || r.status == "UNRESOLVED" } ?: evaluated.firstOrNull()
            PremiumCard(onClick = onOpenReminders) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconSquircle(Icons.Default.Build, PvlBrandColors.ServiceStoneBg, PvlBrandColors.ServiceStoneFg, size = 36.dp, iconSize = 18.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.home_upcoming_service), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (nextRem != null) {
                            val (r, _) = nextRem
                            val dueStr = r.dueOdoM?.let { formatDistance(it, distUnit) } ?: r.dueDate ?: "Scheduled"
                            Text("${r.title} • $dueStr", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text("All reminders up to date (${state.reminders.size} total)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(stringResource(R.string.home_view_all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
                }
                if (nextRem != null) {
                    nextRem.second.progress?.let { p ->
                        LinearProgressIndicator(
                            progress = { p.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp).height(5.dp).clip(RoundedCornerShape(3.dp)),
                        )
                    }
                }
            }
        }

        // Primary Add fuel + Add cost + Trips actions (>= 48 dp height)
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onAddFuel,
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.weight(1.2f).defaultMinSize(minHeight = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text("Add fuel", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onAddCost,
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text("Add cost", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenTrips,
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(0.9f).defaultMinSize(minHeight = 48.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text("Trips", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Compact ruled rows for recent entries
        item {
            val recentFuel = state.fuels.take(3).map {
                Triple(true, "Fuel • ${it.localDatetime.take(10)} • ${it.originalQuantity} ${it.originalUnit}", formatMoney(it.paidDecimal, it.currency, state.prefs.privacyMode))
            }
            val recentCost = state.costs.take(3).map {
                Triple(false, "${it.title} • ${it.localDatetime.take(10)}", formatMoney(it.amountDecimal, it.currency, state.prefs.privacyMode))
            }
            val combined = recentFuel + recentCost
            PremiumCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.home_recent_entries), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (combined.isEmpty()) {
                        Text("No entries yet. Use Add fuel or Add cost above.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        combined.forEachIndexed { idx, (_, label, amt) ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(8.dp))
                                Text(amt, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Compact lower details: Weighted economy, Last fill, Month comparison
        item {
            PremiumCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.home_weighted_avg), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (state.prefs.privacyMode) "•••" else weightedEcon?.setScale(2, RoundingMode.HALF_EVEN)?.plain()?.let { "$it ${econUnit.label}" } ?: stringResource(R.string.status_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Last fill", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(lastFuel?.localDatetime?.take(10) ?: "None", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Previous ($prevMonth)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatMoney(prevB.net.plain(), active.currency, state.prefs.privacyMode), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        val anomaly = Analytics.detectConsumptionAnomaly(domainSegs, econUnit)
        if (anomaly != null) {
            item {
                val dropPct = anomaly.dropFraction.multiply(BigDecimal(100), MC).setScale(1, RoundingMode.HALF_EVEN).plain()
                PremiumCard(
                    containerColor = PvlBrandColors.DangerRedBg.copy(alpha = 0.45f),
                    borderColor = PvlBrandColors.DangerRedFg.copy(alpha = 0.5f),
                ) {
                    Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        IconSquircle(Icons.Default.WarningAmber, PvlBrandColors.DangerRedBg, PvlBrandColors.DangerRedFg)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Efficiency Drop Detected (-$dropPct%)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = PvlBrandColors.DangerRedFg)
                            Text(
                                "Latest ${anomaly.latestEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()} vs baseline ${anomaly.baselineEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()} ${econUnit.label}.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        if (domainSegs.size >= 2) {
            item {
                val recentSegPts = domainSegs.takeLast(12).mapIndexedNotNull { idx, seg ->
                    seg.economy(econUnit)?.let { ChartPoint("#${idx + 1}", it.toDouble()) }
                }
                if (recentSegPts.size >= 2) {
                    ChartWithTableToggle("Fuel Economy (${econUnit.label})", econUnit.label, recentSegPts)
                }
            }
        }

        if (state.tanks.size > 1) {
            item {
                PremiumCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Bi-Fuel Running Cost Comparison", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        state.tanks.forEachIndexed { idx, t ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            val tSegs = state.segments.filter { it.tankId == t.id && it.quality == SegmentQuality.MEASURED.name && it.distanceM > 0 }
                            val totalDistM = tSegs.sumOf { it.distanceM }
                            val totalCost = tSegs.mapNotNull { it.costEstimateDecimal?.toDecimalOrNull() }.fold(BigDecimal.ZERO, BigDecimal::add)
                            val costPerKm = if (totalDistM > 0 && totalCost.signum() > 0) Analytics.perKm(totalCost, totalDistM) else null
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text("${t.name} (${t.fuelFamily})", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                    Text("${tSegs.size} measured segs • ${formatDistance(totalDistM, distUnit)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    if (state.prefs.privacyMode) "•••" else costPerKm?.let { "${it.setScale(2, RoundingMode.HALF_EVEN).plain()} ${active.currency}/${distUnit.label}" } ?: stringResource(R.string.status_unavailable),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = PvlBrandColors.EconGreenFg,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            val priced = state.stationPrices.filter { it.currency == active.currency }
            val cheapest = priced.minByOrNull { it.priceDecimal.toDecimalOrNull() ?: BigDecimal("9999999") }
            val stationName = cheapest?.let { p -> state.stations.firstOrNull { it.id == p.stationId }?.name }
            PremiumCard {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconSquircle(Icons.Default.EvStation, PvlBrandColors.EconGreenBg, PvlBrandColors.EconGreenFg, size = 34.dp, iconSize = 17.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Local Stations & Prices", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (cheapest != null && stationName != null) {
                            Text("Best saved: $stationName • ${cheapest.priceDecimal} ${cheapest.currency}/${cheapest.unit}", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("Save local stations & fuel prices in Explore (${state.stations.size} saved).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
