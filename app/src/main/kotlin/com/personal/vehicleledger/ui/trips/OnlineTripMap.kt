package com.personal.vehicleledger.ui.trips

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.providers.ProviderHttp
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.abs
import kotlin.math.pow

private const val LIGHT_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
private const val COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"
private const val CAMERA_MOVE_MS = 300
private const val LOADING_LIMIT_ONLINE_MS = 20_000L

/** Short, but long enough for a map saved on the phone from an earlier visit. */
private const val LOADING_LIMIT_OFFLINE_MS = 3_000L

private const val DARK_MAP_TEXT = "#B4C0BB"
private const val DARK_MAP_OUTLINE = "#0C1210"
private const val DARK_MAP_MAIN_ROAD = "#66756F"
private const val DARK_MAP_ROAD = "#3F4B47"

internal enum class OnlineMapStatus { LOADING, READY, UNAVAILABLE }

/** What the controls around the map need to know, and the actions they can take. */
@Stable
internal class OnlineTripMapState {
    var status by mutableStateOf(OnlineMapStatus.LOADING)
        internal set

    /** False once the user drags the map away, until [recenter]. */
    var following by mutableStateOf(true)
        internal set

    /** True once the user picks a zoom, until [recenter]. */
    var userZoomed by mutableStateOf(false)
        internal set

    var metresPerPx by mutableDoubleStateOf(0.0)
        internal set

    internal var map by mutableStateOf<MapLibreMap?>(null)
    internal var layers by mutableStateOf<TripMapLayers?>(null)
    internal var recenterRequests by mutableIntStateOf(0)

    /** The last zoom set by the app. Any other zoom, such as after a double tap, is the user's. */
    internal var automaticZoom: Double? = null

    /** What the map last showed, so that a view the user picked survives turning the phone. */
    internal var camera: TripMapCamera? = null

    fun zoomIn() = zoomBy(1.0)

    fun zoomOut() = zoomBy(-1.0)

    fun recenter() {
        userZoomed = false
        following = true
        recenterRequests++
    }

    private fun zoomBy(amount: Double) {
        val map = map ?: return
        userZoomed = true
        map.easeCamera(CameraUpdateFactory.zoomBy(amount), CAMERA_MOVE_MS)
    }

    companion object {
        /** Keeps the view the user picked. The map itself is always loaded again. */
        val Saver = listSaver<OnlineTripMapState, Any>(
            save = { state ->
                listOf(state.following, state.userZoomed) +
                    state.camera?.let { listOf(it.latitude, it.longitude, it.zoom) }.orEmpty()
            },
            restore = { saved ->
                OnlineTripMapState().apply {
                    following = saved[0] as Boolean
                    userZoomed = saved[1] as Boolean
                    if (saved.size == 5) camera = TripMapCamera(saved[2] as Double, saved[3] as Double, saved[4] as Double)
                }
            },
        )
    }
}

/**
 * OpenFreeMap streets drawn by MapLibre. The route is part of the map, so it stays on its roads
 * while the map moves and zooms. Until [OnlineTripMapState.status] is READY nothing useful is
 * shown, so the caller draws the offline trail on top.
 *
 * Compose this only after the user agreed to load the online map: it contacts OpenFreeMap.
 */
