package com.personal.vehicleledger.ui.vehicle

import com.personal.vehicleledger.data.AppPreferences
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.personal.vehicleledger.data.toLocalDateOrNull
import com.pvl.domain.DistanceUnit
import com.pvl.domain.FuelFamily
import com.pvl.domain.toDecimalOrNull
import java.io.Serializable
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Year
import java.util.Currency

/** A vehicle that passed validation and is ready to store. Null means the person left it out. */
data class VehicleDraft(
    val name: String,
    val kind: String,
    val fuelFamily: FuelFamily,
    val currency: String,
    val distanceUnit: DistanceUnit,
    val odometer: BigDecimal?,
    val capacity: BigDecimal?,
    val reserve: BigDecimal?,
    val make: String?,
    val model: String?,
    val year: Int?,
    val plate: String?,
    val vin: String?,
    val insuranceRef: String?,
    val purchasePrice: BigDecimal?,
    val purchaseDate: String?,
    val resaleValue: BigDecimal?,
)

enum class VehicleField { NAME, CURRENCY, ODOMETER, CAPACITY, RESERVE, YEAR, PURCHASE_PRICE, PURCHASE_DATE, RESALE }

/** What is typed in the form right now. [Serializable] so it survives rotation and process death. */
data class VehicleFormInput(
    val name: String = "",
    val kind: String = "CAR",
    val fuelFamily: FuelFamily = FuelFamily.PETROL,
    val currency: String = "",
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val odometer: String = "",
    val capacity: String = "",
    val reserve: String = "",
    val make: String = "",
    val model: String = "",
    val year: String = "",
    val plate: String = "",
    val vin: String = "",
    val insuranceRef: String = "",
    val purchasePrice: String = "",
    val purchaseDate: String = "",
    val resaleValue: String = "",
) : Serializable {

    /** One message per field that needs fixing. Empty when the form can be saved. */
    fun errors(currentYear: Int = Year.now().value): Map<VehicleField, String> = buildMap {
        if (name.isBlank()) put(VehicleField.NAME, "Enter a name")
        if (!isCurrencyCode(currency)) put(VehicleField.CURRENCY, "Use a code like USD or BDT")
        listOf(
            VehicleField.ODOMETER to odometer,
            VehicleField.CAPACITY to capacity,
            VehicleField.RESERVE to reserve,
            VehicleField.PURCHASE_PRICE to purchasePrice,
            VehicleField.RESALE to resaleValue,
        ).forEach { (field, text) ->
            if (text.isNotBlank() && (text.toDecimalOrNull()?.signum() ?: -1) < 0) put(field, "Enter a number")
        }
        val typedCapacity = capacity.toDecimalOrNull()
        val typedReserve = reserve.toDecimalOrNull()
        if (typedCapacity != null && typedReserve != null && typedReserve > typedCapacity) {
            put(VehicleField.RESERVE, "Must be less than the tank size")
        }
        if (year.isNotBlank() && year.trim().toIntOrNull() !in OLDEST_MODEL_YEAR..currentYear + 1) {
            put(VehicleField.YEAR, "Enter a year like $currentYear")
        }
        if (purchaseDate.isNotBlank() && parsedPurchaseDate() == null) {
            put(VehicleField.PURCHASE_DATE, "Pick a date from the calendar")
        }
    }

    /** Call only when [errors] is empty. */
    fun toDraft(): VehicleDraft = VehicleDraft(
        name = name.trim(),
        kind = kind,
        fuelFamily = fuelFamily,
        currency = currency.trim().uppercase(),
        distanceUnit = distanceUnit,
        odometer = odometer.toDecimalOrNull(),
        capacity = capacity.toDecimalOrNull(),
        reserve = reserve.toDecimalOrNull(),
        make = make.orNullIfBlank(),
        model = model.orNullIfBlank(),
        year = year.trim().toIntOrNull(),
        plate = plate.orNullIfBlank(),
        vin = vin.orNullIfBlank(),
        insuranceRef = insuranceRef.orNullIfBlank(),
        purchasePrice = purchasePrice.toDecimalOrNull(),
        purchaseDate = parsedPurchaseDate()?.toString(),
        resaleValue = resaleValue.toDecimalOrNull(),
    )

    private fun parsedPurchaseDate(): LocalDate? = purchaseDate.trim().toLocalDateOrNull()

    companion object {
        private const val serialVersionUID = 1L
        private const val OLDEST_MODEL_YEAR = 1885

        fun forNew(prefs: AppPreferences): VehicleFormInput = VehicleFormInput(
            currency = prefs.defaultCurrency,
            distanceUnit = runCatching { DistanceUnit.valueOf(prefs.defaultDistanceUnit) }.getOrDefault(DistanceUnit.KM),
        )

        fun forExisting(vehicle: VehicleEntity): VehicleFormInput = VehicleFormInput(
            name = vehicle.name,
            kind = vehicle.kind,
            currency = vehicle.currency,
            distanceUnit = vehicle.distanceUnitOrKm(),
            make = vehicle.make.orEmpty(),
            model = vehicle.model.orEmpty(),
            year = vehicle.modelYear?.toString().orEmpty(),
            plate = vehicle.plate.orEmpty(),
            vin = vehicle.vin.orEmpty(),
            insuranceRef = vehicle.insuranceRef.orEmpty(),
            purchasePrice = vehicle.purchasePriceDecimal.orEmpty(),
            purchaseDate = vehicle.purchaseDate.orEmpty(),
            resaleValue = vehicle.resaleValueDecimal.orEmpty(),
        )

        private fun isCurrencyCode(text: String): Boolean =
            runCatching { Currency.getInstance(text.trim().uppercase()) }.isSuccess

        private fun String.orNullIfBlank(): String? = trim().ifEmpty { null }
    }
}
