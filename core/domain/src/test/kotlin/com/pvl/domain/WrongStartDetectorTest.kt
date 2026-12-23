package com.pvl.domain

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class WrongStartDetectorTest {
    private val detector = WrongStartDetector()
    private val accepted = mutableListOf<GpsSample>()

    private fun fix(second: Int, lat: Double, segment: Int = 0) =
        GpsSample(second * 1000L, second * 1000L, lat, 90.4, 5f, null, null, segment)

    private fun feed(sample: GpsSample): List<GpsSample>? {
        val decision = TripMath.filterSample(accepted.lastOrNull(), sample)
        val trueStart = detector.onDecision(accepted, decision)
        if (decision.accepted) accepted += sample
        return trueStart
    }

    @Test
    fun threeFixesThatAgreeReplaceAWrongFirstOne() {
        feed(fix(0, 37.4))
        assertNull(feed(fix(2, 23.7000)))
        assertNull(feed(fix(4, 23.7002)))
        assertEquals(listOf(2000L, 4000L, 6000L), feed(fix(6, 23.7004))?.map { it.elapsedMs })
    }

    @Test
    fun scatteredFixesDoNotReplaceTheFirstOne() {
        feed(fix(0, 23.7))
        listOf(30.0, 40.0, 50.0, 60.0).forEachIndexed { i, lat -> assertNull(feed(fix(2 + 2 * i, lat))) }
    }

    @Test
    fun aGlitchLaterInTheTripDoesNotDropTheTrack() {
        feed(fix(0, 23.7000))
        feed(fix(2, 23.7002))
        (1..5).forEach { assertNull(feed(fix(2 + 2 * it, 37.4 + it * 0.0002))) }
    }

    @Test
    fun aWrongFirstFixAfterAPauseIsReplacedToo() {
        feed(fix(0, 23.7000))
        feed(fix(2, 23.7002))
        feed(fix(100, 37.4, segment = 1))
        feed(fix(102, 23.7100, segment = 1))
        feed(fix(104, 23.7102, segment = 1))
        assertEquals(3, feed(fix(106, 23.7104, segment = 1))?.size)
    }
}
