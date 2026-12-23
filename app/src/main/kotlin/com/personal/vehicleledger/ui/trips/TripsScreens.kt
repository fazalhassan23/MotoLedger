package com.personal.vehicleledger.ui.trips

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.data.db.TripStopEntity
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.tracking.LiveTripNotification
import com.personal.vehicleledger.tracking.TrackingSessionRuntimeState
import com.personal.vehicleledger.tracking.TripTrackingService
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import com.personal.vehicleledger.ui.components.InputDialog
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.ScreenHeader
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatDayTime
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.components.humanizeStatus
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.VehicleSwitcherBar
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.DistanceUnit
import com.pvl.domain.WorkRule
import com.pvl.domain.gpx.GpxPoint
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import kotlinx.coroutines.launch
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TripsScreen(
    vm: MainViewModel,
    state: MainUiState,
    onOpenTrip: (String) -> Unit,
    onAddManualTrip: () -> Unit = {},
    onOpenLiveTracker: () -> Unit = {},
    onAddVehicle: () -> Unit = {},
) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var showAutomationDialog by remember { mutableStateOf(false) }

    fun isLocationServicesEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fine = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        when {
            fine && active != null -> {
                if (!isLocationServicesEnabled()) {
                    vm.notify("Location services (GPS) are turned off. Enable Location in device settings to record trips.")
                } else {
                    ContextCompat.startForegroundService(context, TripTrackingService.startIntent(context, active.id))
                    onOpenLiveTracker()
                }
            }
            coarse -> vm.notify("Precise location is required for GPS trip recording. Enable Precise Location in Settings, or use Manual Trip.")
            else -> vm.notify("Location permission denied; manual trip entry remains available.")
        }
    }

    if (active == null) {
        if (state.isLoading) return
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            NoVehicleState(onAddVehicle)
        }
        return
    }

    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val catById = remember(state.tripCategories) { state.tripCategories.associateBy { it.id } }
    var tripLimit by remember(active.id) { mutableIntStateOf(100) }

    Column(
        modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(stringResource(R.string.nav_trips)) {
            VehicleSwitcherBar(
                vehicles = state.vehicles,
                activeVehicle = active,
                onSelectVehicle = vm::selectVehicle,
                compact = true,
            )
        }
        // Active Session / Controls
        PremiumCard(onClick = if (state.activeSession != null) onOpenLiveTracker else null) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconSquircle(Icons.Default.GpsFixed, LedgerTheme.colors.fuel.container, LedgerTheme.colors.fuel.content, size = 34.dp, iconSize = 18.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.trips_recorder_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Keeps recording in the background. Bluetooth can offer to start a trip.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { showAutomationDialog = true }) {
                        Icon(Icons.Default.Tune, contentDescription = "Auto-Trip Rules")
                    }
                }
                val sess = state.activeSession
                if (sess == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(
                            onClick = {
                                val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (hasFine) {
                                    if (!isLocationServicesEnabled()) {
                                        vm.notify("Location services (GPS) are turned off. Enable Location in device settings to record trips.")
                                    } else {
                                        ContextCompat.startForegroundService(context, TripTrackingService.startIntent(context, active.id))
                                        onOpenLiveTracker()
                                    }
                                } else {
                                    val perms = buildList {
                                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    permissionLauncher.launch(perms.toTypedArray())
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.trips_start_gps))
                        }
                        SecondaryButton(
                            onClick = onAddManualTrip,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.EditRoad, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.trips_manual_trip))
                        }
                    }
                } else {
                    val rt = remember(sess.stateJson) { LiveTripNotification.parseRuntimeState(sess.stateJson) }
                    val nowMs by produceState(initialValue = System.currentTimeMillis(), sess.status, sess.startedMs) {
                        value = System.currentTimeMillis()
                        while (sess.status == "RECORDING") {
                            delay(1_000L)
                            value = System.currentTimeMillis()
                        }
                    }
                    val activeMs = (rt ?: TrackingSessionRuntimeState()).activeElapsedMs(
                        nowMs = nowMs,
                        fallbackStartedMs = sess.startedMs,
                        paused = sess.status == "PAUSED",
                    )
                    val elapsedText = LiveTripNotification.formatDuration(activeMs)
                    val liveDistText = formatDistance(rt?.distanceM ?: 0L, distUnit)
                    val speedText = if (sess.status == "RECORDING") {
                        rt?.currentSpeedMps?.let { LiveTripNotification.formatSpeed(it, distUnit) }
                    } else {
                        null
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatusPill(
                            text = "${humanizeStatus(sess.status)} • ${humanizeCode(sess.trigger)}",
                            backgroundColor = if (sess.status == "RECORDING") LedgerTheme.colors.economy.container else LedgerTheme.colors.neutral.container,
                            textColor = if (sess.status == "RECORDING") LedgerTheme.colors.economy.content else LedgerTheme.colors.neutral.content,
                        )
                        Text(
                            text = listOfNotNull(elapsedText, liveDistText, speedText).joinToString(" • "),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                    }
                    val subTelemetry = listOfNotNull(
                        rt?.let { "${it.acceptedPoints} pts" },
                        rt?.movingAvgSpeedMps?.let { "Avg ${LiveTripNotification.formatSpeed(it, distUnit)}" },
                        rt?.lastAccuracyM?.let { "GPS ±${it.roundToInt()} m" },
                    ).joinToString(" • ")
                    if (subTelemetry.isNotEmpty()) {
                        Text(
                            text = subTelemetry,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (sess.status == "RECORDING") {
                            SecondaryButton(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE)) }) { Text("Pause") }
                        } else {
                            PrimaryButton(onClick = { ContextCompat.startForegroundService(context, Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME)) }) { Text("Resume") }
                        }
                        PrimaryButton(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP)) }) { Text("Stop & Save") }
                        TextButton(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_DISCARD)) }) { Text("Discard") }
                    }
                    SecondaryButton(
                        onClick = onOpenLiveTracker,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.trips_open_live_tracker))
                    }
                }
            }
        }

        // Summary
        val totalDistM = state.trips.sumOf { it.distanceM ?: 0L }
        Text(
            pluralStringResource(R.plurals.trips_summary, state.trips.size, state.trips.size, formatDistance(totalDistM, distUnit)),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.trips.isEmpty()) {
            EmptyStateCard("No Trips Yet", "Start a live GPS recording or log a manual trip offline.", icon = Icons.Default.Route)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(state.trips.take(tripLimit), key = { it.id }) { t ->
                    val cat = t.categoryId?.let { catById[it]?.name } ?: "Unclassified"
                    PremiumCard(onClick = { onOpenTrip(t.id) }) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconSquircle(
                                icon = Icons.Default.Route,
                                backgroundColor = LedgerTheme.colors.economy.container,
                                iconTint = LedgerTheme.colors.economy.content,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    listOfNotNull(t.startLabel, t.endLabel).joinToString(" → ").ifBlank { "Trip ${t.id.take(6)}" },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${formatDayTime(t.startLocal, currentLocale())} • $cat",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                t.estimateDecimal?.let { rawEst ->
                                    val cleanEst = rawEst.toDecimalOrNull()?.setScale(2, RoundingMode.HALF_EVEN)?.plain() ?: rawEst
                                    Text(
                                        "Est. cost: $cleanEst ${t.currency ?: active.currency} (not counted in actual spend)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(t.distanceM?.let { formatDistance(it, distUnit) } ?: "Unknown", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                t.activeDurationMs?.let { Text("${it / 60_000} min", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
                if (state.trips.size > tripLimit) {
                    item(key = "load_more_trips") {
                        SecondaryButton(onClick = { tripLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
                            Text("${stringResource(R.string.logs_load_more)} (${state.trips.size - tripLimit})")
                        }
                    }
                }
            }
        }
    }

    if (showAutomationDialog) {
        TripAutomationDialog(vm = vm, state = state, vehicleId = active.id, onDismiss = { showAutomationDialog = false })
    }
}

@SuppressLint("MissingPermission")
private fun loadPairedBtDevices(context: Context): List<Pair<String, String>> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    return runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        mgr?.adapter?.bondedDevices?.map { d -> (d.name ?: "Bluetooth Device") to d.address }.orEmpty()
    }.getOrDefault(emptyList())
}

