package com.personal.vehicleledger.ui

import com.personal.vehicleledger.ui.more.RecurringCostField
import com.personal.vehicleledger.ui.more.RecurringCostInput
import com.personal.vehicleledger.ui.more.ReminderField
import com.personal.vehicleledger.ui.more.ReminderInput
import com.personal.vehicleledger.ui.more.ServiceField
import com.personal.vehicleledger.ui.more.ServiceInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderInputsTest {
    private val cost = RecurringCostInput(firstDate = "2026-12-23", categoryId = "cat_other", title = "Insurance")

    @Test
    fun aReminderNeedsATitleAndSomethingToBeDueAt() {
        assertEquals(setOf(ReminderField.TITLE, ReminderField.DUE_ODOMETER), ReminderInput().errors().keys)
        assertEquals(emptyMap<ReminderField, String>(), ReminderInput(title = "Oil", dueOdometer = "12,000").errors())
        assertEquals(emptyMap<ReminderField, String>(), ReminderInput(title = "Oil", dueDate = "2027-03-23").errors())
    }

    @Test
    fun repeatsMustBeAboveZero() {
        val input = ReminderInput(title = "Oil", dueDate = "2027-03-23", repeatMonths = "0", repeatDistance = "0")
        assertEquals(setOf(ReminderField.REPEAT_MONTHS, ReminderField.REPEAT_DISTANCE), input.errors().keys)
    }

    @Test
    fun aRecurringCostRepeatsByMonthsOrDaysButNotBoth() {
        assertEquals(1 to null, cost.intervalMonths to cost.intervalDays)
        assertEquals(null to 10, cost.copy(everyDays = true, interval = "10").let { it.intervalMonths to it.intervalDays })
    }

    @Test
    fun aRecurringCostWithoutAnAmountIsUnknownNotZero() {
        assertEquals(emptyMap<RecurringCostField, String>(), cost.errors())
        assertNull(cost.amountOrNull)
        assertEquals(setOf(RecurringCostField.AMOUNT, RecurringCostField.INTERVAL), cost.copy(amount = "x", interval = "0").errors().keys)
    }

    @Test
    fun aServiceNeedsOnlyItsDate() {
        assertEquals(emptyMap<ServiceField, String>(), ServiceInput("2026-12-23").errors())
        assertEquals(setOf(ServiceField.DATE, ServiceField.ODOMETER), ServiceInput("", odometer = "x").errors().keys)
    }
}
