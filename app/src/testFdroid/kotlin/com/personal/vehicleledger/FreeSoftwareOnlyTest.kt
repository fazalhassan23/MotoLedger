package com.personal.vehicleledger

import android.Manifest
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.providers.DeviceServices
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The version for F-Droid must work without Google's libraries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FreeSoftwareOnlyTest {
    private val app = ApplicationProvider.getApplicationContext<VehicleLedgerApp>()
    private val manager = app.getSystemService(LocationManager::class.java)

    @Test
    fun `Google's libraries are not in the app`() {
        listOf(
            "com.google.android.gms.location.LocationServices",
            "com.google.mlkit.vision.text.TextRecognition",
            "com.google.android.datatransport.Transport",
        ).forEach { assertThrows(it, ClassNotFoundException::class.java) { Class.forName(it) } }
    }

    @Test
    fun `a recording gets positions from the phone's GPS until it stops`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val received = mutableListOf<Location>()
        val updates = DeviceServices.locationUpdates(app) { received += it }
        updates.start()
        shadowOf(manager).simulateLocation(gpsFix(23.8))
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(23.8), received.map { it.latitude })

        updates.stop()
        assertTrue(shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        assertEquals(23.8, runBlocking { DeviceServices.lastLocation(app) }!!.latitude, 0.0)
    }

    @Test
    fun `the language file is in the app`() {
        assertEquals(4_113_088, app.assets.open("tessdata/eng.traineddata").use { it.readBytes().size })
    }

    private fun gpsFix(latitude: Double) = Location(LocationManager.GPS_PROVIDER).apply {
        this.latitude = latitude
        longitude = 90.4
        accuracy = 5f
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = 1_000_000_000
    }
}
