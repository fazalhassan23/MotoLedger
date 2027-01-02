package com.personal.vehicleledger

import android.Manifest
import android.content.Intent
import android.os.Looper
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.tracking.TripTrackingService
import com.personal.vehicleledger.ui.MainViewModel
import com.pvl.domain.DomainResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
class Round2BehaviorTests {
    private lateinit var app: VehicleLedgerApp
    private lateinit var c: AppContainer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        c = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(c)
    }

    @After
    fun tearDown() {
        c.db.close()
    }

    private suspend fun startService(): Pair<String, TripTrackingService> {
        val v = (c.repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        val s = Robolectric.buildService(
            TripTrackingService::class.java,
            TripTrackingService.startIntent(app, v, "MANUAL"),
        ).create().startCommand(0, 1).get()
        s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll()
        return v to s
    }

    @Test
    fun r8_manualPauseCancelsPendingBluetoothDisconnectTimer() = runBlocking {
        val (_, s) = startService()
        // Schedule a 1s Bluetooth disconnect STOP timer
        s.onStartCommand(
            Intent(app, TripTrackingService::class.java).apply {
                action = TripTrackingService.ACTION_BT_DISCONNECT_GRACE
                putExtra(TripTrackingService.EXTRA_DISCONNECT_POLICY, "STOP")
                putExtra(TripTrackingService.EXTRA_GRACE_SECONDS, 1)
            },
            0,
            2,
        )
        // User manually pauses before timer fires
        s.onStartCommand(
            Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE),
            0,
            3,
        )
        delay(1300L)
        s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll()
        val sess = c.db.tripDao().getActiveSession()
        assertNotNull("Manually paused session must not be ended by cancelled BT timer", sess)
        assertEquals("PAUSED", sess!!.status)
    }

    @Test
    fun r8_bluetoothReconnectWhilePausedCancelsPendingDisconnectTimer() = runBlocking {
        val (_, s) = startService()
        // Manually pause first
        s.onStartCommand(
            Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE),
            0,
            2,
        )
        s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll()
        // Schedule a 1s disconnect STOP timer, then simulate reconnect while still PAUSED
        s.onStartCommand(
            Intent(app, TripTrackingService::class.java).apply {
                action = TripTrackingService.ACTION_BT_DISCONNECT_GRACE
                putExtra(TripTrackingService.EXTRA_DISCONNECT_POLICY, "STOP")
                putExtra(TripTrackingService.EXTRA_GRACE_SECONDS, 1)
            },
            0,
            3,
        )
        s.onStartCommand(
            Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_BT_RECONNECTED),
            0,
            4,
        )
        delay(1300L)
        s.lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll()
        val sess = c.db.tripDao().getActiveSession()
        assertNotNull("Paused session must stay PAUSED after BT reconnect cancels timer", sess)
        assertEquals("PAUSED", sess!!.status)
    }

    @Test
    fun r11_routePlanWithEmptyCoordinatesSavesEmptyJsonNotZeroZero() = runBlocking {
        val v = (c.repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
        val tank = c.db.vehicleDao().getTanks(v).first().id
        val vm = MainViewModel(app)
        vm.saveRoutePlan(
            vehicleId = v, tankId = tank, title = "Offline Distance Plan",
            oLat = null, oLon = null, dLat = null, dLon = null,
            km = 150.0, fuelNeeded = BigDecimal("12"), estCost = BigDecimal("1500"),
            stops = emptyList(), provider = null, etaSeconds = null,
        )
        val deadline = System.nanoTime() + 1_500_000_000L
        while (System.nanoTime() < deadline && c.db.routeDao().getAllPlans().isEmpty()) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val saved = c.db.routeDao().getAllPlans().single()
        assertEquals("{}", saved.originJson)
        assertEquals("{}", saved.destinationJson)
    }
}
