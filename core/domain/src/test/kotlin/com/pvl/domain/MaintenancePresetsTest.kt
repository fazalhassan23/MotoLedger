package com.pvl.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MaintenancePresetsTest {

    @Test
    fun `curated motorcycle and car presets have valid positive intervals`() {
        VehiclePresetType.entries.forEach { type ->
            val list = MaintenancePresets.forType(type)
            assertTrue(list.isNotEmpty())
            list.forEach { preset ->
                val hasDistance = (preset.repeatDistanceKm ?: 0L) > 0L
                val hasMonths = (preset.repeatMonths ?: 0) > 0
                assertTrue("Preset ${preset.title} must have a positive interval", hasDistance || hasMonths)
            }
        }
    }

    @Test
    fun `computeNextDue calculates dual triggers when odometer is known and preserves null when unknown`() {
        val today = LocalDate.of(2026, 6, 1)
        val oil = MaintenancePresets.forType(VehiclePresetType.MOTORCYCLE).first { it.title == "Engine Oil & Filter" }

        val known = MaintenancePresets.computeNextDue(oil, today, currentOdoM = 12_500_000L)
        assertEquals(LocalDate.of(2026, 9, 1), known.dueDate)
        assertEquals(14_500_000L, known.dueOdoM)
        assertEquals(2_000_000L, known.repeatDistanceM)
        assertEquals(3, known.repeatMonths)

        val unknownOdo = MaintenancePresets.computeNextDue(oil, today, currentOdoM = null)
        assertEquals(LocalDate.of(2026, 9, 1), unknownOdo.dueDate)
        assertNull(unknownOdo.dueOdoM)
    }
}
