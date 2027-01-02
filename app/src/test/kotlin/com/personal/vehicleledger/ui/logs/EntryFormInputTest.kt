package com.personal.vehicleledger.ui.logs

import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainError
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import com.pvl.domain.ReceiptParser
import com.pvl.domain.describe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime

class EntryFormInputTest {
    private val time = LocalDateTime.of(2026, 6, 1, 9, 0)
    private val vehicle = VehicleEntity(
        id = "v", name = "Car", kind = "CAR", currency = "USD", distanceUnit = "MI", timezone = "UTC", createdMs = 1, updatedMs = 1,
    )
    private val litreTank = TankEntity(
        id = "t", vehicleId = "v", slot = 1, name = "Main", fuelFamily = "PETROL", dimension = "VOLUME", canonicalUnit = "L",
        displayUnit = "L", economyUnit = "KM_PER_L",
    )
    private val fuel = FuelFormInput(tankId = "t", fuelFamily = FuelFamily.PETROL, dateTime = time)
    private val cost = CostFormInput(dateTime = time)

    @Test
    fun carriedOverPriceIsNotAnEdit() {
        val initial = fuel.copy(unitPrice = "125")
        assertFalse(initial.hasEditsSince(initial, isNew = true))
        assertFalse(initial.copy(tankId = "t2", unitPrice = "90").hasEditsSince(initial, isNew = true))
        assertTrue(initial.copy(unitPrice = "130", unitPriceTyped = true).hasEditsSince(initial, isNew = true))
        assertTrue(initial.copy(odometer = "1").hasEditsSince(initial, isNew = true))
    }

    @Test
    fun totalBeatsACarriedOverPriceButNotATypedOne() {
        val entry = fuel.copy(quantity = "10", unitPrice = "100", paid = "1200")
        assertEquals(0, BigDecimal("120").compareTo(entry.resolvePrice("BDT").unitPrice))
        assertTrue(entry.copy(unitPriceTyped = true).resolvePrice("BDT").conflict)
    }

    @Test
    fun receiptInLitresIsConvertedForATankInGallons() {
        val receipt = ReceiptParser.parse("Octane 12.50 L\nRate 125.00 /L\nTOTAL 1562.50")
        val filled = fuel.withReceipt(receipt, QuantityUnit.US_GAL)
        assertEquals("3.3022", filled.quantity)
        assertEquals("473.1765", filled.unitPrice)
        assertEquals("1562.5", filled.paid)
        assertFalse(filled.resolvePrice("BDT").conflict)
        assertEquals("12.5", fuel.withReceipt(receipt, QuantityUnit.L).quantity)
    }

    @Test
    fun receiptInGallonsFollowsAGallonTankAndConvertsForALitreTank() {
        val receipt = ReceiptParser.parse("GALLONS: 10.000\nPRICE 3.499/GAL\nTOTAL 34.99")
        assertEquals("10", fuel.withReceipt(receipt, QuantityUnit.UK_GAL).quantity)
        assertEquals("37.8541", fuel.withReceipt(receipt, QuantityUnit.L).quantity)
    }

    @Test
    fun receiptInAUnitTheTankCannotUseKeepsWhatWasTyped() {
        val receipt = ReceiptParser.parse("8 kg\nRate 60.00\nTotal 480.00")
        val filled = fuel.copy(quantity = "7").withReceipt(receipt, QuantityUnit.L)
        assertEquals("7", filled.quantity)
        assertEquals("480", filled.paid)
    }

    @Test
    fun fuelNeedsAnOdometerAndAnAmountThatCanBeWorkedOut() {
        assertEquals(setOf(FuelField.ODOMETER, FuelField.QUANTITY), fuel.errors("BDT").keys)
        assertTrue(fuel.copy(odometer = "100", unitPrice = "100", paid = "500").errors("BDT").isEmpty())
        assertEquals(setOf(FuelField.QUANTITY), fuel.copy(odometer = "100", quantity = "ten").errors("BDT").keys)
        assertEquals(setOf(FuelField.QUANTITY), fuel.copy(odometer = "100", quantity = "0").errors("BDT").keys)
    }

