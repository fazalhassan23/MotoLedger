package com.personal.vehicleledger.ui

import com.personal.vehicleledger.ui.components.chartAxis
import com.personal.vehicleledger.ui.components.chartLabels
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartAxisTest {
    @Test
    fun `bars start at zero so their lengths are comparable`() {
        val axis = chartAxis(listOf(1_700.0, 14_125.0), startAtZero = true)
        assertEquals(0.0, axis.bottom, 0.0)
        assertEquals(14_125.0, axis.top, 0.0)
    }

    @Test
    fun `bars of zero do not produce an empty axis`() {
        assertEquals(0f, chartAxis(listOf(0.0, 0.0), startAtZero = true).fraction(0.0), 0f)
    }

    @Test
    fun `a flat line runs through the middle`() {
        val axis = chartAxis(listOf(125.0, 125.0), startAtZero = false)
        assertEquals(0.5f, axis.fraction(125.0), 0.001f)
    }

    @Test
    fun `lines keep only labels that match evenly spaced points`() {
        assertEquals(listOf("a", "c", "e"), chartLabels(listOf("a", "b", "c", "d", "e"), isBar = false))
        assertEquals(listOf("a", "d"), chartLabels(listOf("a", "b", "c", "d"), isBar = false))
        assertEquals(listOf("a", "b", "c", "d"), chartLabels(listOf("a", "b", "c", "d"), isBar = true))
    }
}
