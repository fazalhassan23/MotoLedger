package com.personal.vehicleledger.ui.logs

import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.data.db.OdoObservationEntity
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.data.displayQuantityUnit
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.personal.vehicleledger.data.fuelFamilyOrPetrol
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.PriceMath
import com.pvl.domain.QuantityUnit
import com.pvl.domain.ReceiptParser
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import java.io.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.ZoneId

enum class FuelField { ODOMETER, QUANTITY, UNIT_PRICE, PAID, DISCOUNT, EXCLUDED, BEFORE_LEVEL, AFTER_LEVEL }

/** What is typed in the fuel form right now. [Serializable] so it survives rotation and process death. */
data class FuelFormInput(
    val tankId: String,
    val fuelFamily: FuelFamily,
    val dateTime: LocalDateTime,
    val odometer: String = "",
    val quantity: String = "",
    val unitPrice: String = "",
    /** False while [unitPrice] is only carried over from the last fill-up. */
    val unitPriceTyped: Boolean = false,
    val paid: String = "",
    val discount: String = "",
    val fillKind: FillKind = FillKind.FULL,
    val missedPrevious: Boolean = false,
    val excluded: String = "",
    val beforeLevel: String = "",
    val afterLevel: String = "",
    val station: String = "",
    val city: String = "",
    val notes: String = "",
    val weatherId: String? = null,
) : Serializable {

    val hasExtraDetails: Boolean
        get() = discount.isNotBlank() || missedPrevious || excluded.isNotBlank() || city.isNotBlank() || weatherId != null

    /** Fills in whichever of amount, price and total was left out. A total beats a carried-over price. */
    fun resolvePrice(currency: String): PriceMath.Resolution {
        val typedQuantity = quantity.toDecimalOrNull()
        val typedPaid = paid.toDecimalOrNull()
        val ignoreCarriedPrice = !unitPriceTyped && typedQuantity != null && typedPaid != null
        return PriceMath.resolve(
            quantity = typedQuantity,
            unitPrice = if (ignoreCarriedPrice) null else unitPrice.toDecimalOrNull(),
            paid = typedPaid,
            currency = currency,
            discount = discount.toDecimalOrNull(),
        )
    }

    /** One message per field that needs fixing. Empty when the form can be saved. */
    fun errors(currency: String): Map<FuelField, String> = buildMap {
        listOf(
            FuelField.ODOMETER to odometer,
            FuelField.QUANTITY to quantity,
            FuelField.UNIT_PRICE to unitPrice,
            FuelField.PAID to paid,
            FuelField.DISCOUNT to discount,
            FuelField.EXCLUDED to excluded,
            FuelField.BEFORE_LEVEL to beforeLevel,
            FuelField.AFTER_LEVEL to afterLevel,
        ).forEach { (field, text) ->
            if (text.isNotBlank() && (text.toDecimalOrNull()?.signum() ?: -1) < 0) put(field, "Enter a number")
        }
        if (odometer.isBlank()) put(FuelField.ODOMETER, "Enter the odometer reading")
        if (FuelField.QUANTITY !in this && (resolvePrice(currency).quantity?.signum() ?: 0) <= 0) {
            put(FuelField.QUANTITY, "Enter how much you added")
        }
    }

    /**
     * True once something would be lost by leaving. On a new entry the prefilled price and the
     * default tank do not count, because the person did not type them.
     */
    fun hasEditsSince(initial: FuelFormInput, isNew: Boolean): Boolean {
        val typed = if (!isNew) this else copy(
            tankId = initial.tankId,
            fuelFamily = initial.fuelFamily,
            unitPrice = if (unitPriceTyped) unitPrice else initial.unitPrice,
        )
        return typed != initial
    }

    /** Takes over what was read from a receipt, in the tank's [unit]. What is missing stays as typed. */
    fun withReceipt(found: ReceiptParser.Candidates, unit: QuantityUnit): FuelFormInput {
        val amount = receiptAmountIn(unit, found)
        return copy(
            quantity = amount?.quantity?.plain() ?: quantity,
            unitPrice = amount?.unitPrice?.plain() ?: unitPrice,
            unitPriceTyped = unitPriceTyped || amount?.unitPrice != null,
            paid = found.total?.plain() ?: paid,
            station = station.ifBlank { found.stationLine.orEmpty() },
            odometer = odometer.ifBlank { found.odometer?.plain().orEmpty() },
        )
    }

    /** Call only when [errors] is empty. */
    fun toCommand(existingId: String?, vehicle: VehicleEntity, tank: TankEntity?, approval: OdometerApproval): SaveFuelCommand {
        val price = resolvePrice(vehicle.currency)
        val distanceUnit = vehicle.distanceUnitOrKm()
        return SaveFuelCommand(
            id = existingId,
            vehicleId = vehicle.id,
            tankId = tank?.id.orEmpty(),
            localDateTime = dateTime,
            zone = vehicle.timezone,
            odoRaw = odometer.toDecimalOrNull() ?: error("Odometer was not validated"),
            odoUnit = distanceUnit,
            fuelType = fuelFamily,
            quantity = price.quantity ?: error("Quantity was not validated"),
            quantityUnit = tank.displayQuantityUnit(),
            unitPrice = price.unitPrice,
            paid = price.paid,
            discount = discount.toDecimalOrNull(),
            discountInput = discount.toDecimalOrNull(),
            currency = vehicle.currency,
            fillKind = fillKind,
            missedPrevious = missedPrevious,
            excludedDistanceM = excluded.toDecimalOrNull()?.let(distanceUnit::toMetres) ?: 0L,
            beforeLevel = beforeLevel.toDecimalOrNull(),
            afterLevel = afterLevel.toDecimalOrNull(),
            stationLabel = station,
            city = city,
            weatherId = weatherId,
            notes = notes,
            approveOdometerReset = approval == OdometerApproval.RESET,
            resetReason = if (approval == OdometerApproval.RESET) OWNER_CONFIRMED_RESET else null,
            approveLargeOdometerJump = approval == OdometerApproval.LARGE_JUMP,
        )
    }

    companion object {
        private const val serialVersionUID = 1L

        fun forNew(vehicle: VehicleEntity, tank: TankEntity?, fuels: List<FuelEntryEntity>): FuelFormInput = FuelFormInput(
            tankId = tank?.id.orEmpty(),
            fuelFamily = tank.fuelFamilyOrPetrol(),
            dateTime = LocalDateTime.now(ZoneId.of(vehicle.timezone)),
            unitPrice = fuelUnitPricePrefill(null, fuels, tank?.id.orEmpty(), tank.displayQuantityUnit()),
        )

        fun forExisting(
            entry: FuelEntryEntity,
            odometer: OdoObservationEntity?,
            vehicle: VehicleEntity,
            tank: TankEntity?,
        ): FuelFormInput {
            val unit = tank.displayQuantityUnit()
            return FuelFormInput(
                tankId = entry.tankId,
                fuelFamily = runCatching { FuelFamily.valueOf(entry.fuelType) }.getOrElse { tank.fuelFamilyOrPetrol() },
                dateTime = runCatching { LocalDateTime.parse(entry.localDatetime) }
                    .getOrElse { LocalDateTime.now(ZoneId.of(vehicle.timezone)) },
                odometer = odometer?.rawDecimal.orEmpty(),
                quantity = entry.quantityIn(unit),
                unitPrice = fuelUnitPricePrefill(entry, emptyList(), entry.tankId, unit),
                unitPriceTyped = true,
                paid = entry.paidDecimal.orEmpty(),
                discount = entry.discountInputDecimal.orEmpty(),
                fillKind = runCatching { FillKind.valueOf(entry.fillKind) }.getOrDefault(FillKind.FULL),
                missedPrevious = entry.missedPrevious == 1,
                excluded = if (entry.excludedDistanceM > 0) {
                    vehicle.distanceUnitOrKm().fromMetres(entry.excludedDistanceM).rounded(decimals = 3)
                } else {
                    ""
                },
                beforeLevel = entry.beforeLevelDecimal?.toDecimalOrNull()?.let { unit.fromCanonical(it).rounded() }.orEmpty(),
                afterLevel = entry.afterLevelDecimal?.toDecimalOrNull()?.let { unit.fromCanonical(it).rounded() }.orEmpty(),
                station = entry.stationLabel.orEmpty(),
                city = entry.city.orEmpty(),
                notes = entry.notes.orEmpty(),
                weatherId = entry.weatherId,
            )
        }

        /** The amount as typed, or converted when the tank's unit was changed after the entry was saved. */
        private fun FuelEntryEntity.quantityIn(unit: QuantityUnit): String =
            if (originalUnit == unit.name) {
                originalQuantity
            } else {
                quantityDecimal.toDecimalOrNull()?.let { unit.fromCanonical(it).rounded() } ?: originalQuantity
            }
    }
}

