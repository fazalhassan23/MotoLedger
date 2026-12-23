package com.personal.vehicleledger.ui.trips

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android rebuilds the screen when the phone is turned, and only what is saved comes back. */
class OnlineTripMapStateTest {
    @Test
    fun theViewTheUserPickedSurvivesTurningThePhone() {
        val before = OnlineTripMapState().apply {
            following = false
            userZoomed = true
            camera = TripMapCamera(23.81, 90.41, 15.5)
            status = OnlineMapStatus.READY
        }

        val after = saveAndRestore(before)

        assertFalse(after.following)
        assertTrue(after.userZoomed)
        assertEquals(TripMapCamera(23.81, 90.41, 15.5), after.camera)
        assertEquals("the map itself loads again", OnlineMapStatus.LOADING, after.status)
    }

    @Test
    fun turningThePhoneBeforeTheMapIsThereIsFine() {
        val after = saveAndRestore(OnlineTripMapState())

        assertTrue(after.following)
        assertFalse(after.userZoomed)
        assertNull(after.camera)
    }

    private fun saveAndRestore(state: OnlineTripMapState): OnlineTripMapState = with(OnlineTripMapState.Saver) {
        restore(SaverScope { true }.save(state)!!)!!
    }
}
