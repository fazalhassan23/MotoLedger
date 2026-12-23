package com.personal.vehicleledger.ui.trips

import com.pvl.domain.DistanceUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class TripInputTest {
    private val blank = TripInput(LocalDateTime.of(2026, 12, 23, 9, 0), categoryId = null)

    @Test
    fun onlyTheDistanceIsRequired() {
        assertEquals(setOf(TripField.DISTANCE), blank.errors().keys)
        assertEquals(emptyMap<TripField, String>(), blank.copy(distance = "42").errors())
    }

    @Test
    fun eachUnreadableNumberIsReported() {
        val input = blank.copy(distance = "0", minutes = "1.5", rate = "abc")
        assertEquals(TripField.entries.toSet(), input.errors().keys)
    }

    @Test
    fun distanceIsReadInTheVehiclesUnit() {
        assertEquals(42_000L, blank.copy(distance = "42").distanceMetres(DistanceUnit.KM))
        assertEquals(16_093L, blank.copy(distance = "10").distanceMetres(DistanceUnit.MI))
    }

    @Test
    fun blankDurationIsUnknownNotZero() {
        assertNull(blank.durationMs())
        assertEquals(90 * 60_000L, blank.copy(minutes = "90").durationMs())
    }

    @Test
    fun aTripRecordedWithoutDistanceCanStillBeEdited() {
        val recorded = blank.copy(distanceOptional = true)
        assertEquals(emptyMap<TripField, String>(), recorded.errors())
        assertEquals(emptyMap<TripField, String>(), recorded.copy(distance = "0").errors())
        assertEquals(setOf(TripField.DISTANCE), recorded.copy(distance = "-1").errors().keys)
    }
}