@Composable
internal fun OnlineTripMap(
    state: OnlineTripMapState,
    points: List<TripPointEntity>,
    pins: List<TripMapPin>,
    position: TripMapPosition?,
    cameraFor: (points: List<TripPointEntity>, widthDp: Double, heightDp: Double) -> TripMapCamera?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val description = stringResource(R.string.trip_map_description)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var size by remember { mutableStateOf(IntSize.Zero) }
    val mapView = remember { createMapView(context) }

    MapViewLifecycle(mapView, state)

    LaunchedEffect(state.map, dark) {
        val map = state.map ?: return@LaunchedEffect
        state.layers = null
        state.status = OnlineMapStatus.LOADING
        map.setStyle(Style.Builder().fromUri(if (dark) DARK_STYLE_URL else LIGHT_STYLE_URL))
    }

    // MapLibre reports a failed request, but says nothing while Android has no connection or a server never answers.
    LaunchedEffect(state.status) {
        if (state.status != OnlineMapStatus.LOADING) return@LaunchedEffect
        delay(if (ProviderHttp.isOnline(context)) LOADING_LIMIT_ONLINE_MS else LOADING_LIMIT_OFFLINE_MS)
        // A map that still arrives later is shown as usual.
        state.status = OnlineMapStatus.UNAVAILABLE
    }

    LaunchedEffect(state.layers, points) {
        val layers = state.layers ?: return@LaunchedEffect
        val route = withContext(Dispatchers.Default) { TripMapGeometry.routeFeatures(points) }
        layers.route.setGeoJson(route)
    }
    LaunchedEffect(state.layers, pins) {
        state.layers?.pins?.setGeoJson(TripMapGeometry.pinFeatures(pins))
    }
    LaunchedEffect(state.layers, position) {
        state.layers?.showPosition(position)
    }

    LaunchedEffect(state.map, points, size, state.recenterRequests) {
        val map = state.map ?: return@LaunchedEffect
        if (!state.following) return@LaunchedEffect
        val target = cameraFor(points, size.width / density.toDouble(), size.height / density.toDouble()) ?: return@LaunchedEffect
        val center = LatLng(target.latitude, target.longitude)
        if (state.userZoomed) {
            map.easeCamera(CameraUpdateFactory.newLatLng(center), CAMERA_MOVE_MS)
        } else {
            state.automaticZoom = target.zoom
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(center, target.zoom))
        }
    }

    AndroidView(
        modifier = modifier.onSizeChanged { size = it },
        factory = { mapView },
        update = { it.contentDescription = description },
    )
}

@Composable
private fun MapViewLifecycle(mapView: MapView, state: OnlineTripMapState) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current.density
    DisposableEffect(mapView, lifecycle) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> {
                    mapView.onResume()
                    resumed = true
                    // Returning from the background can leave the map blank until something changes.
                    state.map?.triggerRepaint()
                }
                Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> { mapView.onStop(); started = false }
                else -> Unit
            }
        }
        val memoryCallbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = mapView.onLowMemory()
            override fun onTrimMemory(level: Int) = Unit
        }

        mapView.addOnDidFailLoadingMapListener { state.status = OnlineMapStatus.UNAVAILABLE }
        // Also called when MapLibre's own retry succeeds, for example once the phone is online again.
        mapView.addOnDidFinishLoadingStyleListener {
            state.map?.getStyle { style ->
                useReadablePlaceNames(style)
                if (style.uri == DARK_STYLE_URL) brightenDarkStyle(style)
                state.layers = TripMapLayers.addTo(style, context)
                state.status = OnlineMapStatus.READY
            }
        }
        mapView.getMapAsync { map ->
            fun rememberView() {
                val camera = map.cameraPosition
                val target = camera.target ?: return
                state.metresPerPx = TripMapGeometry.metresPerDp(target.latitude, camera.zoom) / density
                state.camera = TripMapCamera(target.latitude, target.longitude, camera.zoom)
            }
            map.setMinZoomPreference(TripMapGeometry.MIN_ZOOM)
            map.setMaxZoomPreference(TripMapGeometry.MAX_ZOOM)
            state.camera?.takeIf { state.userZoomed || !state.following }?.let { picked ->
                if (!state.userZoomed) state.automaticZoom = picked.zoom
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(picked.latitude, picked.longitude), picked.zoom))
                rememberView()
            }
            map.addOnCameraMoveListener { rememberView() }
            map.addOnCameraIdleListener {
                rememberView()
                val automaticZoom = state.automaticZoom
                if (automaticZoom != null && abs(map.cameraPosition.zoom - automaticZoom) > 0.01) state.userZoomed = true
            }
            map.addOnMoveListener(object : MapLibreMap.OnMoveListener {
                override fun onMoveBegin(detector: MoveGestureDetector) { state.following = false }
                override fun onMove(detector: MoveGestureDetector) = Unit
                override fun onMoveEnd(detector: MoveGestureDetector) = Unit
            })
            map.addOnScaleListener(object : MapLibreMap.OnScaleListener {
                override fun onScaleBegin(detector: StandardScaleGestureDetector) { state.userZoomed = true }
                override fun onScale(detector: StandardScaleGestureDetector) = Unit
                override fun onScaleEnd(detector: StandardScaleGestureDetector) = Unit
            })
            state.map = map
        }
        lifecycle.addObserver(observer)
        context.registerComponentCallbacks(memoryCallbacks)

        onDispose {
            context.unregisterComponentCallbacks(memoryCallbacks)
            lifecycle.removeObserver(observer)
            state.map = null
            state.layers = null
            state.status = OnlineMapStatus.LOADING
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }
}

