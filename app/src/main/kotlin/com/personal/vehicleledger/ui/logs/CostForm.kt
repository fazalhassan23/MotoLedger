package com.personal.vehicleledger.ui.logs

import com.personal.vehicleledger.data.SaveCostCommand
import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.CostTemplateEntity
import com.personal.vehicleledger.data.db.OdoObservationEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.pvl.domain.Direction
import com.pvl.domain.toDecimalOrNull
import java.io.Serializable
import java.time.LocalDateTime
import java.time.ZoneId

enum class CostField { AMOUNT, CATEGORY, ODOMETER }

/** What is typed in the cost form right now. [Serializable] so it survives rotation and process death. */
data class CostFormInput(
    val dateTime: LocalDateTime,
    val direction: Direction = Direction.EXPENSE,
    val amount: String = "",
    val categoryId: String? = null,
    val title: String = "",
    val odometer: String = "",
    val vendor: String = "",
    val notes: String = "",
) : Serializable {

    /** One message per field that needs fixing. Empty when the form can be saved. */
    fun errors(): Map<CostField, String> = buildMap {
        if (amount.isBlank() && title.isBlank()) put(CostField.AMOUNT, "Enter the amount. If you don't know it, enter a title.")
        if (amount.isInvalidNumber()) put(CostField.AMOUNT, "Enter a number")
        if (odometer.isInvalidNumber()) put(CostField.ODOMETER, "Enter a number")
        if (categoryId == null) put(CostField.CATEGORY, "Choose a category")
    }

    fun withTemplate(template: CostTemplateEntity): CostFormInput = copy(
        title = template.title,
        categoryId = template.categoryId,
        direction = runCatching { Direction.valueOf(template.direction) }.getOrDefault(Direction.EXPENSE),
        amount = template.amountDecimal ?: amount,
    )

    /** Call only when [errors] is empty. A blank title becomes [categoryName]. */
    fun toCommand(existingId: String?, vehicle: VehicleEntity, categoryName: String, approval: OdometerApproval): SaveCostCommand =
        SaveCostCommand(
            id = existingId,
            vehicleId = vehicle.id,
            categoryId = categoryId ?: error("Category was not validated"),
            title = title.trim().ifEmpty { categoryName },
            localDateTime = dateTime,
            zone = vehicle.timezone,
            odoRaw = odometer.toDecimalOrNull(),
            odoUnit = vehicle.distanceUnitOrKm(),
            amount = amount.toDecimalOrNull(),
            currency = vehicle.currency,
            direction = direction,
            vendor = vendor,
            notes = notes,
            approveOdometerReset = approval == OdometerApproval.RESET,
            resetReason = if (approval == OdometerApproval.RESET) OWNER_CONFIRMED_RESET else null,
            approveLargeOdometerJump = approval == OdometerApproval.LARGE_JUMP,
        )

    companion object {
        private const val serialVersionUID = 1L

        fun forNew(vehicle: VehicleEntity): CostFormInput =
            CostFormInput(dateTime = LocalDateTime.now(ZoneId.of(vehicle.timezone)))

        fun forExisting(entry: CostEntryEntity, odometer: OdoObservationEntity?, vehicle: VehicleEntity): CostFormInput = CostFormInput(
            dateTime = runCatching { LocalDateTime.parse(entry.localDatetime) }
                .getOrElse { LocalDateTime.now(ZoneId.of(vehicle.timezone)) },
            direction = runCatching { Direction.valueOf(entry.direction) }.getOrDefault(Direction.EXPENSE),
            amount = entry.amountDecimal.orEmpty(),
            categoryId = entry.categoryId,
            title = entry.title,
            odometer = odometer?.rawDecimal.orEmpty(),
            vendor = entry.vendor.orEmpty(),
            notes = entry.notes.orEmpty(),
        )

        private fun String.isInvalidNumber(): Boolean = isNotBlank() && (toDecimalOrNull()?.signum() ?: -1) < 0
    }
}
