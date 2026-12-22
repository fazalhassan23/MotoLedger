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
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DateTimeSelectorRow
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.VehicleSwitcherBar
import com.personal.vehicleledger.ui.components.formatDistance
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
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun TripsScreen(
    vm: MainViewModel,
    state: MainUiState,
    onOpenTrip: (String) -> Unit,
    onOpenLiveTracker: () -> Unit = {},
) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var showManualDialog by remember { mutableStateOf(false) }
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
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            EmptyStateCard("No Active Vehicle", "Add a vehicle in Garage before recording trips.")
        }
        return
    }

    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val catById = remember(state.tripCategories) { state.tripCategories.associateBy { it.id } }
    var tripLimit by remember(active.id) { mutableIntStateOf(100) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.nav_trips),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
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
                    IconSquircle(Icons.Default.GpsFixed, PvlBrandColors.FuelPeachBg, PvlBrandColors.FuelPeachFg, size = 34.dp, iconSize = 18.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.trips_recorder_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Background-safe GPS tracking with Bluetooth auto-start.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { showAutomationDialog = true }) { Text("Auto-Trip Rules") }
                }
                val sess = state.activeSession
                if (sess == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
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
                            shape = RoundedCornerShape(13.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.trips_start_gps))
                        }
                        OutlinedButton(
                            onClick = { showManualDialog = true },
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier.weight(1f).height(44.dp),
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            text = "${sess.status} • ${sess.trigger}",
                            backgroundColor = if (sess.status == "RECORDING") PvlBrandColors.EconGreenBg else PvlBrandColors.ServiceStoneBg,
                            textColor = if (sess.status == "RECORDING") PvlBrandColors.EconGreenFg else PvlBrandColors.ServiceStoneFg,
                        )
                        Text(
                            text = listOfNotNull(elapsedText, liveDistText, speedText).joinToString(" • "),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (sess.status == "RECORDING") {
                            OutlinedButton(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE)) }) { Text("Pause") }
                        } else {
                            Button(onClick = { ContextCompat.startForegroundService(context, Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME)) }) { Text("Resume") }
                        }
                        Button(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP)) }) { Text("Stop & Save") }
                        TextButton(onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_DISCARD)) }) { Text("Discard") }
                    }
                    OutlinedButton(
                        onClick = onOpenLiveTracker,
                        shape = RoundedCornerShape(12.dp),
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
            "${state.trips.size} trip(s) • Total: ${formatDistance(totalDistM, distUnit)}",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.trips.isEmpty()) {
            EmptyStateCard("No Trips Yet", "Start a live GPS recording or log a manual trip offline.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(state.trips.take(tripLimit), key = { it.id }) { t ->
                    val cat = t.categoryId?.let { catById[it]?.name } ?: "Unclassified"
                    PremiumCard(onClick = { onOpenTrip(t.id) }) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconSquircle(
                                icon = Icons.Default.Route,
                                backgroundColor = PvlBrandColors.EconGreenBg,
                                iconTint = PvlBrandColors.EconGreenFg,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(t.startLocal.take(16).replace('T', ' '), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    StatusPill(
                                        text = "$cat • ${t.source}",
                                        backgroundColor = PvlBrandColors.ServiceStoneBg,
                                        textColor = PvlBrandColors.ServiceStoneFg,
                                    )
                                }
                                Text(
                                    listOfNotNull(t.startLabel, t.endLabel).joinToString(" → ").ifBlank { "Trip ${t.id.take(6)}" },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                        OutlinedButton(onClick = { tripLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
                            Text("${stringResource(R.string.logs_load_more)} (${state.trips.size - tripLimit})")
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        ManualTripDialog(
            distUnit = distUnit,
            currency = active.currency,
            categories = state.tripCategories,
            initialDateTime = LocalDateTime.now(ZoneId.of(active.timezone)),
            onSave = { startDt, distM, durMs, startL, endL, catId, rate, notes ->
                vm.saveManualTrip(active.id, startDt, distM, durMs, startL, endL, catId, rate, notes)
                showManualDialog = false
            },
            onDismiss = { showManualDialog = false },
        )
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Auto-Trip Automation") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Bluetooth (${state.bluetoothBindings.size})") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Work Hours (${schedules.size})") })
                }
                if (tab == 0) {
                    Text("Bind a vehicle Bluetooth device to auto-start & stop GPS trip tracking.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!btGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        OutlinedButton(onClick = { btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }, modifier = Modifier.fillMaxWidth()) {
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
                    Button(
                        onClick = {
                            vm.saveBluetoothBinding(vehicleId, btAddress, btLabel, disconnectPolicy)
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
                    Button(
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
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun ManualTripDialog(
    distUnit: DistanceUnit,
    currency: String,
    categories: List<com.personal.vehicleledger.data.db.TripCategoryEntity>,
    initialDateTime: LocalDateTime,
    onSave: (LocalDateTime, Long, Long?, String?, String?, String?, java.math.BigDecimal?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var startDateTime by remember(initialDateTime) { mutableStateOf(initialDateTime) }
    var distText by remember { mutableStateOf("") }
    var minsText by remember { mutableStateOf("") }
    var startLabel by remember { mutableStateOf("") }
    var endLabel by remember { mutableStateOf("") }
    var rateText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var catId by remember { mutableStateOf(categories.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Manual Trip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                DateTimeSelectorRow(dateTime = startDateTime, onDateTimeChange = { startDateTime = it })
                OutlinedTextField(value = distText, onValueChange = { distText = it }, label = { Text("Distance (${distUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(value = minsText, onValueChange = { minsText = it }, label = { Text("Duration (minutes, optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(value = startLabel, onValueChange = { startLabel = it }, label = { Text("Origin label") })
                OutlinedTextField(value = endLabel, onValueChange = { endLabel = it }, label = { Text("Destination label") })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c ->
                        FilterChip(selected = catId == c.id, onClick = { catId = c.id }, label = { Text(c.name) })
                    }
                }
                OutlinedTextField(value = rateText, onValueChange = { rateText = it }, label = { Text("Cost rate ($currency/${distUnit.label}, optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") })
            }
        },
        confirmButton = {
            Button(onClick = {
                val d = distText.toDecimalOrNull() ?: return@Button
                if (d.signum() <= 0) return@Button
                val m = distUnit.toMetres(d)
                val dur = minsText.toLongOrNull()?.let { it * 60_000L }
                onSave(startDateTime, m, dur, startLabel, endLabel, catId, rateText.toDecimalOrNull(), notes)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    vm: MainViewModel,
    state: MainUiState,
    tripId: String,
    onBack: () -> Unit,
) {
    val trip = state.trips.firstOrNull { it.id == tripId }
    val active = state.activeVehicle
    val context = LocalContext.current
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val points by vm.container.db.tripDao().observePoints(tripId).collectAsState(initial = emptyList())
    val stops by vm.container.db.tripDao().observeStops(tripId).collectAsState(initial = emptyList())
    var scrubberPos by remember { mutableFloatStateOf(0f) }
    var showEditTrip by remember { mutableStateOf(false) }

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
            TopAppBar(
                title = { Text("Trip Detail") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { showEditTrip = true }) { Icon(Icons.Default.Edit, contentDescription = "Edit trip") }
                    IconButton(onClick = {
                        val gpxPts = acceptedPts.map {
                            GpxPoint(it.segmentNo, it.latitude, it.longitude, it.altitudeM, Instant.ofEpochMilli(it.capturedMs))
                        }
                        val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "trip_${trip.id.take(8)}.gpx", "application/gpx+xml") { out ->
                            SelectiveExporter.exportGpx(trip.startLabel ?: trip.startLocal, gpxPts, out)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share GPX"))
                    }) { Icon(Icons.Default.Share, contentDescription = "Export GPX") }
                },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${trip.startLocal.take(16).replace('T', ' ')} • ${trip.source} (${com.personal.vehicleledger.ui.components.humanizeStatus(trip.status)})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    TextButton(onClick = {
                        if (state.prefs.onlineMapTilesOptIn) {
                            vm.updatePrefs { it.copy(onlineMapTilesOptIn = false) }
                        } else {
                            showMapConsent = true
                        }
                    }) {
                        Text(if (state.prefs.onlineMapTilesOptIn) "Online Map: ON" else "Offline Trail")
                    }
                }
                RouteCanvas(
                    points = acceptedPts,
                    stops = stops,
                    highlightIndex = selectedIdx,
                    distUnit = distUnit,
                    onlineMapOptIn = state.prefs.onlineMapTilesOptIn,
                )
                if (showMapConsent) {
                    ConfirmDialog(
                        title = "Enable Online Map Tiles?",
                        body = "Loading OpenStreetMap map tiles sends your approximate trip coordinates to OpenStreetMap tile servers. Keep off to use the 100% offline trail.",
                        confirmText = "Enable Map Tiles",
                        onConfirm = {
                            showMapConsent = false
                            vm.updatePrefs { it.copy(onlineMapTilesOptIn = true) }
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

                val speedPts = acceptedPts.mapIndexedNotNull { i, p -> p.speedMps?.let { ChartPoint("#$i", it * speedFactor) } }
                ChartWithTableToggle("Speed Profile", speedUnitLabel, speedPts)

                val altPts = acceptedPts.mapIndexedNotNull { i, p -> p.altitudeM?.let { ChartPoint("#$i", it) } }
                ChartWithTableToggle("Altitude Profile", "m", altPts)
            }

            if (trip.odoId == null && (trip.distanceM ?: 0L) > 0) {
                Button(onClick = { vm.approveTripOdo(trip.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Propose & Apply Odometer Update (+${formatDistance(trip.distanceM!!, distUnit)})")
                }
            } else if (trip.odoId != null) {
                Text("Odometer observation recorded from this trip.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            OutlinedButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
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

    if (showEditTrip) {
        var editDateTime by remember(trip) {
            mutableStateOf(runCatching { LocalDateTime.parse(trip.startLocal) }.getOrDefault(LocalDateTime.now()))
        }
        var distText by remember(trip) {
            mutableStateOf(trip.distanceM?.let { distUnit.fromMetres(it).setScale(2, RoundingMode.HALF_EVEN).plain() } ?: "")
        }
        var minsText by remember(trip) { mutableStateOf(trip.activeDurationMs?.let { (it / 60_000L).toString() } ?: "") }
        var startLabel by remember(trip) { mutableStateOf(trip.startLabel ?: "") }
        var endLabel by remember(trip) { mutableStateOf(trip.endLabel ?: "") }
        var catId by remember(trip) { mutableStateOf(trip.categoryId) }
        var rateText by remember(trip) { mutableStateOf(trip.rateDecimal ?: "") }
        var notes by remember(trip) { mutableStateOf(trip.notes ?: "") }
        AlertDialog(
            onDismissRequest = { showEditTrip = false },
            title = { Text("Edit Trip") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    DateTimeSelectorRow(dateTime = editDateTime, onDateTimeChange = { editDateTime = it })
                    OutlinedTextField(value = distText, onValueChange = { distText = it }, label = { Text("Distance (${distUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = minsText, onValueChange = { minsText = it }, label = { Text("Duration (minutes)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = startLabel, onValueChange = { startLabel = it }, label = { Text("Origin label") })
                    OutlinedTextField(value = endLabel, onValueChange = { endLabel = it }, label = { Text("Destination label") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.tripCategories.forEach { c ->
                            FilterChip(selected = catId == c.id, onClick = { catId = c.id }, label = { Text(c.name) })
                        }
                    }
                    OutlinedTextField(value = rateText, onValueChange = { rateText = it }, label = { Text("Cost rate (${active.currency}/${distUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val m = distText.toDecimalOrNull()?.takeIf { it.signum() >= 0 }?.let { distUnit.toMetres(it) } ?: trip.distanceM
                    val dur = minsText.toLongOrNull()?.let { it * 60_000L }
                    vm.updateTrip(trip, editDateTime, m, dur, startLabel, endLabel, catId, rateText.toDecimalOrNull(), notes)
                    showEditTrip = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditTrip = false }) { Text("Cancel") } },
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
    var zoomFactor by remember(points) { mutableFloatStateOf(1f) }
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
    val (scaleWidthPx, scaleLabel) = remember(metresPerPx, maxScaleBarPx, distUnit) {
        LiveTrackerMapMath.computeNiceScaleBar(metresPerPx, maxScaleBarPx, distUnit)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(PvlBrandColors.TelemetrySurface)
            .pointerInput(points) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (zoom != 1f) zoomFactor = (zoomFactor * zoom).coerceIn(0.4f, 10f)
                    if (pan != Offset.Zero) panOffsetPx += pan
                }
            }
    ) {
        if (onlineMapOptIn) {
            OpenStreetMapTrailBackground(
                points = points,
                modifier = Modifier.matchParentSize(),
            )
        }
        Canvas(modifier = Modifier.fillMaxSize().padding(18.dp)) {
            val w = size.width
            val h = size.height
            val cx = w / 2f + panOffsetPx.x
            val cy = h / 2f + panOffsetPx.y
            val pxPerMetre = (1.0 / metresPerPx).toFloat()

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

            fun toOffset(lat: Double, lon: Double): Offset {
                val e = (LiveTrackerMapMath.eastM(lon, refLat, refLon) - midE).toFloat()
                val n = (LiveTrackerMapMath.northM(lat, refLat) - midN).toFloat()
                return Offset(cx + e * pxPerMetre, cy - n * pxPerMetre)
            }

            val grouped = points.groupBy { it.segmentNo }
            grouped.values.forEach { segPts ->
                if (segPts.size >= 2) {
                    val path = Path()
                    segPts.forEachIndexed { i, p ->
                        val o = toOffset(p.latitude, p.longitude)
                        if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                    }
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
            }
            points.firstOrNull()?.let { startPt ->
                drawCircle(color = PvlBrandColors.TelemetryStartPin, radius = 8f, center = toOffset(startPt.latitude, startPt.longitude))
            }
            points.lastOrNull()?.let { endPt ->
                drawCircle(color = PvlBrandColors.TelemetryEndPin, radius = 8f, center = toOffset(endPt.latitude, endPt.longitude))
            }
            stops.forEach { stop ->
                if (stop.latitude != null && stop.longitude != null) {
                    drawCircle(color = Color(0xFFF59E0B), radius = 9f, center = toOffset(stop.latitude, stop.longitude))
                }
            }
            points.getOrNull(highlightIndex)?.let { hp ->
                val center = toOffset(hp.latitude, hp.longitude)
                drawCircle(color = PvlBrandColors.TelemetryEndPin, radius = 12f, center = center)
                drawCircle(color = PvlBrandColors.TelemetryRouteStroke, radius = 7f, center = center)
            }
        }

        if (scaleWidthPx > 0f) {
            val barDp = with(density) { scaleWidthPx.toDp() }
            Column(
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(scaleLabel, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
                Box(modifier = Modifier.width(barDp).height(3.dp).background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(2.dp)))
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = { zoomFactor = (zoomFactor / 1.5f).coerceIn(0.4f, 10f) },
                shape = RoundedCornerShape(8.dp),
                color = Color(0xBB0C1814),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Zoom out", tint = Color.White, modifier = Modifier.padding(6.dp).size(16.dp))
            }
            Surface(
                onClick = { zoomFactor = (zoomFactor * 1.5f).coerceIn(0.4f, 10f) },
                shape = RoundedCornerShape(8.dp),
                color = Color(0xBB0C1814),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Icon(Icons.Default.Add, contentDescription = "Zoom in", tint = Color.White, modifier = Modifier.padding(6.dp).size(16.dp))
            }
            if (zoomFactor != 1f || panOffsetPx != Offset.Zero) {
                Surface(
                    onClick = { zoomFactor = 1f; panOffsetPx = Offset.Zero },
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xBB0C1814),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    Text("Reset", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                }
            }
        }
    }
}
