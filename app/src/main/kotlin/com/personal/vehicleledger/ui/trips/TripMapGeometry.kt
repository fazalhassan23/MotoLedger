package com.personal.vehicleledger.ui.trips

import com.personal.vehicleledger.data.db.TripPointEntity
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

internal enum class TripMapPinKind { STATION, START, END, STOP }

internal data class TripMapPin(val latitude: Double, val longitude: Double, val kind: TripMapPinKind)

/** The highlighted point of a saved trip, or where the rider is now. */
internal data class TripMapPosition(
    val latitude: Double,
    val longitude: Double,
    val headingDegrees: Float? = null,
    val accuracyM: Float? = null,
)

internal data class TripMapCamera(val latitude: Double, val longitude: Double, val zoom: Double)

/** Camera and GeoJSON calculations for the online map. No Android or map view needed, so they can be unit tested. */
internal object TripMapGeometry {
    const val PIN_KIND = "kind"
    const val MIN_ZOOM = 2.0
    const val MAX_ZOOM = 19.0

    /** Closest zoom chosen automatically, so a short or motionless trip still shows its streets. */
    private const val MAX_AUTO_ZOOM = 16.0
    private const val TILE_SIZE_DP = 512.0
    private const val EARTH_CIRCUMFERENCE_M = 2 * PI * 6_378_137.0
    private const val MAX_LATITUDE = 85.0511

    /** One line per segment, so a pause is not drawn as a straight line. */
    fun routeFeatures(points: List<TripPointEntity>): FeatureCollection =
        FeatureCollection.fromFeatures(
            points.groupBy { it.segmentNo }.values.filter { it.size >= 2 }.map { segment ->
                Feature.fromGeometry(LineString.fromLngLats(segment.map { Point.fromLngLat(it.longitude, it.latitude) }))
            }
        )

    fun pinFeatures(pins: List<TripMapPin>): FeatureCollection =
        FeatureCollection.fromFeatures(
            pins.map { pin ->
                Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).apply {
                    addStringProperty(PIN_KIND, pin.kind.name)
                }
            }
        )

    fun positionFeatures(position: TripMapPosition?): FeatureCollection =
        FeatureCollection.fromFeatures(
            listOfNotNull(position?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) })
        )

    /** Shows the whole route in the middle of a map of this size. */
    fun cameraToFit(points: List<TripPointEntity>, widthDp: Double, heightDp: Double, paddingDp: Double = 32.0): TripMapCamera? {
        if (points.isEmpty() || widthDp <= 0 || heightDp <= 0) return null
        val west = points.minOf { mercatorX(it.longitude) }
        val east = points.maxOf { mercatorX(it.longitude) }
        val north = points.minOf { mercatorY(it.latitude) }
        val south = points.maxOf { mercatorY(it.latitude) }
        return TripMapCamera(
            latitude = latitudeOf((north + south) / 2),
            longitude = (west + east) / 2 * 360.0 - 180.0,
            zoom = zoomFor(east - west, south - north, widthDp, heightDp, paddingDp),
        )
    }

    /** Keeps the newest point in the middle, zoomed out far enough to show the route so far. */
    fun cameraToFollow(points: List<TripPointEntity>, widthDp: Double, heightDp: Double, paddingDp: Double = 32.0): TripMapCamera? {
        val latest = points.lastOrNull() ?: return null
        if (widthDp <= 0 || heightDp <= 0) return null
        val x = mercatorX(latest.longitude)
        val y = mercatorY(latest.latitude)
        return TripMapCamera(
            latitude = latest.latitude,
            longitude = latest.longitude,
            zoom = zoomFor(
                2 * points.maxOf { abs(mercatorX(it.longitude) - x) },
                2 * points.maxOf { abs(mercatorY(it.latitude) - y) },
                widthDp,
                heightDp,
                paddingDp,
            ),
        )
    }

    fun metresPerDp(latitude: Double, zoom: Double): Double =
        EARTH_CIRCUMFERENCE_M * cos(Math.toRadians(latitude)) / (TILE_SIZE_DP * 2.0.pow(zoom))

    private fun zoomFor(spanX: Double, spanY: Double, widthDp: Double, heightDp: Double, paddingDp: Double): Double {
        val width = max(1.0, widthDp - 2 * paddingDp)
        val height = max(1.0, heightDp - 2 * paddingDp)
        // A zero span gives infinity, which the limit below turns into the closest automatic zoom.
        val scale = min(width / (TILE_SIZE_DP * spanX), height / (TILE_SIZE_DP * spanY))
        return log2(scale).coerceIn(MIN_ZOOM, MAX_AUTO_ZOOM)
    }

    /** Web Mercator, from 0 at the west and north edges to 1 at the east and south edges. */
    private fun mercatorX(longitude: Double): Double = (longitude + 180.0) / 360.0

    private fun mercatorY(latitude: Double): Double {
        val radians = Math.toRadians(latitude.coerceIn(-MAX_LATITUDE, MAX_LATITUDE))
        return (1 - ln(tan(PI / 4 + radians / 2)) / PI) / 2
    }

    private fun latitudeOf(mercatorY: Double): Double = Math.toDegrees(atan(sinh(PI * (1 - 2 * mercatorY))))
}
