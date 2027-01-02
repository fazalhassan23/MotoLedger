package com.personal.vehicleledger.ui.trips

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.R
import com.personal.vehicleledger.tracking.LiveTripNotification
import com.personal.vehicleledger.tracking.TrackingSessionRuntimeState
import com.personal.vehicleledger.tracking.TripTrackingService
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.ScreenHeader
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.VehicleSwitcherBar
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatDayTime
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.components.humanizeStatus
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.DistanceUnit
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.RoundingMode
import kotlin.math.roundToInt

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
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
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
