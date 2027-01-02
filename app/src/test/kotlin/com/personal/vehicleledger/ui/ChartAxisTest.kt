package com.personal.vehicleledger.ui

import com.personal.vehicleledger.ui.components.chartAxis
import com.personal.vehicleledger.ui.components.chartLabels
import com.personal.vehicleledger.ui.components.chartLineIndices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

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

    @Test
    fun `a short line keeps every point`() {
        assertEquals(listOf(0, 1, 2, 3), chartLineIndices(listOf(5.0, 1.0, 9.0, 2.0), columns = 100))
    }

    @Test
    fun `a long line keeps its ends and every column's lowest and highest value`() {
        val random = Random(7)
        val values = List(5_400) { random.nextGaussian() }
        val kept = chartLineIndices(values, columns = 400)
        assertTrue("kept ${kept.size}", kept.size <= 802)
        assertEquals(kept.sorted(), kept)
        assertEquals(0, kept.first())
        assertEquals(values.lastIndex, kept.last())
        for (column in 0 until 400) {
            val inColumn = (column * 5_400 / 400) until ((column + 1) * 5_400 / 400)
            val keptValues = kept.filter { it in inColumn }.map { values[it] }
            assertEquals(inColumn.minOf { values[it] }, keptValues.min(), 0.0)
            assertEquals(inColumn.maxOf { values[it] }, keptValues.max(), 0.0)
        }
    }
}
