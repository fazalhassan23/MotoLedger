package com.personal.vehicleledger

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.db.BluetoothBindingEntity
import com.personal.vehicleledger.tracking.BluetoothTripReceiver
import com.personal.vehicleledger.tracking.QuickTripTileService
import com.personal.vehicleledger.tracking.StartTripActivity
import com.personal.vehicleledger.tracking.TripTrackingService
import com.pvl.domain.DomainResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTileService
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.TimeUnit

/** Android gives no location to a trip that starts while the app is out of sight, so each way in must open the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [TripStartTest.CollapsingTileService::class])
class TripStartTest {
    private lateinit var app: VehicleLedgerApp
    private lateinit var container: AppContainer
    private lateinit var vehicleId: String

    @Before
    fun setUp() = runBlocking {
        app = ApplicationProvider.getApplicationContext()
        container = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(container)
        vehicleId = (container.repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.BLUETOOTH_CONNECT)
        setLocationOn(true)
        while (shadowOf(app).nextStartedService != null) Unit
    }

    @After
    fun tearDown() = container.db.close()

    @Test
    fun `the tile opens the start screen instead of starting a trip out of sight`() {
        Robolectric.buildService(QuickTripTileService::class.java).create().get().onClick()
        val opened = waitFor { shadowOf(app).nextStartedActivity }
        assertEquals(StartTripActivity::class.java.name, opened.component?.className)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun `the tile's label follows the trip, and a tap does what the label says`() {
        val tile = Robolectric.buildService(QuickTripTileService::class.java).create().get()
        tile.onStartListening()
        waitFor { tile.qsTile.label?.takeIf { it == "Start Trip" } }
        val recording = startService()
        waitFor { tile.qsTile.label?.takeIf { it == "Stop Trip" } }

        // The tap that ended a trip by accident: the label had not caught up yet.
        tile.qsTile.state = Tile.STATE_INACTIVE
        tile.onClick()
        assertEquals(StartTripActivity::class.java.name, waitFor { shadowOf(app).nextStartedActivity }.component?.className)
        assertNull(shadowOf(app).nextStartedService)

        waitFor { tile.qsTile.takeIf { it.state == Tile.STATE_ACTIVE } }
        tile.onClick()
        assertEquals(TripTrackingService.ACTION_STOP, waitFor { shadowOf(app).nextStartedService }.action)
        recording.onStartCommand(Intent(TripTrackingService.ACTION_STOP), 0, 2)
        waitFor { tile.qsTile.label?.takeIf { it == "Start Trip" } }
    }

    @Test
    fun `a trip started while the last one is being saved is recorded`() {
        val service = startService()
        // Several rounds, because the order of the two commands was once a matter of luck.
        repeat(ROUNDS) { round ->
            service.onStartCommand(Intent(TripTrackingService.ACTION_STOP), 0, 2 * round + 2)
            service.onStartCommand(TripTrackingService.startIntent(app, vehicleId), 0, 2 * round + 3)
            service.finishWork()
            // Android ignores a stop that names an older start.
            assertNotEquals("round $round", 2 * round + 3, shadowOf(service).stopSelfId)
            assertFalse("round $round", shadowOf(service).isForegroundStopped)
        }
        val trips = runBlocking { container.db.tripDao().getByVehicle(vehicleId) }
        assertEquals(mapOf("SAVED" to ROUNDS, "REVIEW" to 1), trips.groupingBy { it.status }.eachCount())
        service.onStartCommand(Intent(TripTrackingService.ACTION_STOP), 0, 2 * ROUNDS + 2)
        service.finishWork()
        assertEquals(2 * ROUNDS + 2, shadowOf(service).stopSelfId)
    }

    @Test
    fun `the start screen says so when no trip starts`() {
        val activity = Robolectric.buildActivity(StartTripActivity::class.java, StartTripActivity.startIntent(app, "QS_TILE")).setup().get()
        waitFor { shadowOf(app).nextStartedService }
        assertFalse(activity.isFinishing)
        waitFor {
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            activity.isFinishing.takeIf { it }
        }
        assertEquals(app.getString(R.string.trip_start_failed), ShadowToast.getTextOfLatestToast())
        assertEquals("pvl://trips", shadowOf(activity).nextStartedActivity.dataString)
    }

    @Test
    fun `the start screen has its own task, so a later tap opens it again`() {
        val info = app.packageManager.getActivityInfo(ComponentName(app, StartTripActivity::class.java), 0)
        assertNull(info.taskAffinity)
    }

    @Test
    fun `the start screen records and shows the trip`() {
        val activity = Robolectric.buildActivity(StartTripActivity::class.java, StartTripActivity.startIntent(app, "QS_TILE")).setup().get()
        val service = waitFor { shadowOf(app).nextStartedService }
        startService()
        waitFor { activity.isFinishing.takeIf { it } }
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals(TripTrackingService.ACTION_START, service.action)
        assertEquals(vehicleId, service.getStringExtra(TripTrackingService.EXTRA_VEHICLE_ID))
        assertEquals("QS_TILE", service.getStringExtra(TripTrackingService.EXTRA_TRIGGER))
        assertEquals("pvl://live-trip", opened.dataString)
    }

    @Test
    fun `without permission, location or a vehicle it says why`() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertRefused(R.string.trip_start_needs_permission)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        setLocationOn(false)
        assertRefused(R.string.trip_start_needs_location_on)
        setLocationOn(true)
        runBlocking { container.repo.deleteVehicleAndCleanupMedia(vehicleId) }
        assertRefused(R.string.trip_start_needs_vehicle)
    }

    @Test
    fun `resuming resumes a paused trip and leaves a running one alone`() {
        val service = startService()
        open(StartTripActivity.resumeIntent(app))
        assertNull("already recording", shadowOf(app).nextStartedService)
        service.onStartCommand(Intent(app, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_PAUSE), 0, 2)
        service.finishWork()
        Robolectric.buildActivity(StartTripActivity::class.java, StartTripActivity.resumeIntent(app)).setup()
        assertEquals(TripTrackingService.ACTION_RESUME, waitFor { shadowOf(app).nextStartedService }.action)
    }

    @Test
    fun `Bluetooth asks in a notification that starts the trip for its vehicle`() {
        runBlocking {
            container.db.vehicleDao().upsertBluetoothBinding(
                BluetoothBindingEntity(id = "b", vehicleId = vehicleId, associationKey = DEVICE, label = "Helmet")
            )
        }
        val device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(DEVICE)
        app.registerReceiver(BluetoothTripReceiver(), IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), Context.RECEIVER_EXPORTED)
        app.sendBroadcast(Intent(BluetoothDevice.ACTION_ACL_CONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, device))
        val notification = waitFor { shadowOf(notifications()).allNotifications.firstOrNull() }
        assertNull(shadowOf(app).nextStartedService)
        val tap = shadowOf(notification.contentIntent).savedIntent
        assertEquals(StartTripActivity::class.java.name, tap.component?.className)
        assertEquals(vehicleId, tap.getStringExtra(TripTrackingService.EXTRA_VEHICLE_ID))
    }

    @Test
    fun `a recording that can't start leaves a notification`() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        startService()
        runBlocking { assertNull(container.db.tripDao().getActiveSession()) }
        val titles = shadowOf(notifications()).allNotifications.map { it.extras.getString("android.title") }
        assertNotNull("$titles", titles.firstOrNull { it == app.getString(R.string.trip_not_recording_title) })
    }

    private fun assertRefused(reason: Int) {
        val opened = open(StartTripActivity.startIntent(app, trigger = "QS_TILE"))
        assertNull(shadowOf(app).nextStartedService)
        assertEquals(app.getString(reason), ShadowToast.getTextOfLatestToast())
        assertEquals("pvl://trips", opened.dataString)
    }

    /** Opens the start screen and returns what it opened when it was done. */
    private fun open(intent: Intent): Intent {
        val activity = Robolectric.buildActivity(StartTripActivity::class.java, intent).setup().get()
        waitFor { activity.isFinishing.takeIf { it } }
        return shadowOf(activity).nextStartedActivity
    }

    private fun startService(): TripTrackingService =
        Robolectric.buildService(TripTrackingService::class.java, TripTrackingService.startIntent(app, vehicleId))
            .create().startCommand(0, 1).get().also { it.finishWork() }

    private fun TripTrackingService.finishWork() = runBlocking { lifecycleScope.coroutineContext[Job]!!.children.toList().joinAll() }

    private fun notifications() = app.getSystemService(NotificationManager::class.java)

    private fun setLocationOn(on: Boolean) = shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(on)

    private fun <T : Any> waitFor(value: () -> T?): T {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) {
            ShadowLooper.idleMainLooper()
            value()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("Nothing happened in 5 seconds")
    }

    /** Robolectric 4.13 lacks the version of this call that Android 14 needs. */
    @Implements(TileService::class)
    class CollapsingTileService : ShadowTileService() {
        @Implementation
        protected fun startActivityAndCollapse(pendingIntent: PendingIntent) = pendingIntent.send()
    }

    private companion object {
        const val ROUNDS = 30
        const val DEVICE = "00:11:22:33:44:55"
    }
}