@SuppressLint("ClickableViewAccessibility") // The listener only watches; the map still handles every touch.
private fun createMapView(context: Context): MapView {
    MapLibre.getInstance(context)
    val options = MapLibreMapOptions.createFromAttributes(context)
        // A TextureView keeps the rounded corners and scrolls together with the page.
        .textureMode(true)
        .foregroundLoadColor(PvlBrandColors.TelemetrySurface.toArgb())
        // The card shows a fixed "N" badge, and OnlineMapCaption credits the sources in full.
        .rotateGesturesEnabled(false)
        .tiltGesturesEnabled(false)
        .compassEnabled(false)
        .logoEnabled(false)
        .attributionEnabled(false)
    return MapView(context, options).apply {
        onCreate(null)
        // Without this the scrolling page takes over as soon as the map is dragged up or down.
        setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) view.parent?.requestDisallowInterceptTouchEvent(true)
            false
        }
    }
}

/**
 * MapLibre places letters one by one, which garbles Bengali and other scripts that join letters.
 * The styles print each name in Latin letters and again in the local script, so only the first is kept.
 */
private fun useReadablePlaceNames(style: Style) {
    val name = Expression.coalesce(Expression.get("name_en"), Expression.get("name:latin"), Expression.get("name"))
    style.layers.filterIsInstance<SymbolLayer>()
        .filter { layer ->
            val text = layer.textField
            text.isExpression && text.expression.toString().contains("name:nonlatin")
        }
        .forEach { it.setProperties(PropertyFactory.textField(name)) }
}

/** The dark style's roads and names are almost black on black, too faint for a phone outdoors. */
private fun brightenDarkStyle(style: Style) {
    style.layers.forEach { layer ->
        when {
            layer is SymbolLayer -> layer.setProperties(
                PropertyFactory.textColor(DARK_MAP_TEXT),
                PropertyFactory.textHaloColor(DARK_MAP_OUTLINE),
            )
            layer is LineLayer && layer.sourceLayer == "transportation" -> layer.setProperties(
                PropertyFactory.lineColor(
                    when {
                        "casing" in layer.id -> DARK_MAP_OUTLINE
                        "motorway" in layer.id || "major" in layer.id -> DARK_MAP_MAIN_ROAD
                        else -> DARK_MAP_ROAD
                    }
                )
            )
        }
    }
}

