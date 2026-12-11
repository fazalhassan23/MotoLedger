package com.personal.vehicleledger

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.location.Location
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.tracking.LiveTripNotification
import com.personal.vehicleledger.tracking.LiveTripSessionContext
import com.personal.vehicleledger.tracking.TrackingSessionRuntimeState
import com.personal.vehicleledger.tracking.TripTrackingService
import com.personal.vehicleledger.ui.trips.LiveTrackerMapMath
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainResult
import com.pvl.domain.EconomyUnit
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.GeoPoint
import com.pvl.domain.QuantityUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowSystemClock
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class LiveTripNotificationTest {

    @Test
    fun `waitingForGpsLock shows waiting status, bluetooth trigger, and chronometer`() {
        val ctx = LiveTripSessionContext(
            tripId = "t1",
            vehicleId = "v1",
            vehicleName = "TVS NTorq",
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            canonicalQuantityUnit = QuantityUnit.L,
            displayQuantityUnit = QuantityUnit.L,
            economyUnit = EconomyUnit.KM_PER_L,
            weightedEconomy = BigDecimal("33.14"),
            latestPricePerCanonical = BigDecimal("130"),
            baseOdoM = 5_235_000L,
            matchedCategoryName = "Work",
            trigger = "BLUETOOTH",
        )
        val rt = TrackingSessionRuntimeState(
            accumulatedActiveMs = 0L,
            segmentStartedMs = 1_000_000L,
            lastAccuracyM = 12.2f,
            acceptedPoints = 0,
        )

        val model = LiveTripNotification.buildModel(
            ctx = ctx,
            rt = rt,
            paused = false,
            nowEpochMs = 1_005_000L,
            sessionStartedMs = 1_000_000L,
            privacyMode = false,
        )

        assertEquals("TVS NTorq • Recording (Bluetooth)", model.title)
        assertEquals("Waiting for GPS lock… (±12 m)", model.collapsedText)
        assertTrue(model.expandedText.contains("Work"))
        assertTrue(model.expandedText.contains("Odo: 5235 km"))
        assertTrue(model.usesChronometer)
        assertEquals(1_000_000L, model.chronometerBaseEpochMs)
        assertFalse(model.expandedText.contains("BDT"))
    }

    @Test
    fun `recordingWithLedgerContext computes BigDecimal fuel cost speed and projected odo`() {
        val ctx = LiveTripSessionContext(
            tripId = "t1",
            vehicleId = "v1",
            vehicleName = "TVS NTorq",
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            canonicalQuantityUnit = QuantityUnit.L,
            displayQuantityUnit = QuantityUnit.L,
            economyUnit = EconomyUnit.KM_PER_L,
            weightedEconomy = BigDecimal("33.14"),
            latestPricePerCanonical = BigDecimal("130"),
            baseOdoM = 5_235_000L,
            matchedCategoryName = "Work",
            trigger = "MANUAL",
        )
        val rt = TrackingSessionRuntimeState(
            accumulatedActiveMs = 60_000L,
            segmentStartedMs = 2_000_000L,
            distanceM = 12_400L,
            currentSpeedMps = 10.5, // ~38 km/h
            movingAvgSpeedMps = 7.2, // ~26 km/h
            maxSpeedMps = 16.9, // ~61 km/h
            movingMs = 1_720_000L,
            stopsCount = 1,
            lastAccuracyM = 8.4f,
            acceptedPoints = 18,
        )

        val model = LiveTripNotification.buildModel(
            ctx = ctx,
            rt = rt,
            paused = false,
            nowEpochMs = 2_060_000L,
            sessionStartedMs = 1_900_000L,
            privacyMode = false,
        )

        assertEquals("TVS NTorq • Recording", model.title)
        // 12.4 / 33.14 = 0.37417... -> ~0.37 L ; 0.37417... * 130 = 48.64 BDT
        assertEquals("12.4 km • 38 km/h • ~48.64 BDT", model.collapsedText)
        assertTrue(model.expandedText.contains("12.4 km • 38 km/h • Avg 26 km/h • Max 61 km/h"))
        assertTrue(model.expandedText.contains("~0.37 L • ~48.64 BDT • Est. Odo: 5247.4 km"))
        assertTrue(model.expandedText.contains("Moving 28:40 • 1 stop(s) • GPS ±8 m • Work"))
        assertTrue(model.usesChronometer)
        assertEquals(1_940_000L, model.chronometerBaseEpochMs) // 2_060_000 - (60_000 + 60_000)
    }

    @Test
    fun `privacyMode masks estimated cost and sets private visibility`() {
        val ctx = LiveTripSessionContext(
            tripId = "t1",
            vehicleId = "v1",
            vehicleName = "Toyota Allion",
            currency = "BDT",
            distanceUnit = DistanceUnit.KM,
            canonicalQuantityUnit = QuantityUnit.L,
            displayQuantityUnit = QuantityUnit.L,
            economyUnit = EconomyUnit.KM_PER_L,
            weightedEconomy = BigDecimal("10"),
            latestPricePerCanonical = BigDecimal("125"),
            baseOdoM = null,
            matchedCategoryName = null,
            trigger = "MANUAL",
        )
        val rt = TrackingSessionRuntimeState(
            accumulatedActiveMs = 300_000L,
            segmentStartedMs = null,
            distanceM = 5_000L,
            acceptedPoints = 9,
        )

        val model = LiveTripNotification.buildModel(
            ctx = ctx,
            rt = rt,
            paused = true,
            nowEpochMs = 500_000L,
            sessionStartedMs = 100_000L,
            privacyMode = true,
        )

        assertEquals("TVS NTorq".takeIf { false } ?: "Toyota Allion • Paused", model.title)
        assertTrue(model.privacyMode)
        assertFalse(model.usesChronometer)
        assertTrue(model.collapsedText.contains("••• BDT"))
        assertFalse(model.collapsedText.contains("62.5"))
        assertTrue(model.expandedText.contains("••• BDT"))
        assertFalse(model.expandedText.contains("62.5"))
    }

    @Test
    fun `unknownLedgerData and imperialUnits never coerces nulls to zero`() {
        val ctx = LiveTripSessionContext(
            tripId = "t1",
            vehicleId = "v1",
            vehicleName = "Civic",
            currency = "USD",
            distanceUnit = DistanceUnit.MI,
            canonicalQuantityUnit = QuantityUnit.L,
            displayQuantityUnit = QuantityUnit.US_GAL,
            economyUnit = EconomyUnit.MPG_US,
            weightedEconomy = null,
            latestPricePerCanonical = null,
            baseOdoM = null,
            matchedCategoryName = null,
            trigger = "MANUAL",
        )
        val rt = TrackingSessionRuntimeState(
            accumulatedActiveMs = 120_000L,
            segmentStartedMs = 1_000_000L,
            distanceM = 1_609L, // 1.0 mi
            currentSpeedMps = 22.352, // 50 mph
            acceptedPoints = 4,
        )

        val model = LiveTripNotification.buildModel(
            ctx = ctx,
            rt = rt,
            paused = false,
            nowEpochMs = 1_030_000L,
            sessionStartedMs = 880_000L,
            privacyMode = false,
        )

        assertEquals("1 mi • 50 mph", model.collapsedText)
        assertFalse(model.expandedText.contains("USD"))
        assertFalse(model.expandedText.contains("gal"))
        assertFalse(model.expandedText.contains("Odo"))
    }

    @Test
    fun `tripTrackingService Robolectric lifecycle updates notification and handles pause resume discard`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>() as VehicleLedgerApp
        app.replaceContainerForTest(AppContainer(app, inMemoryDb = true))
        try {
            Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )

        val vehicleId = (app.container.repo.createVehicleWithDefaultTank(
            name = "Test NTorq",
            distanceUnit = DistanceUnit.KM,
            currency = "BDT",
            fuelFamily = FuelFamily.OCTANE,
        ) as DomainResult.Ok).value
        val tankId = app.container.db.vehicleDao().getTanks(vehicleId).first().id
        val baseTime = LocalDateTime.of(2026, 12, 1, 9, 0)
        assertTrue(
            app.container.repo.saveFuelEntry(
                SaveFuelCommand(
                    vehicleId = vehicleId,
                    tankId = tankId,
                    localDateTime = baseTime,
                    zone = "Asia/Dhaka",
                    odoRaw = BigDecimal("1000"),
                    odoUnit = DistanceUnit.KM,
                    fuelType = FuelFamily.OCTANE,
                    quantity = BigDecimal("4"),
                    quantityUnit = QuantityUnit.L,
                    unitPrice = BigDecimal("130"),
                    paid = BigDecimal("520"),
                    currency = "BDT",
                    fillKind = FillKind.FULL,
                )
            ) is DomainResult.Ok
        )
        assertTrue(
            app.container.repo.saveFuelEntry(
                SaveFuelCommand(
                    vehicleId = vehicleId,
                    tankId = tankId,
                    localDateTime = baseTime.plusDays(2),
                    zone = "Asia/Dhaka",
                    odoRaw = BigDecimal("1160"),
                    odoUnit = DistanceUnit.KM,
                    fuelType = FuelFamily.OCTANE,
                    quantity = BigDecimal("4"),
                    quantityUnit = QuantityUnit.L,
                    unitPrice = BigDecimal("130"),
                    paid = BigDecimal("520"),
                    currency = "BDT",
                    fillKind = FillKind.FULL,
                )
            ) is DomainResult.Ok
        )

        val controller = Robolectric.buildService(
            TripTrackingService::class.java,
            TripTrackingService.startIntent(app, vehicleId, "MANUAL"),
        ).create().startCommand(0, 1)
        val service = controller.get()

        // Wait briefly for IO coroutine to create session
        var active = app.container.db.tripDao().getActiveSession()
        var attempts = 0
        while (active == null && attempts < 40) {
            Thread.sleep(25)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            active = app.container.db.tripDao().getActiveSession()
            attempts++
        }
        assertNotNull("Expected active tracking session", active)
        val tripId = active!!.tripId!!

        // Feed two GPS points ~1.11 km apart at 100s interval
        val loc1 = Location("gps").apply {
            latitude = 23.8103
            longitude = 90.4125
            accuracy = 6f
            speed = 11.1f
            time = 1_700_000_000_000L
            elapsedRealtimeNanos = 10_000_000_000L
        }
        val loc2 = Location("gps").apply {
            latitude = 23.8203
            longitude = 90.4125
            accuracy = 7f
            speed = 11.1f
            time = 1_700_000_100_000L
            elapsedRealtimeNanos = 110_000_000_000L
        }
        service.processLocationSample(loc1)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        service.processLocationSample(loc2)

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(nm)
        val liveNotif = shadowNm.getNotification(TripTrackingService.NOTIF_ID)
        assertNotNull(liveNotif)
        val title = liveNotif.extras.getString(NotificationCompat.EXTRA_TITLE) ?: ""
        val text = liveNotif.extras.getString(NotificationCompat.EXTRA_TEXT) ?: ""
        val bigText = liveNotif.extras.getCharSequence(NotificationCompat.EXTRA_BIG_TEXT)?.toString() ?: ""
        assertTrue("Expected vehicle title, got: $title", title.contains("Test NTorq • Recording"))
        assertTrue("Expected ~1.1 km in collapsed text, got: $text", text.contains("1.1 km"))
        assertTrue("Expected BDT estimate in expanded text, got: $bigText", bigText.contains("BDT"))
        assertTrue("Expected Est. Odo in expanded text, got: $bigText", bigText.contains("Est. Odo: 1161.1 km"))
        assertEquals(2, liveNotif.actions?.size ?: 0)

        // Pause -> Discard via service actions
        service.onStartCommand(android.content.Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE), 0, 2)
        attempts = 0
        while (app.container.db.tripDao().getActiveSession()?.status != "PAUSED" && attempts < 40) {
            Thread.sleep(25)
            attempts++
        }
        assertEquals("PAUSED", app.container.db.tripDao().getActiveSession()?.status)
        attempts = 0
        while ((shadowNm.getNotification(TripTrackingService.NOTIF_ID)?.actions?.size ?: 0) != 3 && attempts < 40) {
            Thread.sleep(25)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            attempts++
        }
        val pausedNotif = shadowNm.getNotification(TripTrackingService.NOTIF_ID)
        assertEquals(3, pausedNotif.actions?.size ?: 0)
        assertEquals(listOf("Resume", "Stop", "Discard"), pausedNotif.actions.map { it.title.toString() })

        service.onStartCommand(android.content.Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_DISCARD), 0, 3)
        attempts = 0
        while (app.container.db.tripDao().getActiveSession() != null && attempts < 40) {
            Thread.sleep(25)
            attempts++
        }
        assertNull(app.container.db.tripDao().getActiveSession())
        assertNull(app.container.db.tripDao().getById(tripId))
        } finally {
            app.container.db.close()
        }
    }

    @Test
    fun `liveTrackerMapMath computes scale bar, projection, and bearing accurately`() {
        val (barKmPx, barKmLabel) = LiveTrackerMapMath.computeNiceScaleBar(
            metresPerPx = 5.0,
            maxBarPx = 120f,
            unit = DistanceUnit.KM,
        )
        assertEquals("500 m", barKmLabel)
        assertEquals(100f, barKmPx, 0.5f)

        val (barMiPx, barMiLabel) = LiveTrackerMapMath.computeNiceScaleBar(
            metresPerPx = 20.0,
            maxBarPx = 100f,
            unit = DistanceUnit.MI,
        )
        assertEquals("1 mi", barMiLabel)
        assertTrue(barMiPx in 24f..100f)

        val northBearing = LiveTrackerMapMath.bearingDegrees(
            GeoPoint(23.8103, 90.4125),
            GeoPoint(23.8203, 90.4125),
        )
        assertNotNull(northBearing)
        assertEquals(0f, northBearing!!, 1.0f)

        val eastM = LiveTrackerMapMath.eastM(90.4125, 23.8103, 90.4125)
        val northM = LiveTrackerMapMath.northM(23.8103, 23.8103)
        assertEquals(0.0, eastM, 1e-6)
        assertEquals(0.0, northM, 1e-6)
    }
}