    @Test
    fun excludedDistanceSurvivesEditingOnAMileVehicle() {
        val tenMiles = DistanceUnit.MI.toMetres(BigDecimal.TEN)
        val input = FuelFormInput.forExisting(savedFuel(excludedDistanceM = tenMiles), null, vehicle, litreTank)
        assertEquals("10", input.excluded)
        val saved = input.copy(odometer = "100").toCommand("f", vehicle, litreTank, OdometerApproval.NONE)
        assertEquals(tenMiles, saved.excludedDistanceM)
    }

    @Test
    fun amountIsConvertedWhenTheTankUnitChangedAfterSaving() {
        val gallonTank = litreTank.copy(displayUnit = "US_GAL")
        assertEquals("40", FuelFormInput.forExisting(savedFuel(), null, vehicle, litreTank).quantity)
        assertEquals("10.5669", FuelFormInput.forExisting(savedFuel(), null, vehicle, gallonTank).quantity)
    }

    @Test
    fun costTitleFallsBackToTheCategory() {
        val input = cost.copy(amount = "50", categoryId = "cat_toll")
        assertTrue(input.errors().isEmpty())
        assertEquals("Toll", input.toCommand(null, vehicle, "Toll", OdometerApproval.NONE).title)
        assertEquals("Bridge", input.copy(title = " Bridge ").toCommand(null, vehicle, "Toll", OdometerApproval.NONE).title)
    }

    @Test
    fun costNeedsACategoryAndEitherAnAmountOrATitle() {
        assertEquals(setOf(CostField.AMOUNT, CostField.CATEGORY), cost.errors().keys)
        val unknownAmount = cost.copy(title = "Service", categoryId = "cat_service")
        assertTrue(unknownAmount.errors().isEmpty())
        assertNull(unknownAmount.toCommand(null, vehicle, "Service", OdometerApproval.NONE).amount)
        assertEquals(setOf(CostField.AMOUNT), unknownAmount.copy(amount = "-5").errors().keys)
    }

    @Test
    fun odometerHintShowsTheDistanceSinceTheLastReading() {
        assertEquals("Last: 1,000 km", odometerHint("", 1_000_000, DistanceUnit.KM))
        assertEquals("+250 km since last", odometerHint("1250", 1_000_000, DistanceUnit.KM))
        assertEquals("Last: 1,000 km", odometerHint("900", 1_000_000, DistanceUnit.KM))
        assertNull(odometerHint("900", null, DistanceUnit.KM))
    }

    @Test
    fun onlyConfirmableOdometerErrorsBecomeQuestions() {
        fun question(code: String) = DomainError.Validation("odometer", code, "detail").asOdometerQuestion()?.approval
        assertEquals(OdometerApproval.RESET, question("LOWER_THAN_PREVIOUS"))
        assertEquals(OdometerApproval.LARGE_JUMP, question("IMPLAUSIBLE_JUMP"))
        assertNull(question("HIGHER_THAN_NEXT"))
        assertNull(DomainError.Offline.asOdometerQuestion())
    }

    @Test
    fun errorsReadAsSentences() {
        assertEquals("Odometer cannot be negative", DomainError.Validation("odometer", "NEGATIVE", "Odometer cannot be negative").describe())
        assertEquals("Unit price cannot be negative", DomainError.Validation("unitPrice", "NEGATIVE").describe())
        assertEquals("Economy must be more than zero", DomainError.Validation("economy", "MUST_BE_POSITIVE").describe())
    }

    private fun savedFuel(excludedDistanceM: Long = 0) = FuelEntryEntity(
        id = "f", vehicleId = "v", tankId = "t", odoId = "o", localDatetime = time.toString(), zone = "UTC", timePrecision = "MINUTE",
        fuelType = "PETROL", quantityDecimal = "40", quantityUnit = "L", originalQuantity = "40", originalUnit = "L",
        currency = "USD", fillKind = "FULL", excludedDistanceM = excludedDistanceM, createdMs = 1, updatedMs = 1,
    )
}
