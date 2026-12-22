package com.personal.vehicleledger.ui

import com.personal.vehicleledger.ui.components.formatDay
import com.personal.vehicleledger.ui.components.formatDayTime
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatDistancePlain
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.components.humanizeFuel
import com.pvl.domain.DistanceUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

class FormattingTest {
    private val today = LocalDate.of(2026, 12, 22)

    @Test
    fun `money is grouped and shows both decimals only when there is a fraction`() {
        assertEquals("8,700 BDT", formatMoney("8700", "BDT"))
        assertEquals("612.50 BDT", formatMoney("612.5", "BDT"))
        assertEquals("-1,234,567.89 BDT", formatMoney(BigDecimal("-1234567.891"), "BDT"))
    }

    @Test
    fun `unknown money is never shown as zero`() {
        assertEquals("Unknown", formatMoney(null as String?, "BDT"))
        assertEquals("0 BDT", formatMoney("0", "BDT"))
    }

    @Test
    fun `privacy mode hides money, including unknown amounts`() {
        assertEquals("••• BDT", formatMoney("8700", "BDT", privacyMode = true))
        assertEquals("••• BDT", formatMoney(null as String?, "BDT", privacyMode = true))
    }

    @Test
    fun `distance is grouped on screen but not in exports`() {
        assertEquals("6,436.5 km", formatDistance(6_436_500, DistanceUnit.KM))
        assertEquals("6436.5 km", formatDistancePlain(6_436_500, DistanceUnit.KM))
    }

    @Test
    fun `dates show the year only when it is not the current one`() {
        assertEquals("19 Dec", formatDay("2026-12-19", Locale.ENGLISH, today))
        assertEquals("19 Dec 2025", formatDay("2025-12-19T10:00", Locale.ENGLISH, today))
        assertEquals("19 Dec, 09:12", formatDayTime("2026-12-19T09:12:00", Locale.ENGLISH, today))
    }

    @Test
    fun `an unreadable date is shown as stored`() {
        assertEquals("sometime", formatDay("sometime", Locale.ENGLISH, today))
        assertEquals("sometime", formatDayTime("sometime", Locale.ENGLISH, today))
    }

    @Test
    fun `stored codes become words but fuel acronyms stay`() {
        assertEquals("Not set", humanizeCode("NOT_SET"))
        assertEquals("Petrol", humanizeFuel("PETROL"))
        assertEquals("CNG", humanizeFuel("CNG"))
    }
}
