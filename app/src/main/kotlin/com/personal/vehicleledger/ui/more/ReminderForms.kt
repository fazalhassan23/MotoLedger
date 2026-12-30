package com.personal.vehicleledger.ui.more

import com.personal.vehicleledger.data.db.CostTemplateEntity
import com.personal.vehicleledger.data.db.ReminderEntity
import com.pvl.domain.Direction
import com.pvl.domain.DistanceUnit
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import java.io.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

// What is typed in the reminder forms right now. Serializable, so it survives rotation, app lock and process death.

enum class ReminderField { TITLE, DUE_DATE, DUE_ODOMETER, REPEAT_MONTHS, REPEAT_DISTANCE }

data class ReminderInput(
    val title: String = "",
    val dueDate: String = "",
    val dueOdometer: String = "",
    val repeatMonths: String = "",
    val repeatDistance: String = "",
    val note: String = "",
) : Serializable {

    val dueDateOrNull: LocalDate? get() = dueDate.toDateOrNull()
    val repeatMonthsOrNull: Int? get() = repeatMonths.trim().toIntOrNull()

    /** One message per field that needs fixing. Empty when the form can be saved. */
    fun errors(): Map<ReminderField, String> = buildMap {
        if (title.isBlank()) put(ReminderField.TITLE, "Enter a title")
        if (dueDate.isBlank() && dueOdometer.isBlank()) put(ReminderField.DUE_ODOMETER, "Enter a due date or an odometer reading")
        if (dueDate.isNotBlank() && dueDateOrNull == null) put(ReminderField.DUE_DATE, "Pick a date")
        if (dueOdometer.isNotNumber()) put(ReminderField.DUE_ODOMETER, "Enter a number")
        if (repeatMonths.isNotBlank() && (repeatMonthsOrNull ?: 0) <= 0) put(ReminderField.REPEAT_MONTHS, "Enter whole months")
        if (repeatDistance.isNotBlank() && (repeatDistance.toDecimalOrNull()?.signum() ?: 0) <= 0) {
            put(ReminderField.REPEAT_DISTANCE, "Enter a number above 0")
        }
    }

    companion object {
        fun forNew(today: LocalDate) = ReminderInput(dueDate = today.plusMonths(3).toString(), repeatMonths = "6")

        fun forExisting(reminder: ReminderEntity, unit: DistanceUnit) = ReminderInput(
            title = reminder.title,
            dueDate = reminder.dueDate.orEmpty(),
            dueOdometer = reminder.dueOdoM.inUnit(unit),
            repeatMonths = reminder.repeatMonths?.toString().orEmpty(),
            repeatDistance = reminder.repeatDistanceM.inUnit(unit),
            note = reminder.note.orEmpty(),
        )
    }
}

enum class RecurringCostField { TITLE, AMOUNT, FIRST_DATE, INTERVAL }

data class RecurringCostInput(
    val firstDate: String,
    val categoryId: String,
    val title: String = "",
    val direction: Direction = Direction.EXPENSE,
    val amount: String = "",
    val everyDays: Boolean = false,
    val interval: String = "1",
    val autoPost: Boolean = false,
) : Serializable {

    val firstDateOrNull: LocalDate? get() = firstDate.toDateOrNull()

    /** Null when left blank: the amount is then unknown, not zero. */
    val amountOrNull: BigDecimal? get() = amount.toDecimalOrNull()
    val intervalMonths: Int? get() = if (everyDays) null else interval.trim().toIntOrNull()
    val intervalDays: Int? get() = if (everyDays) interval.trim().toIntOrNull() else null

    /** One message per field that needs fixing. Empty when the form can be saved. */
    fun errors(): Map<RecurringCostField, String> = buildMap {
        if (title.isBlank()) put(RecurringCostField.TITLE, "Enter a title")
        if (amount.isNotNumber()) put(RecurringCostField.AMOUNT, "Enter a number")
        if (firstDateOrNull == null) put(RecurringCostField.FIRST_DATE, "Pick a date")
        if ((interval.trim().toIntOrNull() ?: 0) <= 0) put(RecurringCostField.INTERVAL, "Enter a whole number")
    }

    companion object {
        fun forExisting(template: CostTemplateEntity) = RecurringCostInput(
            firstDate = template.anchorDate,
            categoryId = template.categoryId,
            title = template.title,
            direction = runCatching { Direction.valueOf(template.direction) }.getOrDefault(Direction.EXPENSE),
            amount = template.amountDecimal.orEmpty(),
            everyDays = template.intervalDays != null && template.intervalMonths == null,
            interval = (template.intervalDays ?: template.intervalMonths ?: 1).toString(),
            autoPost = template.autoPost == 1,
        )
    }
}

enum class ServiceField { DATE, ODOMETER, AMOUNT }

data class ServiceInput(
    val date: String,
    val odometer: String = "",
    val amount: String = "",
    val vendor: String = "",
    val notes: String = "",
) : Serializable {

    val dateOrNull: LocalDate? get() = date.toDateOrNull()

    /** One message per field that needs fixing. Empty when the form can be saved. */
    fun errors(): Map<ServiceField, String> = buildMap {
        if (dateOrNull == null) put(ServiceField.DATE, "Pick a date")
        if (odometer.isNotNumber()) put(ServiceField.ODOMETER, "Enter a number")
        if (amount.isNotNumber()) put(ServiceField.AMOUNT, "Enter a number")
    }
}

internal fun Long?.inUnit(unit: DistanceUnit): String =
    this?.let { unit.fromMetres(it).setScale(1, RoundingMode.HALF_EVEN).plain() }.orEmpty()

private fun String.toDateOrNull(): LocalDate? = runCatching { LocalDate.parse(trim()) }.getOrNull()

/** Blank is fine: the number is then unknown. */
private fun String.isNotNumber(): Boolean = isNotBlank() && (toDecimalOrNull()?.signum() ?: -1) < 0
