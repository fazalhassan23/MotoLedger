package com.personal.vehicleledger.ui.trips

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.personal.vehicleledger.data.db.TripPointEntity
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Polyline
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max

/**
 * Free OpenStreetMap raster background. Tiles are cached by osmdroid and the
 * caller's existing Canvas trail remains useful when the device is offline.
 * OSM attribution is rendered by CopyrightOverlay.
 */
@Composable
internal fun OpenStreetMapTrailBackground(
    points: List<TripPointEntity>,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val ordered = points.filter { it.accepted == 1 }
    val latest = ordered.lastOrNull()
    val center = latest?.let { GeoPoint(it.latitude, it.longitude) }
    val zoom = rememberOsmZoom(ordered)

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.matchParentSize(),
            factory = { ctx -> createOsmMap(ctx) },
            update = { map ->
                map.setTileSource(TileSourceFactory.MAPNIK)
                map.controller.setZoom(zoom)
                center?.let(map.controller::setCenter)
                map.overlays.removeAll { it !is CopyrightOverlay }
                if (ordered.size >= 2) {
                    map.overlays.add(
                        Polyline().apply {
                            outlinePaint.color = 0xFF16A085.toInt()
                            outlinePaint.strokeWidth = 5f
                            setPoints(ordered.map { GeoPoint(it.latitude, it.longitude) })
                        }
                    )
                }
                map.invalidate()
            },
        )
    }

    DisposableEffect(Unit) {
        onDispose { }
    }
}

private fun createOsmMap(context: Context): MapView {
    Configuration.getInstance().load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    Configuration.getInstance().userAgentValue = context.packageName
    return MapView(context).apply {
        setTileSource(TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)
        setUseDataConnection(true)
        overlays.add(CopyrightOverlay(context))
        onResume()
    }
}

private fun rememberOsmZoom(points: List<TripPointEntity>): Double {
    if (points.size < 2) return 15.0
    val lat = points.map { it.latitude }.average()
    val east = points.maxOf { LiveTrackerMapMath.eastM(it.longitude, lat, points.first().longitude) } -
        points.minOf { LiveTrackerMapMath.eastM(it.longitude, lat, points.first().longitude) }
    val north = points.maxOf { LiveTrackerMapMath.northM(it.latitude, lat) } -
        points.minOf { LiveTrackerMapMath.northM(it.latitude, lat) }
    val span = max(300.0, max(east, north) * 1.5)
    val viewportPx = 420.0
    val metresPerPixelAtZoom0 = 156543.03392 * cos(Math.toRadians(lat))
    return floor(ln((metresPerPixelAtZoom0 * viewportPx) / span) / ln(2.0)).coerceIn(3.0, 18.0)
}
