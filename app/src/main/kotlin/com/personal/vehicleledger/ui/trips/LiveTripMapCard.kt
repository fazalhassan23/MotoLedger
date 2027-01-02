package com.personal.vehicleledger.ui.trips

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.StationEntity
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.DistanceUnit
import com.pvl.domain.Geo
import com.pvl.domain.GeoPoint
import com.pvl.domain.GpsSample
import com.pvl.domain.Stop
import com.pvl.domain.TripMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

internal val LIVE_MAP_HEIGHT = 300.dp // The map and the line of credits under it.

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

@Composable
internal fun LiveTelemetryMapCard(
    acceptedPoints: List<TripPointEntity>,
    stations: List<StationEntity>,
    distUnit: DistanceUnit,
    paused: Boolean,
    lastAccuracyM: Float?,
    privacyMode: Boolean,
    onlineMap: OnlineTripMapState?,
    trailZoom: Float,
    onTrailZoomChange: (Float) -> Unit,
    onToggleOnlineMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentTrailZoom by rememberUpdatedState(trailZoom)
    val currentOnTrailZoomChange by rememberUpdatedState(onTrailZoomChange)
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

    // Compute metresPerPx based on trail span & trailZoom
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
    val metresPerPx = (trailSpanM / estimatedCanvasPx) / trailZoom
    // Nothing to look up until the first GPS point is in.
    val shownMap = onlineMap.takeIf { latestPt != null }
    val readyMap = shownMap?.takeIf { it.status == OnlineMapStatus.READY }
    val following = readyMap?.following ?: followMode
    val shownMetresPerPx = readyMap?.metresPerPx ?: metresPerPx
    val (scaleWidthPx, scaleLabel) = remember(shownMetresPerPx, maxScaleBarPx, distUnit) {
        LiveTrackerMapMath.computeNiceScaleBar(shownMetresPerPx, maxScaleBarPx, distUnit)
    }

    val signalLabel = when {
        paused -> "Paused"
        acceptedPoints.isEmpty() -> "Waiting for GPS lock…"
        lastAccuracyM != null && lastAccuracyM <= 15f -> "GPS ±${lastAccuracyM.roundToInt()} m • Good"
        lastAccuracyM != null -> "GPS ±${lastAccuracyM.roundToInt()} m • Fair"
        else -> "GPS Active"
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(22.dp))
                .background(PvlBrandColors.TelemetrySurface)
        ) {
            if (shownMap != null && latestPt != null) {
                val pins = remember(acceptedPoints, stops, stations, showStations) {
                    buildList {
                        if (showStations) stations.forEach { st ->
                            if (st.latitude != null && st.longitude != null) add(TripMapPin(st.latitude, st.longitude, TripMapPinKind.STATION))
                        }
                        acceptedPoints.firstOrNull()?.let { add(TripMapPin(it.latitude, it.longitude, TripMapPinKind.START)) }
                        stops.forEach { add(TripMapPin(it.lat, it.lon, TripMapPinKind.STOP)) }
                    }
                }
                OnlineTripMap(
                    state = shownMap,
                    points = acceptedPoints,
                    pins = pins,
                    position = TripMapPosition(latestPt.latitude, latestPt.longitude, headingDeg, lastAccuracyM),
                    cameraFor = { route, width, height -> TripMapGeometry.cameraToFollow(route, width, height) },
                    modifier = Modifier.matchParentSize(),
                )
            }
            // Without the online map, while it loads and when it can't load, the trail is drawn here.
            if (readyMap == null) Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .background(PvlBrandColors.TelemetrySurface)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (zoom != 1f) {
                                currentOnTrailZoomChange((currentTrailZoom * zoom).coerceIn(0.35f, 12f))
                            }
                            if (pan != Offset.Zero) {
                                followMode = false
                                panOffsetPx += pan
                            }
                        }
                    }
            ) {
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
                            val path = trailPath(segPts) { toScreen(it.latitude, it.longitude) }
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
                    drawCircle(color = PvlBrandColors.TelemetryStopPin, radius = 8f, center = o)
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

            // Top-right: Stations toggle + North badge, and the online map toggle
            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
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
                Surface(
                    selected = onlineMap != null,
                    onClick = onToggleOnlineMap,
                    shape = RoundedCornerShape(10.dp),
                    color = if (onlineMap != null) PvlBrandColors.TelemetryRouteStroke else Color(0xBB0C1814),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Default.Map, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Text(stringResource(R.string.trip_map_toggle), style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
            }

            // Bottom-left: Dynamic scale bar + coordinates
            if (scaleWidthPx > 0f || latestPt != null) MapReadout(
                onMap = readyMap != null,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            ) {
                if (scaleWidthPx > 0f) {
                    MapScaleBar(scaleLabel, with(density) { scaleWidthPx.toDp() })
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
                    onClick = { if (readyMap != null) readyMap.zoomOut() else onTrailZoomChange((trailZoom / 1.5f).coerceIn(0.35f, 12f)) },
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
                    onClick = { if (readyMap != null) readyMap.zoomIn() else onTrailZoomChange((trailZoom * 1.5f).coerceIn(0.35f, 12f)) },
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
                        readyMap?.recenter()
                        followMode = true
                        panOffsetPx = Offset.Zero
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = if (following) PvlBrandColors.TelemetryRouteStroke else Color(0xBB0C1814),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = "Follow", tint = Color.White, modifier = Modifier.size(14.dp))
                        Text(if (following) "Following" else "Re-center", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
            }
        }
        if (shownMap != null) OnlineMapCaption(shownMap.status)
    }
}

/** Leaves out points under a pixel from the last one drawn: they can't be seen, but still cost time to paint. */
internal inline fun trailPath(points: List<TripPointEntity>, toOffset: (TripPointEntity) -> Offset): Path {
    val path = Path()
    var last = Offset.Unspecified
    points.forEachIndexed { index, point ->
        val offset = toOffset(point)
        if (index == 0) {
            path.moveTo(offset.x, offset.y)
        } else if (index < points.lastIndex && (offset - last).getDistanceSquared() < 1f) {
            return@forEachIndexed
        } else {
            path.lineTo(offset.x, offset.y)
        }
        last = offset
    }
    return path
}

/** Keeps the scale readable: on the map it needs its own dark background. */
@Composable
internal fun MapReadout(onMap: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = if (onMap) Color(0xBB0C1814) else Color.Transparent,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = if (onMap) 8.dp else 2.dp, vertical = if (onMap) 5.dp else 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}

@Composable
internal fun MapScaleBar(label: String, width: Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f), fontSize = 10.sp)
        Box(
            modifier = Modifier
                .width(width)
                .height(3.dp)
                .background(Color.White.copy(alpha = 0.88f), RoundedCornerShape(2.dp))
        )
    }
}
