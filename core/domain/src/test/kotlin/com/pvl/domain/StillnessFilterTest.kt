package com.pvl.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StillnessFilterTest {
    private val filter = StillnessFilter()

    private fun fix(second: Int, metres: Double, accuracy: Float = 5f, segment: Int = 0) =
        GpsSample(second * 1000L, second * 1000L, 23.7 + metres / 111_195, 90.4, accuracy, null, null, segment)

    private fun recordedSeconds(fixes: List<GpsSample>) = fixes.flatMap(filter::toRecord).map { it.elapsedMs / 1000 }

    @Test
    fun aMovingPhoneRecordsEveryFix() {
        assertEquals(listOf(0L, 5L, 10L), recordedSeconds(listOf(fix(0, 0.0), fix(5, 60.0), fix(10, 120.0))))
    }

    @Test
    fun aStopIsRecordedWhenItEnds() {
        val waiting = (5..100 step 5).map { fix(it, (it % 3).toDouble()) }
        assertEquals(listOf(0L, 100L, 105L), recordedSeconds(listOf(fix(0, 0.0)) + waiting + fix(105, 40.0)))
    }

    @Test
    fun aShortWaitAddsNothing() {
        assertEquals(listOf(0L, 15L), recordedSeconds(listOf(fix(0, 0.0), fix(5, 1.0), fix(10, 1.0), fix(15, 40.0))))
    }

    @Test
    fun wobbleDuringALongStopIsRarelyRecordedAndAddsNoDistance() {
        val fixes = (0..3600 step 5).map { fix(it, (it % 4).toDouble()) }
        val recorded = fixes.flatMap(filter::toRecord)
        assertEquals(21, recorded.size)
        val stats = TripMath.stats(recorded)
        assertEquals(0.0, stats.distanceM, 0.0)
        assertEquals(1, stats.stops.size)
    }

    @Test
    fun aPauseIsNotPartOfAStop() {
        val recorded = listOf(fix(0, 0.0), fix(60, 0.0)) + listOf(fix(120, 0.0, segment = 1), fix(320, 0.0, segment = 1))
        val stop = TripMath.stats(recorded).stops.single()
        assertEquals(200_000L, stop.endEpochMs - stop.startEpochMs)
        assertEquals(0, TripMath.stops(listOf(fix(0, 0.0), fix(100, 0.0), fix(200, 0.0, segment = 1), fix(300, 0.0, segment = 1))).size)
    }

    @Test
    fun endingDuringAStopReturnsItsLastGoodFixOnce() {
        recordedSeconds(listOf(fix(0, 0.0), fix(60, 1.0), fix(65, 1.0, accuracy = 90f)))
        assertEquals(60_000L, filter.finish()?.elapsedMs)
        assertNull(filter.finish())
    }
}