internal data class ReceiptAmount(val quantity: BigDecimal?, val unitPrice: BigDecimal?)

/**
 * Amount and price of a receipt in the tank's [unit]. Null when they can't be converted, such as
 * kilograms for a tank in litres. Without a printed unit the numbers are taken as they are.
 */
internal fun receiptAmountIn(unit: QuantityUnit, found: ReceiptParser.Candidates): ReceiptAmount? {
    val printed = found.unit?.toQuantityUnit(vehicleUnit = unit) ?: unit
    return when {
        printed == unit -> ReceiptAmount(found.quantity, found.unitPrice)
        printed.dimension != unit.dimension -> null
        else -> ReceiptAmount(
            quantity = found.quantity?.let { unit.fromCanonical(printed.canonical(it)).roundedTo(4) },
            unitPrice = found.unitPrice?.let { unit.priceFromCanonical(printed.pricePerCanonical(it)).roundedTo(4) },
        )
    }
}

internal const val OWNER_CONFIRMED_RESET = "OWNER_CONFIRMED_RESET"

private fun BigDecimal.roundedTo(decimals: Int): BigDecimal = setScale(decimals, RoundingMode.HALF_EVEN).stripTrailingZeros()

private fun BigDecimal.rounded(decimals: Int = 4): String = roundedTo(decimals).plain()

/** Price to start the form with: the entry's own when editing, otherwise the tank's most recent one. */
internal fun fuelUnitPricePrefill(
    existing: FuelEntryEntity?,
    fuels: List<FuelEntryEntity>,
    tankId: String,
    displayUnit: QuantityUnit = QuantityUnit.L,
): String {
    val rawCanonical = if (existing != null) existing.unitPriceDecimal
    else fuels.firstOrNull { it.tankId == tankId && it.unitPriceDecimal != null }?.unitPriceDecimal
    val dec = rawCanonical?.toDecimalOrNull() ?: return rawCanonical.orEmpty()
    return if (displayUnit.toCanonical.compareTo(BigDecimal.ONE) == 0) {
        dec.plain()
    } else {
        displayUnit.priceFromCanonical(dec).setScale(4, RoundingMode.HALF_EVEN).plain()
    }
}
