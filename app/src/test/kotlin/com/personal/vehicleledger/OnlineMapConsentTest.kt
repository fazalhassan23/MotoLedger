package com.personal.vehicleledger

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.db.TripEntity
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.theme.VehicleLedgerTheme
import com.personal.vehicleledger.ui.trips.TripDetailScreen
import com.pvl.domain.DomainResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The map contacts OpenFreeMap, so nothing but an answer to its own question may turn it on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnlineMapConsentTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var app: VehicleLedgerApp
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        container = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(container)
        runBlocking { container.prefs.resetToDefaults() }
    }

    @After
    fun tearDown() = container.db.close()

    @Test
    fun turningTheMapOnAsksFirstAndNoKeepsItOff() {
        val vm = runBlocking { tripWithRoute(); MainViewModel(app) }
        compose.setContent {
            val state by vm.uiState.collectAsState()
            VehicleLedgerTheme { TripDetailScreen(vm, state, "trip", onEdit = {}, onBack = {}) }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Map").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("Map").performScrollTo().assertIsNotSelected().performClick()
        compose.onNodeWithText("OpenFreeMap", substring = true).assertExists()
        assertFalse(runBlocking { container.prefs.current().openFreeMapOptIn })

        compose.onNodeWithText("Keep it off").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Map").assertIsNotSelected()
        assertFalse(runBlocking { container.prefs.current().openFreeMapOptIn })
        assertEquals(
            ProviderCapability.OPT_IN_DISABLED,
            vm.capabilityMatrix().single { it.feature == "Trip Map" }.status,
        )
    }

    /** Test versions of 2.0 loaded the map from OpenStreetMap's own servers and saved the answer under another name. */
    @Test
    fun aYesToTheEarlierMapProviderDoesNotCount() = runBlocking {
        val earlier = container.prefs.exportJson().replace("{", "{\"onlineMapTilesOptIn\":true,")
        container.prefs.restoreFromJson(earlier)
        assertFalse(container.prefs.current().openFreeMapOptIn)
    }

    private suspend fun tripWithRoute() {
        val vehicle = (container.repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
        container.prefs.setActiveVehicle(vehicle)
        container.db.tripDao().upsert(
            TripEntity(
                id = "trip", vehicleId = vehicle, source = "GPS", status = "SAVED",
                startLocal = "2026-12-20T09:00", zone = "Asia/Dhaka", createdMs = 1, updatedMs = 1,
            )
        )
        container.db.tripDao().insertPoints(
            List(5) {
                TripPointEntity(tripId = "trip", seq = it, segmentNo = 0, capturedMs = it * 1000L, latitude = 23.8 + it * 0.001, longitude = 90.4)
            }
        )
    }
}
