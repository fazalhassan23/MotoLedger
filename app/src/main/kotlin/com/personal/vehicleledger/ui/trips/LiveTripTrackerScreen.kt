package com.personal.vehicleledger.ui.trips

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.StationEntity
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.tracking.LiveTripNotification
import com.personal.vehicleledger.tracking.LiveTripSessionContext
import com.personal.vehicleledger.tracking.TrackingSessionRuntimeState
import com.personal.vehicleledger.tracking.TripTrackingService
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.DistanceUnit
import com.pvl.domain.Geo
import com.pvl.domain.GeoPoint
import com.pvl.domain.GpsSample
import com.pvl.domain.Stop
import com.pvl.domain.TripMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

internal object LiveTrackerMapMath {
    private const val EARTH_RADIUS_M = 6_371_008.8
    private const val METRES_PER_MILE = 1609.344
    private const val METRES_PER_FOOT = 0.3048

    fun eastM(lon: Double, refLat: Double, refLon: Double): Double =
        Math.toRadians(lon - refLon) * cos(Math.toRadians(refLat)) * EARTH_RADIUS_M

    fun northM(lat: Double, refLat: Double): Double =
        Math.toRadians(lat - refLat) * EARTH_RADIUS_M

    fun bearingDegrees(a: GeoPoint, b: GeoPoint): Float? {
        if (Geo.haversine(a, b) < 2.0) return null
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x))
        return (((deg % 360.0) + 360.0) % 360.0).toFloat()
    }

    fun computeNiceScaleBar(
        metresPerPx: Double,
        maxBarPx: Float,
        unit: DistanceUnit,
    ): Pair<Float, String> {
        if (!metresPerPx.isFinite() || metresPerPx <= 0.0 || maxBarPx <= 0f) {
            return 0f to ""
        }
        val maxMetres = metresPerPx * maxBarPx
        val candidates: List<Pair<Double, String>> = when (unit) {
            DistanceUnit.KM -> listOf(
                10.0 to "10 m",
                20.0 to "20 m",
                50.0 to "50 m",
                100.0 to "100 m",
                200.0 to "200 m",
                500.0 to "500 m",
                1_000.0 to "1 km",
                2_000.0 to "2 km",
                5_000.0 to "5 km",
                10_000.0 to "10 km",
                20_000.0 to "20 km",
                50_000.0 to "50 km",
            )
            DistanceUnit.MI -> listOf(
                100.0 * METRES_PER_FOOT to "100 ft",
                250.0 * METRES_PER_FOOT to "250 ft",
                500.0 * METRES_PER_FOOT to "500 ft",
                0.25 * METRES_PER_MILE to "0.25 mi",
                0.5 * METRES_PER_MILE to "0.5 mi",
                1.0 * METRES_PER_MILE to "1 mi",
                2.0 * METRES_PER_MILE to "2 mi",
                5.0 * METRES_PER_MILE to "5 mi",
                10.0 * METRES_PER_MILE to "10 mi",
            )
        }
        val chosen = candidates.lastOrNull { it.first <= maxMetres } ?: candidates.first()
        val widthPx = (chosen.first / metresPerPx).toFloat().coerceIn(24f, maxBarPx)
        return widthPx to chosen.second
    }
}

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
        if (tripId == null) kotlinx.coroutines.flow.flowOf(emptyList())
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

    val distUnit = runCatching { DistanceUnit.valueOf(sessionVehicle?.distanceUnit ?: "KM") }.getOrDefault(DistanceUnit.KM)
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
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Hero Telemetry Strip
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
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Distance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            formatDistance(rt?.distanceM ?: 0L, distUnit),
                            style = MaterialTheme.typography.headlineSmall,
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
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (sess?.status == "RECORDING") LedgerTheme.colors.economy.content else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // 2. Interactive Offline Telemetry & Radar Map
            var showMapConsent by remember { mutableStateOf(false) }
            LiveTelemetryMapCard(
                acceptedPoints = acceptedPts,
                stations = state.stations,
                distUnit = distUnit,
                paused = paused,
                lastAccuracyM = rt?.lastAccuracyM,
                privacyMode = state.prefs.privacyMode,
                onlineMapOptIn = state.prefs.onlineMapTilesOptIn,
                onToggleOnlineMap = {
                    if (state.prefs.onlineMapTilesOptIn) {
                        vm.updatePrefs { it.copy(onlineMapTilesOptIn = false) }
                    } else {
                        showMapConsent = true
                    }
                },
            )
            if (showMapConsent) {
                ConfirmDialog(
                    title = "Enable Online Map Tiles?",
                    body = "Loading OpenStreetMap map tiles sends your approximate trip coordinates to OpenStreetMap tile servers. Keep off to use the 100% offline telemetry trail.",
                    confirmText = "Enable Map Tiles",
                    onConfirm = {
                        showMapConsent = false
                        vm.updatePrefs { it.copy(onlineMapTilesOptIn = true) }
                    },
                    onDismiss = { showMapConsent = false },
                )
            }

            // 3. Primary Session Controls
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (sess.status == "RECORDING") {
                        SecondaryButton(
                            onClick = { context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE)) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause")
                        }
                    } else {
                        PrimaryButton(
                            onClick = { ContextCompat.startForegroundService(context, Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME)) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Resume")
                        }
                    }

                    PrimaryButton(
                        onClick = {
                            stoppingTripId = sess.tripId
                            context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP))
                        },
                        modifier = Modifier.weight(1.1f),
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop & Save")
                    }

                    IconButton(
                        onClick = { showDiscardConfirm = true },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Discard trip", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // 4. 2x3 Live Stats & Ledger Estimates Bento Grid
            val unavailable = stringResource(R.string.status_unavailable)
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveStatTile(
                    title = "Speed (Avg / Max)",
                    value = if (rt?.movingAvgSpeedMps != null) LiveTripNotification.formatSpeed(rt.movingAvgSpeedMps, distUnit) else unavailable,
                    subtitle = rt?.maxSpeedMps?.let { "Max ${LiveTripNotification.formatSpeed(it, distUnit)}" } ?: "Waiting for motion",
                    icon = Icons.Default.Speed,
                    iconBg = LedgerTheme.colors.odometer.container,
                    iconFg = LedgerTheme.colors.odometer.content,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                LiveStatTile(
                    title = "Moving & Stops",
                    value = if ((rt?.movingMs ?: 0L) > 0L) LiveTripNotification.formatDuration(rt!!.movingMs) else "00:00",
                    subtitle = "${rt?.stopsCount ?: 0} dwell stop(s)",
                    icon = Icons.Default.Timer,
                    iconBg = LedgerTheme.colors.neutral.container,
                    iconFg = LedgerTheme.colors.neutral.content,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }

            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveStatTile(
                    title = "Est. Fuel Used",
                    value = estimates?.fuelText ?: unavailable,
                    subtitle = if (sessionCtx?.weightedEconomy == null) "Needs 2 full fills" else "Based on weighted avg",
                    icon = Icons.Default.LocalGasStation,
                    iconBg = LedgerTheme.colors.fuel.container,
                    iconFg = LedgerTheme.colors.fuel.content,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                LiveStatTile(
                    title = "Est. Trip Cost",
                    value = estimates?.costText ?: unavailable,
                    subtitle = if (estimates?.costText != null) "Estimate only" else "Needs economy & price",
                    icon = Icons.Default.AccountBalanceWallet,
                    iconBg = LedgerTheme.colors.expense.container,
                    iconFg = LedgerTheme.colors.expense.content,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }

            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveStatTile(
                    title = "Projected Odometer",
                    value = estimates?.projectedOdoM?.let { formatDistance(it, distUnit) } ?: unavailable,
                    subtitle = sessionCtx?.baseOdoM?.let { "Base ${formatDistance(it, distUnit)}" } ?: "No baseline odometer",
                    icon = Icons.Default.Pin,
                    iconBg = LedgerTheme.colors.economy.container,
                    iconFg = LedgerTheme.colors.economy.content,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                val lastAlt = acceptedPts.lastOrNull()?.altitudeM
                LiveStatTile(
                    title = "Category & Signal",
                    value = sessionCtx?.matchedCategoryName ?: "Unclassified",
                    subtitle = "${acceptedPts.size}/${points.size} pts" + (lastAlt?.let { " • Alt ${it.roundToInt()} m" } ?: ""),
                    icon = Icons.Default.Sensors,
                    iconBg = LedgerTheme.colors.neutral.container,
                    iconFg = LedgerTheme.colors.neutral.content,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }

            // 5. Live Speed Profile Sparkline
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

@Composable
private fun LiveStatTile(
    title: String,
    value: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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

@Composable
private fun LiveTelemetryMapCard(
    acceptedPoints: List<TripPointEntity>,
    stations: List<StationEntity>,
    distUnit: DistanceUnit,
    paused: Boolean,
    lastAccuracyM: Float?,
    privacyMode: Boolean,
    onlineMapOptIn: Boolean = false,
    onToggleOnlineMap: () -> Unit = {},
) {
    var zoomFactor by remember { mutableFloatStateOf(1f) }
    var panOffsetPx by remember { mutableStateOf(Offset.Zero) }
    var followMode by remember { mutableStateOf(true) }
    var showStations by remember { mutableStateOf(false) }

    // Looks through the whole trip again for every GPS point, so it stays off the main thread.
    val stops by produceState(emptyList<Stop>(), acceptedPoints) {
        value = if (acceptedPoints.size < 2) emptyList() else withContext(Dispatchers.Default) {
            TripMath.stops(
                acceptedPoints.map {
                    GpsSample(
                        epochMs = it.capturedMs,
                        elapsedMs = (it.elapsedNanos ?: (it.capturedMs * 1_000_000L)) / 1_000_000L,
                        lat = it.latitude,
                        lon = it.longitude,
                        accuracyM = it.accuracyM,
                        speedMps = it.speedMps,
                        altitudeM = it.altitudeM,
                        segment = it.segmentNo,
                    )
                }
            )
        }
    }

    val latestPt = acceptedPoints.lastOrNull()
    val prevPt = if (acceptedPoints.size >= 2) acceptedPoints[acceptedPoints.size - 2] else null
    val headingDeg = remember(prevPt, latestPt) {
        if (prevPt != null && latestPt != null) {
            LiveTrackerMapMath.bearingDegrees(
                GeoPoint(prevPt.latitude, prevPt.longitude),
                GeoPoint(latestPt.latitude, latestPt.longitude),
            )
        } else null
    }

    // Compute metresPerPx based on trail span & zoomFactor
    val refLat = latestPt?.latitude ?: 23.8103
    val refLon = latestPt?.longitude ?: 90.4125
    val trailSpanM = remember(acceptedPoints, refLat, refLon) {
        if (acceptedPoints.size < 2) {
            300.0
        } else {
            val easts = acceptedPoints.map { LiveTrackerMapMath.eastM(it.longitude, refLat, refLon) }
            val norths = acceptedPoints.map { LiveTrackerMapMath.northM(it.latitude, refLat) }
            val spanE = (easts.max() - easts.min())
            val spanN = (norths.max() - norths.min())
            max(300.0, max(spanE, spanN) * 1.35)
        }
    }

    val density = LocalDensity.current
    val maxScaleBarPx = with(density) { 96.dp.toPx() }
    val estimatedCanvasPx = with(density) { 260.dp.toPx() }.coerceAtLeast(1f)
    val metresPerPx = (trailSpanM / estimatedCanvasPx) / zoomFactor
    val (scaleWidthPx, scaleLabel) = remember(metresPerPx, maxScaleBarPx, distUnit) {
        LiveTrackerMapMath.computeNiceScaleBar(metresPerPx, maxScaleBarPx, distUnit)
    }

    val signalLabel = when {
        paused -> "Paused"
        acceptedPoints.isEmpty() -> "Waiting for GPS lock…"
        lastAccuracyM != null && lastAccuracyM <= 15f -> "GPS ±${lastAccuracyM.roundToInt()} m • Good"
        lastAccuracyM != null -> "GPS ±${lastAccuracyM.roundToInt()} m • Fair"
        else -> "GPS Active"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(PvlBrandColors.TelemetrySurface)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    if (zoom != 1f) {
                        zoomFactor = (zoomFactor * zoom).coerceIn(0.35f, 12f)
                    }
                    if (pan != Offset.Zero) {
                        followMode = false
                        panOffsetPx += pan
                    }
                }
            }
    ) {
        if (onlineMapOptIn) {
            OpenStreetMapTrailBackground(
                points = acceptedPoints,
                modifier = Modifier.matchParentSize(),
            )
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f + if (followMode) 0f else panOffsetPx.x
            val cy = h / 2f + if (followMode) 0f else panOffsetPx.y
            val pxPerMetre = (1.0 / metresPerPx).toFloat()

            // Subtle telemetry grid
            val gridStep = 32.dp.toPx()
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

            // Radar range rings around beacon center
            val centerPt = Offset(cx, cy)
            listOf(0.22f, 0.42f, 0.62f).forEach { frac ->
                drawCircle(
                    color = Color.White.copy(alpha = 0.06f),
                    radius = minOf(w, h) * frac,
                    center = centerPt,
                    style = Stroke(width = 1.5f),
                )
            }

            fun toScreen(lat: Double, lon: Double): Offset {
                val e = LiveTrackerMapMath.eastM(lon, refLat, refLon).toFloat()
                val n = LiveTrackerMapMath.northM(lat, refLat).toFloat()
                return Offset(cx + e * pxPerMetre, cy - n * pxPerMetre)
            }

            // Saved fuel stations layer
            if (showStations) {
                stations.forEach { st ->
                    val sLat = st.latitude
                    val sLon = st.longitude
                    if (sLat != null && sLon != null) {
                        val pos = toScreen(sLat, sLon)
                        if (pos.x in -20f..(w + 20f) && pos.y in -20f..(h + 20f)) {
                            drawCircle(color = PvlBrandColors.TelemetryStartPin.copy(alpha = 0.25f), radius = 12f, center = pos)
                            drawCircle(color = PvlBrandColors.TelemetryStartPin, radius = 5.5f, center = pos)
                        }
                    }
                }
            }

            // Recorded trail grouped by segmentNo
            if (acceptedPoints.size >= 2) {
                acceptedPoints.groupBy { it.segmentNo }.values.forEach { segPts ->
                    if (segPts.size >= 2) {
                        val path = Path()
                        segPts.forEachIndexed { idx, p ->
                            val o = toScreen(p.latitude, p.longitude)
                            if (idx == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                        }
                        drawPath(
                            path,
                            color = PvlBrandColors.TelemetryRouteGlow.copy(alpha = 0.30f),
                            style = Stroke(width = 16f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        drawPath(
                            path,
                            color = PvlBrandColors.TelemetryRouteStroke,
                            style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                }
            }

            // Origin pin
            acceptedPoints.firstOrNull()?.let { start ->
                val o = toScreen(start.latitude, start.longitude)
                drawCircle(color = PvlBrandColors.TelemetryStartPin, radius = 8f, center = o)
            }

            // Dwell stop pins
            stops.forEach { st ->
                val o = toScreen(st.lat, st.lon)
                drawCircle(color = Color(0xFFF59E0B), radius = 8f, center = o)
            }

            // Current position beacon + accuracy halo
            if (latestPt != null) {
                val beacon = toScreen(latestPt.latitude, latestPt.longitude)
                val accPx = ((lastAccuracyM ?: 10f) * pxPerMetre).coerceIn(14f, 64f)
                drawCircle(
                    color = PvlBrandColors.TelemetryRouteStroke.copy(alpha = 0.16f),
                    radius = accPx,
                    center = beacon,
                )
                drawCircle(
                    color = PvlBrandColors.TelemetryEndPin,
                    radius = 12f,
                    center = beacon,
                )
                if (headingDeg != null) {
                    rotate(degrees = headingDeg, pivot = beacon) {
                        val arrow = Path().apply {
                            moveTo(beacon.x, beacon.y - 8f)
                            lineTo(beacon.x + 6f, beacon.y + 6f)
                            lineTo(beacon.x, beacon.y + 3f)
                            lineTo(beacon.x - 6f, beacon.y + 6f)
                            close()
                        }
                        drawPath(arrow, color = PvlBrandColors.TelemetryRouteStroke)
                    }
                } else {
                    drawCircle(
                        color = PvlBrandColors.TelemetryRouteStroke,
                        radius = 7f,
                        center = beacon,
                    )
                }
            }
        }

        // Top-left: GPS signal & point count
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xBB0C1814),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Text(
                    "$signalLabel • ${acceptedPoints.size} pts",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        // Top-right: Stations toggle + North badge
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = { showStations = !showStations },
                shape = RoundedCornerShape(10.dp),
                color = if (showStations) PvlBrandColors.TelemetryStartPin.copy(alpha = 0.25f) else Color(0xBB0C1814),
                border = BorderStroke(1.dp, if (showStations) PvlBrandColors.TelemetryStartPin else Color.White.copy(alpha = 0.14f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Default.EvStation, contentDescription = "Toggle stations", tint = Color.White, modifier = Modifier.size(14.dp))
                    Text("Stations", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            Surface(
                shape = CircleShape,
                color = Color(0xBB0C1814),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Text(
                    "N ↑",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }

        // Bottom-left: Dynamic scale bar + coordinates
        Column(
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (scaleWidthPx > 0f) {
                val barDp = with(density) { scaleWidthPx.toDp() }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(scaleLabel, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f), fontSize = 10.sp)
                    Box(
                        modifier = Modifier
                            .width(barDp)
                            .height(3.dp)
                            .background(Color.White.copy(alpha = 0.88f), RoundedCornerShape(2.dp))
                    )
                }
            }
            if (latestPt != null) {
                val coordText = if (privacyMode) {
                    "Coordinates hidden (Privacy Mode)"
                } else {
                    "${"%.4f".format(latestPt.latitude)}, ${"%.4f".format(latestPt.longitude)}"
                }
                Text(
                    coordText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                )
            }
        }

        // Bottom-right: Zoom +/- and Follow/Re-center
        Row(
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = { zoomFactor = (zoomFactor / 1.5f).coerceIn(0.35f, 12f) },
                shape = CircleShape,
                color = Color(0xBB0C1814),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Remove, contentDescription = "Zoom out", tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
            Surface(
                onClick = { zoomFactor = (zoomFactor * 1.5f).coerceIn(0.35f, 12f) },
                shape = CircleShape,
                color = Color(0xBB0C1814),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = "Zoom in", tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
            Surface(
                onClick = {
                    followMode = true
                    panOffsetPx = Offset.Zero
                },
                shape = RoundedCornerShape(10.dp),
                color = if (followMode) PvlBrandColors.TelemetryRouteStroke else Color(0xBB0C1814),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Follow", tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(if (followMode) "Following" else "Re-center", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
    }
}