@Composable
private fun TripAutomationDialog(
    vm: MainViewModel,
    state: MainUiState,
    vehicleId: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val schedules by vm.workSchedulesFlow.collectAsState()
    var tab by remember { mutableIntStateOf(0) }

    var btGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        )
    }
    val btPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        btGranted = granted
    }
    // The offer to start a trip is a notification, so without this nothing would show.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.notify("Allow notifications for MotoLedger, or it can't offer to start a trip.")
    }
    val pairedDevices = remember(btGranted) {
        if (!btGranted) emptyList() else loadPairedBtDevices(context)
    }

    var btAddress by remember { mutableStateOf("") }
    var btLabel by remember { mutableStateOf("") }
    var disconnectPolicy by remember { mutableStateOf("STOP") }

    var selectedDays by remember {
        mutableStateOf(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY))
    }
    var startHourText by remember { mutableStateOf("9") }
    var startMinText by remember { mutableStateOf("0") }
    var endHourText by remember { mutableStateOf("18") }
    var endMinText by remember { mutableStateOf("0") }
    var workCatId by remember(state.tripCategories) {
        mutableStateOf(
            state.tripCategories.firstOrNull { it.name.contains("work", true) || it.name.contains("business", true) }?.id
                ?: state.tripCategories.firstOrNull()?.id.orEmpty()
        )
    }

    InputDialog(
        title = "Auto-Trip Automation",
        onDismissRequest = onDismiss,
        spacing = 10.dp,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    ) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Bluetooth (${state.bluetoothBindings.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Work Hours (${schedules.size})") })
        }
        if (tab == 0) {
            Text("When your vehicle's Bluetooth connects, a notification offers to start the trip. When it disconnects, the trip stops or pauses by itself.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!btGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SecondaryButton(onClick = { btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant Bluetooth Access to Pick Paired Device")
                }
            } else if (pairedDevices.isNotEmpty()) {
                Text("Paired Devices", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pairedDevices.forEach { (name, addr) ->
                        FilterChip(
                            selected = btAddress == addr,
                            onClick = { btAddress = addr; btLabel = name },
                            label = { Text(name) },
                        )
                    }
                }
            }
            OutlinedTextField(value = btAddress, onValueChange = { btAddress = it }, label = { Text("Device MAC Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = btLabel, onValueChange = { btLabel = it }, label = { Text("Label (e.g. Car Audio)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = disconnectPolicy == "STOP", onClick = { disconnectPolicy = "STOP" }, label = { Text("On Disconnect: Stop") })
                FilterChip(selected = disconnectPolicy == "PAUSE", onClick = { disconnectPolicy = "PAUSE" }, label = { Text("Pause") })
            }
            PrimaryButton(
                onClick = {
                    vm.saveBluetoothBinding(vehicleId, btAddress, btLabel, disconnectPolicy)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    btAddress = ""; btLabel = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Add Bluetooth Trigger") }
            state.bluetoothBindings.forEach { b ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(b.label ?: b.associationKey, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("${b.associationKey} • ${b.disconnectPolicy}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = b.enabled == 1, onCheckedChange = { vm.toggleBluetoothBinding(b, it) })
                        IconButton(onClick = { vm.deleteBluetoothBinding(b.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
                    }
                }
            }
        } else {
            Text("Trips started within work windows automatically classify with the selected category.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { day ->
                    FilterChip(
                        selected = day in selectedDays,
                        onClick = { selectedDays = if (day in selectedDays) selectedDays - day else selectedDays + day },
                        label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.US)) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = startHourText, onValueChange = { startHourText = it }, label = { Text("Start Hr") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(value = startMinText, onValueChange = { startMinText = it }, label = { Text("Min") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(value = endHourText, onValueChange = { endHourText = it }, label = { Text("End Hr") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(value = endMinText, onValueChange = { endMinText = it }, label = { Text("Min") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.tripCategories.forEach { c ->
                    FilterChip(selected = workCatId == c.id, onClick = { workCatId = c.id }, label = { Text(c.name) })
                }
            }
            PrimaryButton(
                onClick = {
                    val sh = (startHourText.toIntOrNull() ?: 9).coerceIn(0, 23)
                    val sm = (startMinText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    val eh = (endHourText.toIntOrNull() ?: 18).coerceIn(0, 23)
                    val em = (endMinText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    if (workCatId.isNotBlank()) {
                        vm.saveWorkSchedule(vehicleId, workCatId, WorkRule.maskOf(selectedDays), sh * 60 + sm, eh * 60 + em)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Add Work Schedule") }
            val catMap = state.tripCategories.associateBy { it.id }
            schedules.forEach { ws ->
                val days = WorkRule.daysOf(ws.dayMask).joinToString(",") { it.getDisplayName(TextStyle.SHORT, Locale.US) }
                val win = "%02d:%02d–%02d:%02d".format(ws.startMinute / 60, ws.startMinute % 60, ws.endMinute / 60, ws.endMinute % 60)
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(catMap[ws.categoryId]?.name ?: ws.categoryId, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("$days • $win", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = ws.active == 1, onCheckedChange = { vm.toggleWorkSchedule(ws, it) })
                        IconButton(onClick = { vm.deleteWorkSchedule(ws.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    vm: MainViewModel,
    state: MainUiState,
    tripId: String,
    onEdit: () -> Unit,
    onBack: () -> Unit,
) {
    val trip = state.trips.firstOrNull { it.id == tripId }
    val active = state.activeVehicle
    val context = LocalContext.current
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val points by remember(tripId) { vm.container.db.tripDao().observePoints(tripId) }.collectAsState(initial = emptyList())
    val stops by remember(tripId) { vm.container.db.tripDao().observeStops(tripId) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }
    var scrubberPos by remember { mutableFloatStateOf(0f) }

    if (trip == null || active == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Trip not found") }
        return
    }
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val speedFactor = if (distUnit == DistanceUnit.MI) 2.23693629 else 3.6
    val speedUnitLabel = if (distUnit == DistanceUnit.MI) "mph" else "km/h"
    val acceptedPts = remember(points) { points.filter { it.accepted == 1 } }
    val selectedIdx = if (acceptedPts.isEmpty()) 0 else (scrubberPos * (acceptedPts.size - 1)).toInt().coerceIn(0, acceptedPts.size - 1)
    val selectedPt = acceptedPts.getOrNull(selectedIdx)

    Scaffold(
        topBar = {
            LedgerTopBar(
                title = listOfNotNull(trip.startLabel, trip.endLabel).joinToString(" → ").ifBlank { "Trip Detail" },
                onBack = onBack,
                actions = {
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit trip") }
                    IconButton(enabled = !isExporting, onClick = {
                        val gpxPts = acceptedPts.map {
                            GpxPoint(it.segmentNo, it.latitude, it.longitude, it.altitudeM, Instant.ofEpochMilli(it.capturedMs))
                        }
                        isExporting = true
                        scope.launch {
                            try {
                                val intent = SelectiveExporter.prepareShareIntent(context, "trip_${trip.id.take(8)}.gpx", "application/gpx+xml") { out ->
                                    SelectiveExporter.exportGpx(trip.startLabel ?: trip.startLocal, gpxPts, out)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share GPX"))
                            } finally {
                                isExporting = false
                            }
                        }
                    }) { Icon(Icons.Default.Share, contentDescription = "Export GPX") }
                },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${formatDayTime(trip.startLocal, currentLocale())} • ${humanizeCode(trip.source)} (${humanizeStatus(trip.status)})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("Distance: ${trip.distanceM?.let { formatDistance(it, distUnit) } ?: "Unknown"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        trip.activeDurationMs?.let { Text("Active duration: ${it / 60_000} min", style = MaterialTheme.typography.bodyMedium) }
                        trip.maxSpeedMps?.let { Text("Max speed: ${"%.1f".format(it * speedFactor)} $speedUnitLabel", style = MaterialTheme.typography.bodyMedium) }
                    }
                    trip.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }

            // Route polyline canvas & scrubber
            if (acceptedPts.size >= 2) {
                var showMapConsent by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Route & Scrubber", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FilterChip(
                        selected = state.prefs.openFreeMapOptIn,
                        onClick = {
                            if (state.prefs.openFreeMapOptIn) {
                                vm.updatePrefs { it.copy(openFreeMapOptIn = false) }
                            } else {
                                showMapConsent = true
                            }
                        },
                        label = { Text(stringResource(R.string.trip_map_toggle)) },
                        leadingIcon = { Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
                    )
                }
                RouteCanvas(
                    points = acceptedPts,
                    stops = stops,
                    highlightIndex = selectedIdx,
                    distUnit = distUnit,
                    onlineMapOptIn = state.prefs.openFreeMapOptIn,
                )
                if (showMapConsent) {
                    OnlineMapConsentDialog(
                        onAgree = {
                            showMapConsent = false
                            vm.updatePrefs { it.copy(openFreeMapOptIn = true) }
                        },
                        onDismiss = { showMapConsent = false },
                    )
                }
                Slider(value = scrubberPos, onValueChange = { scrubberPos = it })
                selectedPt?.let { pt ->
                    Text(
                        "Sample #${pt.seq}: (${ "%.4f".format(pt.latitude) }, ${ "%.4f".format(pt.longitude) })" +
                            (pt.speedMps?.let { " • ${"%.1f".format(it * speedFactor)} $speedUnitLabel" } ?: "") +
                            (pt.altitudeM?.let { " • ${"%.0f".format(it)} m" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (stops.isNotEmpty()) {
                    Text("Detected Stops (${stops.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    stops.forEachIndexed { idx, s ->
                        val durMin = ((s.endMs - s.startMs) / 60_000L).coerceAtLeast(0L)
                        Text(
                            "Stop #${idx + 1}: ${durMin}m • ${s.method}" +
                                (if (s.latitude != null && s.longitude != null) " (${"%.4f".format(s.latitude)}, ${"%.4f".format(s.longitude)})" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val speedPts = remember(acceptedPts, speedFactor) {
                    acceptedPts.mapIndexedNotNull { i, p -> p.speedMps?.let { ChartPoint("#$i", it * speedFactor) } }
                }
                ChartWithTableToggle("Speed Profile", speedUnitLabel, speedPts)

                val altPts = remember(acceptedPts) {
                    acceptedPts.mapIndexedNotNull { i, p -> p.altitudeM?.let { ChartPoint("#$i", it) } }
                }
                ChartWithTableToggle("Altitude Profile", "m", altPts)
            }

            if (trip.odoId == null && (trip.distanceM ?: 0L) > 0) {
                PrimaryButton(onClick = { vm.approveTripOdo(trip.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Propose & Apply Odometer Update (+${formatDistance(trip.distanceM!!, distUnit)})")
                }
            } else if (trip.odoId != null) {
                Text("Odometer observation recorded from this trip.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            SecondaryButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                destructive = true,
            ) { Text("Delete Trip") }
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "Delete Trip?",
            body = "This removes the trip and any odometer reading created from it.",
            confirmText = "Delete",
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                vm.deleteTrip(trip.id)
                onBack()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

}

@Composable
private fun RouteCanvas(
    points: List<TripPointEntity>,
    stops: List<TripStopEntity>,
    highlightIndex: Int,
    distUnit: DistanceUnit = DistanceUnit.KM,
    onlineMapOptIn: Boolean = false,
) {
    var zoomFactor by rememberSaveable(points) { mutableFloatStateOf(1f) }
    var panOffsetPx by remember(points) { mutableStateOf(Offset.Zero) }

    val refLat = remember(points) { points.map { it.latitude }.average() }
    val refLon = remember(points) { points.map { it.longitude }.average() }
    val easts = remember(points, refLat, refLon) { points.map { LiveTrackerMapMath.eastM(it.longitude, refLat, refLon) } }
    val norths = remember(points, refLat) { points.map { LiveTrackerMapMath.northM(it.latitude, refLat) } }
    val midE = remember(easts) { (easts.min() + easts.max()) / 2.0 }
    val midN = remember(norths) { (norths.min() + norths.max()) / 2.0 }
    val spanM = remember(easts, norths) {
        kotlin.math.max(250.0, kotlin.math.max(easts.max() - easts.min(), norths.max() - norths.min()) * 1.25)
    }

    val density = LocalDensity.current
    val maxScaleBarPx = with(density) { 88.dp.toPx() }
    val estCanvasPx = with(density) { 210.dp.toPx() }.coerceAtLeast(1f)
    val metresPerPx = (spanM / estCanvasPx) / zoomFactor
    val onlineMap = if (onlineMapOptIn) rememberSaveable(saver = OnlineTripMapState.Saver) { OnlineTripMapState() } else null
    val readyMap = onlineMap?.takeIf { it.status == OnlineMapStatus.READY }
    val shownMetresPerPx = readyMap?.metresPerPx ?: metresPerPx
    val (scaleWidthPx, scaleLabel) = remember(shownMetresPerPx, maxScaleBarPx, distUnit) {
        LiveTrackerMapMath.computeNiceScaleBar(shownMetresPerPx, maxScaleBarPx, distUnit)
    }

    // Dragging on the map moves the map, so a low screen needs room beside it to scroll the page.
    val mapHeight = minOf(240.dp, LocalConfiguration.current.screenHeightDp.dp / 2)

    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(mapHeight)
                .clip(RoundedCornerShape(20.dp))
                .background(PvlBrandColors.TelemetrySurface)
        ) {
            if (onlineMap != null) {
                val pins = remember(points, stops) {
                    buildList {
                        points.firstOrNull()?.let { add(TripMapPin(it.latitude, it.longitude, TripMapPinKind.START)) }
                        points.lastOrNull()?.let { add(TripMapPin(it.latitude, it.longitude, TripMapPinKind.END)) }
                        stops.forEach { stop ->
                            if (stop.latitude != null && stop.longitude != null) {
                                add(TripMapPin(stop.latitude, stop.longitude, TripMapPinKind.STOP))
                            }
                        }
                    }
                }
                OnlineTripMap(
                    state = onlineMap,
                    points = points,
                    pins = pins,
                    position = points.getOrNull(highlightIndex)?.let { TripMapPosition(it.latitude, it.longitude) },
                    cameraFor = { route, width, height -> TripMapGeometry.cameraToFit(route, width, height) },
                    modifier = Modifier.matchParentSize(),
                )
            }
            // Without the online map, while it loads and when it can't load, the route is drawn here.
            if (readyMap == null) Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(PvlBrandColors.TelemetrySurface)
                    .pointerInput(points) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (zoom != 1f) zoomFactor = (zoomFactor * zoom).coerceIn(0.4f, 10f)
                            if (pan != Offset.Zero) panOffsetPx += pan
                        }
                    }
            ) {
                // The route is only laid out again when it, the zoom or the pan changes, not on every step of the slider.
                val currentHighlight by rememberUpdatedState(points.getOrNull(highlightIndex))
                Spacer(modifier = Modifier.fillMaxSize().padding(18.dp).drawWithCache {
                    val w = size.width
                    val h = size.height
                    val cx = w / 2f + panOffsetPx.x
                    val cy = h / 2f + panOffsetPx.y
                    val pxPerMetre = (1.0 / metresPerPx).toFloat()

                    fun toOffset(lat: Double, lon: Double): Offset {
                        val e = (LiveTrackerMapMath.eastM(lon, refLat, refLon) - midE).toFloat()
                        val n = (LiveTrackerMapMath.northM(lat, refLat) - midN).toFloat()
                        return Offset(cx + e * pxPerMetre, cy - n * pxPerMetre)
                    }

                    val paths = points.groupBy { it.segmentNo }.values.filter { it.size >= 2 }.map { segPts ->
                        trailPath(segPts) { toOffset(it.latitude, it.longitude) }
                    }

                    onDrawBehind {
                        val gridStep = 28.dp.toPx()
                        var gx = 0f
                        while (gx < w) {
                            drawLine(PvlBrandColors.TelemetryGrid, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                            gx += gridStep
                        }
                        var gy = 0f
                        while (gy < h) {
                            drawLine(PvlBrandColors.TelemetryGrid, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                            gy += gridStep
                        }

                        paths.forEach { path ->
                            drawPath(
                                path,
                                color = PvlBrandColors.TelemetryRouteGlow.copy(alpha = 0.28f),
                                style = Stroke(width = 14f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                            drawPath(
                                path,
                                color = PvlBrandColors.TelemetryRouteStroke,
                                style = Stroke(width = 5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                        points.firstOrNull()?.let { startPt ->
                            drawCircle(color = PvlBrandColors.TelemetryStartPin, radius = 8f, center = toOffset(startPt.latitude, startPt.longitude))
                        }
                        points.lastOrNull()?.let { endPt ->
                            drawCircle(color = PvlBrandColors.TelemetryEndPin, radius = 8f, center = toOffset(endPt.latitude, endPt.longitude))
                        }
                        stops.forEach { stop ->
                            if (stop.latitude != null && stop.longitude != null) {
                                drawCircle(color = PvlBrandColors.TelemetryStopPin, radius = 9f, center = toOffset(stop.latitude, stop.longitude))
                            }
                        }
                        currentHighlight?.let { hp ->
                            val center = toOffset(hp.latitude, hp.longitude)
                            drawCircle(color = PvlBrandColors.TelemetryEndPin, radius = 12f, center = center)
                            drawCircle(color = PvlBrandColors.TelemetryRouteStroke, radius = 7f, center = center)
                        }
                    }
                })
            }

            if (scaleWidthPx > 0f) {
                MapReadout(onMap = readyMap != null, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                    MapScaleBar(scaleLabel, with(density) { scaleWidthPx.toDp() })
                }
            }

            Row(
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    onClick = { if (readyMap != null) readyMap.zoomOut() else zoomFactor = (zoomFactor / 1.5f).coerceIn(0.4f, 10f) },
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xBB0C1814),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Zoom out", tint = Color.White, modifier = Modifier.padding(6.dp).size(16.dp))
                }
                Surface(
                    onClick = { if (readyMap != null) readyMap.zoomIn() else zoomFactor = (zoomFactor * 1.5f).coerceIn(0.4f, 10f) },
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xBB0C1814),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Zoom in", tint = Color.White, modifier = Modifier.padding(6.dp).size(16.dp))
                }
                val moved = if (readyMap != null) !readyMap.following || readyMap.userZoomed else zoomFactor != 1f || panOffsetPx != Offset.Zero
                if (moved) {
                    Surface(
                        onClick = { if (readyMap != null) readyMap.recenter() else { zoomFactor = 1f; panOffsetPx = Offset.Zero } },
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xBB0C1814),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    ) {
                        Text("Reset", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                    }
                }
            }
        }
        if (onlineMap != null) OnlineMapCaption(onlineMap.status)
    }
}
