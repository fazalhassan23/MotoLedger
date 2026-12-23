package com.personal.vehicleledger.ui.trips

import com.personal.vehicleledger.data.db.TripPointEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

class TripMapGeometryTest {
    private val dhaka = point(0, 23.8103, 90.4125)
    private val gazipur = point(1, 24.0958, 90.4125)
    private val chattogram = point(2, 22.3569, 91.7832)

    private fun point(seq: Int, lat: Double, lon: Double, segment: Int = 0) =
        TripPointEntity(tripId = "t", seq = seq, segmentNo = segment, capturedMs = seq * 1000L, latitude = lat, longitude = lon)

    /** Where a map of this size shows a point, in dp from its top left corner. */
    private fun onScreen(p: TripPointEntity, camera: TripMapCamera, width: Double, height: Double): Pair<Double, Double> {
        val world = 512.0 * 2.0.pow(camera.zoom)
        fun x(lon: Double) = (lon + 180) / 360 * world
        fun y(lat: Double) = (1 - ln(tan(PI / 4 + Math.toRadians(lat) / 2)) / PI) / 2 * world
        return Pair(width / 2 + x(p.longitude) - x(camera.longitude), height / 2 + y(p.latitude) - y(camera.latitude))
    }

    private fun assertVisible(points: List<TripPointEntity>, camera: TripMapCamera, width: Double, height: Double) {
        points.forEach { p ->
            val (x, y) = onScreen(p, camera, width, height)
            assertTrue("$p at $x, $y", x in 31.9..(width - 31.9) && y in 31.9..(height - 31.9))
        }
    }

    @Test
    fun wholeRouteFitsTheMap() {
        listOf(listOf(dhaka, gazipur), listOf(dhaka, chattogram), listOf(chattogram, dhaka, gazipur)).forEach { route ->
            val camera = TripMapGeometry.cameraToFit(route, 360.0, 240.0)!!
            assertVisible(route, camera, 360.0, 240.0)
            // And no farther away than needed: one side touches the padding.
            val closer = camera.copy(zoom = camera.zoom + 0.05)
            assertTrue(route.any { p ->
                val (x, y) = onScreen(p, closer, 360.0, 240.0)
                x !in 32.0..328.0 || y !in 32.0..208.0
            })
        }
    }

    @Test
    fun followingCentresTheNewestPointAndShowsTheRestOfTheRoute() {
        val route = listOf(dhaka, gazipur)
        val camera = TripMapGeometry.cameraToFollow(route, 360.0, 280.0)!!
        assertEquals(gazipur.latitude, camera.latitude, 1e-9)
        assertEquals(gazipur.longitude, camera.longitude, 1e-9)
        assertVisible(route, camera, 360.0, 280.0)
    }

    @Test
    fun aTripThatHasNotMovedShowsStreets() {
        assertEquals(16.0, TripMapGeometry.cameraToFollow(listOf(dhaka), 360.0, 280.0)!!.zoom, 0.0)
        assertEquals(16.0, TripMapGeometry.cameraToFit(listOf(dhaka, dhaka), 360.0, 280.0)!!.zoom, 0.0)
    }

    @Test
    fun noCameraWithoutPointsOrSize() {
        assertNull(TripMapGeometry.cameraToFit(emptyList(), 360.0, 280.0))
        assertNull(TripMapGeometry.cameraToFollow(emptyList(), 360.0, 280.0))
        assertNull(TripMapGeometry.cameraToFit(listOf(dhaka), 0.0, 0.0))
    }

    @Test
    fun scaleMatchesTheMapsOwnGrid() {
        // The world is one 512 dp tile at zoom 0.
        assertEquals(78_271.517, TripMapGeometry.metresPerDp(0.0, 0.0), 0.001)
        assertEquals(TripMapGeometry.metresPerDp(60.0, 10.0), TripMapGeometry.metresPerDp(0.0, 11.0), 1e-6)
    }

    @Test
    fun pausesAreGapsAndCoordinatesAreLongitudeFirst() {
        val route = listOf(
            point(0, 23.80, 90.40), point(1, 23.81, 90.41),
            point(2, 23.90, 90.50, segment = 1),
            point(3, 23.95, 90.55, segment = 2), point(4, 23.96, 90.56, segment = 2),
        )
        val lines = TripMapGeometry.routeFeatures(route).features()!!.map { (it.geometry() as LineString).coordinates() }
        assertEquals(listOf(2, 2), lines.map { it.size })
        assertEquals(90.40, lines[0][0].longitude(), 1e-9)
        assertEquals(23.80, lines[0][0].latitude(), 1e-9)
    }

    @Test
    fun pinsKeepTheirKind() {
        val pins = TripMapGeometry.pinFeatures(listOf(TripMapPin(23.8, 90.4, TripMapPinKind.STOP))).features()!!
        assertEquals("STOP", pins.single().getStringProperty(TripMapGeometry.PIN_KIND))
        assertTrue(abs((pins.single().geometry() as Point).longitude() - 90.4) < 1e-9)
        assertTrue(TripMapGeometry.positionFeatures(null).features()!!.isEmpty())
    }
}
