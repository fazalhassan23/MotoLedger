package com.personal.vehicleledger.ui

import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.data.db.ReminderEntity
import com.personal.vehicleledger.ui.home.openReminders
import com.personal.vehicleledger.ui.home.recentEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class HomeListsTest {
    @Test
    fun `recent entries mix fuel and costs, newest first, up to the limit`() {
        val entries = recentEntries(
            fuels = listOf(fuel("f-new", "2026-12-20T09:00"), fuel("f-old", "2026-12-01T09:00")),
            costs = listOf(cost("c-mid", "2026-12-10T09:00"), cost("c-newest", "2026-12-21T09:00")),
            limit = 3,
        )
        assertEquals(listOf("c-newest", "f-new", "c-mid"), entries.map { it.id })
    }

    @Test
    fun `recent entries keep income apart and unknown amounts unknown`() {
        val (income, expense) = recentEntries(
            fuels = emptyList(),
            costs = listOf(
                cost("income", "2026-12-21T09:00", direction = "INCOME", amount = "700"),
                cost("expense", "2026-12-20T09:00", amount = null),
            ),
        )
        assertEquals(true, income.isIncome)
        assertEquals(false, expense.isIncome)
        assertNull(expense.amount)
    }

    @Test
    fun `open reminders put the most pressing first and leave out completed ones`() {
        val today = LocalDate.of(2026, 12, 22)
        val reminders = listOf(
            reminder("later", "2027-06-01"),
            reminder("done", "2026-12-01", status = "COMPLETED"),
            reminder("overdue", "2026-12-20"),
        )
        assertEquals(listOf("overdue", "later"), openReminders(reminders, today, latestOdoM = null).map { it.first.id })
    }

    private fun fuel(id: String, at: String) = FuelEntryEntity(
        id = id, vehicleId = "v", tankId = "t", odoId = "o-$id", localDatetime = at, zone = "Asia/Dhaka",
        timePrecision = "MINUTE", fuelType = "PETROL", quantityDecimal = "4", quantityUnit = "L",
        originalQuantity = "4", originalUnit = "L", currency = "BDT", fillKind = "FULL", createdMs = 0, updatedMs = 0,
    )

    private fun cost(id: String, at: String, direction: String = "EXPENSE", amount: String? = "60") = CostEntryEntity(
        id = id, vehicleId = "v", categoryId = "c", title = id, localDatetime = at, zone = "Asia/Dhaka",
        timePrecision = "MINUTE", amountDecimal = amount, currency = "BDT", direction = direction,
        status = "ACTUAL", createdMs = 0, updatedMs = 0,
    )

    private fun reminder(id: String, dueDate: String, status: String = "ACTIVE") = ReminderEntity(
        id = id, vehicleId = "v", title = id, dueDate = dueDate, status = status, createdMs = 0, updatedMs = 0,
    )
}
