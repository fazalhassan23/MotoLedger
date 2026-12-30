package com.personal.vehicleledger.ui.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleFormInputTest {
    private val valid = VehicleFormInput(name = " My car ", currency = "usd")

    @Test
    fun onlyNameAndCurrencyAreNeeded() {
        assertTrue(valid.errors(2026).isEmpty())
        assertEquals(setOf(VehicleField.NAME, VehicleField.CURRENCY), VehicleFormInput().errors(2026).keys)
    }

    @Test
    fun blankFieldsStayUnknownInsteadOfBecomingZero() {
        val draft = valid.toDraft()
        assertEquals("My car", draft.name)
        assertEquals("USD", draft.currency)
        assertNull(draft.odometer)
        assertNull(draft.capacity)
        assertNull(draft.year)
        assertNull(draft.make)
    }

    @Test
    fun badNumbersAreReportedInsteadOfDropped() {
        val bad = valid.copy(odometer = "12k", capacity = "-5", year = "26", purchaseDate = "yesterday", currency = "XQZ")
        assertEquals(
            setOf(VehicleField.ODOMETER, VehicleField.CAPACITY, VehicleField.YEAR, VehicleField.PURCHASE_DATE, VehicleField.CURRENCY),
            bad.errors(2026).keys,
        )
    }

    @Test
    fun reserveCannotExceedTheTank() {
        assertEquals(setOf(VehicleField.RESERVE), valid.copy(capacity = "12", reserve = "13").errors(2026).keys)
        assertTrue(valid.copy(capacity = "12", reserve = "2").errors(2026).isEmpty())
    }
}
