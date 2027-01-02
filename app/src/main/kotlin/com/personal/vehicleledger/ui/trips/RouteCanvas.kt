package com.personal.vehicleledger.ui.trips

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.data.db.TripStopEntity
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.DistanceUnit
import kotlin.math.max

@Composable
internal fun RouteCanvas(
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
        max(250.0, max(easts.max() - easts.min(), norths.max() - norths.min()) * 1.25)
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
