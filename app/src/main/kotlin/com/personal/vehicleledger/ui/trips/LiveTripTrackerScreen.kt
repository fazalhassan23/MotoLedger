package com.personal.vehicleledger.ui.trips

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.personal.vehicleledger.tracking.LiveTripNotification
import com.personal.vehicleledger.tracking.LiveTripSessionContext
import com.personal.vehicleledger.tracking.TrackingSessionRuntimeState
import com.personal.vehicleledger.tracking.TripTrackingService
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.DistanceUnit
import com.pvl.domain.Stop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveTripTrackerScreen(
    vm: MainViewModel,
    state: MainUiState,
    onBack: () -> Unit,
    onOpenFinishedTrip: (String) -> Unit,
) {
    val context = LocalContext.current
    val sess = state.activeSession
    val sessionVehicle = remember(sess?.vehicleId, state.vehicles, state.activeVehicle) {
        state.vehicles.firstOrNull { it.id == sess?.vehicleId } ?: state.activeVehicle
    }

    var stoppingTripId by remember { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(sess?.tripId, state.trips, stoppingTripId) {
        val targetId = stoppingTripId ?: return@LaunchedEffect
        if (sess == null && state.trips.any { it.id == targetId && it.status == "SAVED" }) {
            stoppingTripId = null
            onOpenFinishedTrip(targetId)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fine = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if ((fine || coarse) && sessionVehicle != null) {
            ContextCompat.startForegroundService(context, TripTrackingService.startIntent(context, sessionVehicle.id))
        } else {
            vm.notify("Location permission denied; manual trip entry remains available.")
        }
    }

    val tripId = sess?.tripId
    val points by remember(tripId) {
        if (tripId == null) flowOf(emptyList())
        else vm.container.db.tripDao().observePoints(tripId)
    }.collectAsState(initial = emptyList())

    val acceptedPts = remember(points) { points.filter { it.accepted == 1 } }

    val sessionCtx by produceState<LiveTripSessionContext?>(
        initialValue = null,
        tripId,
        sess?.vehicleId,
        sess?.trigger,
        state.fuels.size,
        state.latestOdoM,
    ) {
        value = if (sess != null && tripId != null) {
            val trip = vm.container.db.tripDao().getById(tripId)
            LiveTripNotification.loadSessionContext(
                db = vm.container.db,
                vehicleId = sess.vehicleId,
                tripId = tripId,
                trigger = sess.trigger,
                tripStartLocal = trip?.startLocal,
            )
        } else {
            null
        }
    }

    val rt = remember(sess?.stateJson) { LiveTripNotification.parseRuntimeState(sess?.stateJson) }
    val paused = sess?.status == "PAUSED" || sess?.status == "RECOVERABLE"
    val nowMs by produceState(initialValue = System.currentTimeMillis(), sess?.status, sess?.startedMs) {
        value = System.currentTimeMillis()
        while (sess?.status == "RECORDING") {
            delay(1_000L)
            value = System.currentTimeMillis()
        }
    }

    val distUnit = (sessionVehicle?.distanceUnitOrKm() ?: DistanceUnit.KM)
    val activeMs = if (sess != null) {
        (rt ?: TrackingSessionRuntimeState()).activeElapsedMs(
            nowMs = nowMs,
            fallbackStartedMs = sess.startedMs,
            paused = paused,
        )
    } else {
        0L
    }
    val estimates = remember(sessionCtx, rt?.distanceM, state.prefs.privacyMode) {
        val ctx = sessionCtx ?: return@remember null
        LiveTripNotification.computeEstimates(ctx, rt?.distanceM ?: 0L, state.prefs.privacyMode)
    }

    val statusLabel = sess?.status ?: "IDLE"
    val (pillBg, pillFg) = when (sess?.status) {
        "RECORDING" -> LedgerTheme.colors.economy.container to LedgerTheme.colors.economy.content
        "PAUSED", "RECOVERABLE" -> LedgerTheme.colors.fuel.container to LedgerTheme.colors.fuel.content
        else -> LedgerTheme.colors.neutral.container to LedgerTheme.colors.neutral.content
    }

    var showMapConsent by remember { mutableStateOf(false) }
    // Kept here, because the map moves to another place in the layout when the phone is turned.
    val onlineMap = rememberSaveable(tripId, saver = OnlineTripMapState.Saver) { OnlineTripMapState() }
    var trailZoom by rememberSaveable(tripId) { mutableFloatStateOf(1f) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(R.string.live_trip_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            sessionVehicle?.name ?: "No active vehicle",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    StatusPill(
                        text = if (sess != null) "$statusLabel • ${sess.trigger}" else "IDLE",
                        backgroundColor = pillBg,
                        textColor = pillFg,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
            )
        }
    ) { pad ->
        // The compact versions fit beside the map on a phone held sideways.
        val summary = @Composable { compact: Boolean ->
            PremiumCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Elapsed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            LiveTripNotification.formatDuration(activeMs),
                            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Distance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            formatDistance(rt?.distanceM ?: 0L, distUnit),
                            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("Speed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val speedLabel = when {
                            sess == null -> "--"
                            paused -> "Paused"
                            rt?.currentSpeedMps != null -> LiveTripNotification.formatSpeed(rt.currentSpeedMps, distUnit)
                            else -> "0 ${if (distUnit == DistanceUnit.MI) "mph" else "km/h"}"
                        }
                        Text(
                            speedLabel,
                            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (sess?.status == "RECORDING") LedgerTheme.colors.economy.content else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        val map = @Composable { modifier: Modifier ->
            LiveTelemetryMapCard(
                acceptedPoints = acceptedPts,
                stations = state.stations,
                distUnit = distUnit,
                paused = paused,
                lastAccuracyM = rt?.lastAccuracyM,
                privacyMode = state.prefs.privacyMode,
                onlineMap = onlineMap.takeIf { state.prefs.openFreeMapOptIn },
                trailZoom = trailZoom,
                onTrailZoomChange = { trailZoom = it },
                onToggleOnlineMap = {
                    if (state.prefs.openFreeMapOptIn) {
                        vm.updatePrefs { it.copy(openFreeMapOptIn = false) }
                    } else {
                        showMapConsent = true
                    }
                },
                modifier = modifier,
            )
        }
        val controls = @Composable { compact: Boolean ->
            if (sess == null) {
                PrimaryButton(
                    onClick = {
                        if (sessionVehicle == null) {
                            vm.notify("Add a vehicle in Garage before recording trips.")
                            return@PrimaryButton
                        }
                        val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (hasLoc) {
                            ContextCompat.startForegroundService(context, TripTrackingService.startIntent(context, sessionVehicle.id))
                        } else {
                            val perms = buildList {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            permissionLauncher.launch(perms.toTypedArray())
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.trips_start_gps), fontWeight = FontWeight.SemiBold)
                }
            } else {
                val pauseOrResume = @Composable { modifier: Modifier ->
                    if (sess.status == "RECORDING") {
                        SecondaryButton(
                            onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE)) },
                            modifier = modifier,
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause")
                        }
                    } else {
                        PrimaryButton(
                            onClick = { ContextCompat.startForegroundService(context, Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME)) },
                            modifier = modifier,
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Resume")
                        }
                    }
                }
                val stopAndSave = @Composable { modifier: Modifier ->
                    PrimaryButton(
                        onClick = {
                            stoppingTripId = sess.tripId
                            context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP))
                        },
                        modifier = modifier,
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop & Save")
                    }
                }
                val discard = @Composable {
                    IconButton(
                        onClick = { showDiscardConfirm = true },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Discard trip", tint = MaterialTheme.colorScheme.error)
                    }
                }
                if (compact) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        stopAndSave(Modifier.fillMaxWidth())
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            pauseOrResume(Modifier.weight(1f))
                            discard()
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        pauseOrResume(Modifier.weight(1f))
                        stopAndSave(Modifier.weight(1.1f))
                        discard()
                    }
                }
            }
        }
        val details = @Composable { compact: Boolean ->
            val unavailable = stringResource(R.string.status_unavailable)
            StatPair(stacked = compact) { tile ->
                LiveStatTile(
                    title = "Speed (Avg / Max)",
                    value = if (rt?.movingAvgSpeedMps != null) LiveTripNotification.formatSpeed(rt.movingAvgSpeedMps, distUnit) else unavailable,
                    subtitle = rt?.maxSpeedMps?.let { "Max ${LiveTripNotification.formatSpeed(it, distUnit)}" } ?: "Waiting for motion",
                    icon = Icons.Default.Speed,
                    iconBg = LedgerTheme.colors.odometer.container,
                    iconFg = LedgerTheme.colors.odometer.content,
                    modifier = tile,
                )
                LiveStatTile(
                    title = "Moving & Stops",
                    value = if ((rt?.movingMs ?: 0L) > 0L) LiveTripNotification.formatDuration(rt!!.movingMs) else "00:00",
                    subtitle = "${rt?.stopsCount ?: 0} dwell stop(s)",
                    icon = Icons.Default.Timer,
                    iconBg = LedgerTheme.colors.neutral.container,
                    iconFg = LedgerTheme.colors.neutral.content,
                    modifier = tile,
                )
            }

            StatPair(stacked = compact) { tile ->
                LiveStatTile(
                    title = "Est. Fuel Used",
                    value = estimates?.fuelText ?: unavailable,
                    subtitle = if (sessionCtx?.weightedEconomy == null) "Needs 2 full fills" else "Based on weighted avg",
                    icon = Icons.Default.LocalGasStation,
                    iconBg = LedgerTheme.colors.fuel.container,
                    iconFg = LedgerTheme.colors.fuel.content,
                    modifier = tile,
                )
                LiveStatTile(
                    title = "Est. Trip Cost",
                    value = estimates?.costText ?: unavailable,
                    subtitle = if (estimates?.costText != null) "Estimate only" else "Needs economy & price",
                    icon = Icons.Default.AccountBalanceWallet,
                    iconBg = LedgerTheme.colors.expense.container,
                    iconFg = LedgerTheme.colors.expense.content,
                    modifier = tile,
                )
            }

            StatPair(stacked = compact) { tile ->
                LiveStatTile(
                    title = "Projected Odometer",
                    value = estimates?.projectedOdoM?.let { formatDistance(it, distUnit) } ?: unavailable,
                    subtitle = sessionCtx?.baseOdoM?.let { "Base ${formatDistance(it, distUnit)}" } ?: "No baseline odometer",
                    icon = Icons.Default.Pin,
                    iconBg = LedgerTheme.colors.economy.container,
                    iconFg = LedgerTheme.colors.economy.content,
                    modifier = tile,
                )
                val lastAlt = acceptedPts.lastOrNull()?.altitudeM
                LiveStatTile(
                    title = "Category & Signal",
                    value = sessionCtx?.matchedCategoryName ?: "Unclassified",
                    subtitle = "${acceptedPts.size}/${points.size} pts" + (lastAlt?.let { " • Alt ${it.roundToInt()} m" } ?: ""),
                    icon = Icons.Default.Sensors,
                    iconBg = LedgerTheme.colors.neutral.container,
                    iconFg = LedgerTheme.colors.neutral.content,
                    modifier = tile,
                )
            }

            val speedUnitLabel = if (distUnit == DistanceUnit.MI) "mph" else "km/h"
            val speedFactor = if (distUnit == DistanceUnit.MI) 2.23693629 else 3.6
            val speedPts = remember(acceptedPts, speedFactor) {
                acceptedPts.mapIndexedNotNull { idx, p ->
                    p.speedMps?.let { ChartPoint("#${idx + 1}", it * speedFactor) }
                }.takeLast(40)
            }
            if (speedPts.size >= 2) {
                ChartWithTableToggle("Live Speed Profile", speedUnitLabel, speedPts)
            }
        }

        BoxWithConstraints(modifier = Modifier.padding(pad).fillMaxSize()) {
            // Dragging on the map moves the map, so the controls must never be reachable only by scrolling past it.
            if (maxHeight < 480.dp && maxWidth >= 560.dp) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    map(Modifier.weight(1.2f).fillMaxHeight().padding(bottom = 12.dp))
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        controls(true)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            summary(true)
                            details(true)
                        }
                    }
                }
            } else {
                val mapHeight = minOf(LIVE_MAP_HEIGHT, maxHeight * 0.6f)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    summary(false)
                    map(Modifier.fillMaxWidth().height(mapHeight))
                    controls(false)
                    details(false)
                }
            }
        }
    }

    if (showMapConsent) {
        OnlineMapConsentDialog(
            onAgree = {
                showMapConsent = false
                vm.updatePrefs { it.copy(openFreeMapOptIn = true) }
            },
            onDismiss = { showMapConsent = false },
        )
    }

    if (showDiscardConfirm) {
        ConfirmDialog(
            title = "Discard active trip?",
            body = "All recorded GPS points for this session will be deleted and cannot be recovered.",
            confirmText = "Discard",
            destructive = true,
            onConfirm = {
                showDiscardConfirm = false
                stoppingTripId = null
                context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_DISCARD))
                onBack()
            },
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

/** Two tiles beside each other, or below each other where there is no room. */
@Composable
private fun StatPair(stacked: Boolean, tiles: @Composable (Modifier) -> Unit) {
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { tiles(Modifier.fillMaxWidth()) }
    } else {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun LiveStatTile(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    iconBg: Color,
    iconFg: Color,
    modifier: Modifier = Modifier,
) {
    PremiumCard(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconSquircle(icon, iconBg, iconFg, size = 28.dp, iconSize = 15.dp, cornerRadius = 8.dp)
            }
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