/** The trip's own layers, above the streets and labels of the loaded style. */
internal class TripMapLayers private constructor(
    val route: GeoJsonSource,
    val pins: GeoJsonSource,
    private val position: GeoJsonSource,
    private val accuracy: CircleLayer,
    private val heading: SymbolLayer,
) {
    fun showPosition(value: TripMapPosition?) {
        val accuracyM = value?.accuracyM
        if (accuracyM != null) {
            // Doubles with every zoom level, so the circle keeps its real size on the ground.
            val radiusAtZoom0 = accuracyM / TripMapGeometry.metresPerDp(value.latitude, 0.0)
            accuracy.setProperties(
                PropertyFactory.circleRadius(
                    Expression.interpolate(
                        Expression.exponential(2f),
                        Expression.zoom(),
                        Expression.stop(0f, radiusAtZoom0.toFloat()),
                        Expression.stop(MAX_STYLE_ZOOM, (radiusAtZoom0 * 2.0.pow(MAX_STYLE_ZOOM.toDouble())).toFloat()),
                    )
                )
            )
        }
        accuracy.setProperties(PropertyFactory.visibility(if (accuracyM != null) Property.VISIBLE else Property.NONE))
        heading.setProperties(
            PropertyFactory.visibility(if (value?.headingDegrees != null) Property.VISIBLE else Property.NONE),
            PropertyFactory.iconRotate(value?.headingDegrees ?: 0f),
        )
        position.setGeoJson(TripMapGeometry.positionFeatures(value))
    }

    companion object {
        private const val ROUTE = "trip-route"
        private const val PINS = "trip-pins"
        private const val POSITION = "trip-position"
        private const val HEADING_ICON = "trip-heading"
        private const val MAX_STYLE_ZOOM = 22f

        fun addTo(style: Style, context: Context): TripMapLayers {
            val route = GeoJsonSource(ROUTE)
            val pins = GeoJsonSource(PINS)
            val position = GeoJsonSource(POSITION)
            listOf(route, pins, position).forEach(style::addSource)

            val outline = PvlBrandColors.TelemetrySurface.toArgb()
            val routeColor = PvlBrandColors.TelemetryRouteStroke.toArgb()
            style.addLayer(
                LineLayer("$ROUTE-outline", ROUTE).withProperties(
                    PropertyFactory.lineColor(outline),
                    PropertyFactory.lineWidth(7f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
            style.addLayer(
                LineLayer("$ROUTE-line", ROUTE).withProperties(
                    PropertyFactory.lineColor(routeColor),
                    PropertyFactory.lineWidth(4f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
            style.addLayer(
                CircleLayer("$PINS-circle", PINS).withProperties(
                    PropertyFactory.circleRadius(5f),
                    PropertyFactory.circleStrokeWidth(2f),
                    PropertyFactory.circleStrokeColor(outline),
                    PropertyFactory.circleColor(
                        Expression.match(
                            Expression.get(TripMapGeometry.PIN_KIND),
                            Expression.color(PvlBrandColors.TelemetryStartPin.toArgb()),
                            Expression.stop(TripMapPinKind.END.name, Expression.color(PvlBrandColors.TelemetryEndPin.toArgb())),
                            Expression.stop(TripMapPinKind.STOP.name, Expression.color(PvlBrandColors.TelemetryStopPin.toArgb())),
                        )
                    ),
                )
            )
            val accuracy = CircleLayer("$POSITION-accuracy", POSITION).withProperties(
                PropertyFactory.circleColor(routeColor),
                PropertyFactory.circleOpacity(0.18f),
                PropertyFactory.visibility(Property.NONE),
            )
            style.addLayer(accuracy)
            style.addLayer(
                CircleLayer("$POSITION-circle", POSITION).withProperties(
                    PropertyFactory.circleRadius(6f),
                    PropertyFactory.circleColor(routeColor),
                    PropertyFactory.circleStrokeWidth(3f),
                    PropertyFactory.circleStrokeColor(PvlBrandColors.TelemetryEndPin.toArgb()),
                )
            )
            style.addImage(HEADING_ICON, headingArrow(context.resources.displayMetrics.density, outline))
            val heading = SymbolLayer("$POSITION-heading", POSITION).withProperties(
                PropertyFactory.iconImage(HEADING_ICON),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.visibility(Property.NONE),
            )
            style.addLayer(heading)
            return TripMapLayers(route, pins, position, accuracy, heading)
        }

        /** Points up, which is north until the layer turns it. */
        private fun headingArrow(density: Float, color: Int): Bitmap {
            val size = (12 * density).toInt().coerceAtLeast(1)
            val s = size.toFloat()
            return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
                val arrow = Path().apply {
                    moveTo(s * 0.5f, s * 0.1f)
                    lineTo(s * 0.85f, s * 0.85f)
                    lineTo(s * 0.5f, s * 0.68f)
                    lineTo(s * 0.15f, s * 0.85f)
                    close()
                }
                Canvas(bitmap).drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            }
        }
    }
}

/** Says why the map is not there yet, or credits its sources as their licences ask. */
@Composable
internal fun OnlineMapCaption(status: OnlineMapStatus, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val ready = status == OnlineMapStatus.READY
    Text(
        stringResource(
            when (status) {
                OnlineMapStatus.LOADING -> R.string.trip_map_loading
                OnlineMapStatus.READY -> R.string.trip_map_attribution
                OnlineMapStatus.UNAVAILABLE -> R.string.trip_map_unavailable
            }
        ),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .clickable(enabled = ready) { runCatching { uriHandler.openUri(COPYRIGHT_URL) } }
            .padding(vertical = 6.dp),
    )
}

/** Asked before anything is loaded from OpenFreeMap. */
@Composable
internal fun OnlineMapConsentDialog(onAgree: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.trip_map_consent_title),
        body = stringResource(R.string.trip_map_consent_body),
        confirmText = stringResource(R.string.trip_map_consent_confirm),
        dismissText = stringResource(R.string.trip_map_consent_dismiss),
        onConfirm = onAgree,
        onDismiss = onDismiss,
    )
}
