package com.personal.vehicleledger

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.theme.VehicleLedgerTheme
import com.personal.vehicleledger.ui.trips.LiveTripTrackerScreen
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dragging on the map moves the map, so a ride must never end up with its buttons below it, out of reach. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w640dp-h360dp-land")
class LiveTrackerLandscapeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var container: AppContainer
    private lateinit var vm: MainViewModel

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<VehicleLedgerApp>()
        container = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(container)
        vm = MainViewModel(app)
    }

    @After
    fun tearDown() = container.db.close()

    @Test
    fun aRideCanBeEndedWithoutScrollingOnASmallPhoneHeldSideways() {
        val session = TrackingSessionEntity(
            id = "session", vehicleId = "bike", tripId = "trip", status = "PAUSED", startedMs = 1, trigger = "MANUAL",
        )
        compose.setContent {
            VehicleLedgerTheme { LiveTripTrackerScreen(vm, MainUiState(activeSession = session), onBack = {}, onOpenFinishedTrip = {}) }
        }

        compose.onNodeWithText("Stop & Save").assertIsDisplayed()
        compose.onNodeWithText("Resume").assertIsDisplayed()
        compose.onNodeWithContentDescription("Discard trip").assertIsDisplayed()
        compose.onNodeWithContentDescription("Zoom in").assertIsDisplayed()
    }
}
