package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.*
import com.personal.vehicleledger.data.db.*
import com.pvl.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class AuditFixTests {
    private lateinit var db: VehicleLedgerDatabase
    private lateinit var repo: LedgerRepository

    @Before
    fun setUp() {
        val c = ApplicationProvider.getApplicationContext<Context>()
        db = VehicleLedgerDatabase.create(c, inMemory = true)
        repo = LedgerRepository(db, MediaStoreManager(c)) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun veh() = (repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value

    @Test
    fun a1_stuckScheduleRecoversAndCatchesUpAndDeletedCostNotReposted() = runBlocking {
        val v = veh()
        val t = CostTemplateEntity(
            id = "t1", vehicleId = v, categoryId = "cat_insurance", title = "Insurance",
            amountDecimal = "100", currency = "BDT", direction = "EXPENSE",
            anchorDate = "2026-01-31", intervalMonths = 1, nextDate = "2026-02-28",
            autoPost = 1, status = "ACTIVE", createdMs = 1, updatedMs = 1,
        )
        db.costDao().upsertTemplate(t)
        // Simulate legacy stuck schedule: 2026-02-28 was already posted, but nextDate remained 2026-02-28
        db.costDao().upsert(
            CostEntryEntity(
                id = "c_feb", vehicleId = v, categoryId = "cat_insurance", title = "Insurance",
                eventMs = 1, localDatetime = "2026-02-28T09:00:00", zone = "Asia/Dhaka",
                timePrecision = "DATE", amountDecimal = "100", currency = "BDT",
                direction = "EXPENSE", status = "ACTUAL", templateId = "t1",
                occurrenceDate = "2026-02-28", createdMs = 1, updatedMs = 1,
            )
        )

        val posted = repo.postDueRecurringCosts(LocalDate.of(2026, 5, 1))
        // Should recover past 2026-02-28 and post 2026-03-31 and 2026-04-30
        assertEquals(2, posted)
        val dates = db.costDao().getByVehicle(v).mapNotNull { it.occurrenceDate }.sorted()
        assertEquals(listOf("2026-02-28", "2026-03-31", "2026-04-30"), dates)
        assertEquals("2026-05-31", db.costDao().getTemplateById("t1")!!.nextDate)

        // Delete the April cost and run worker again on May 1 -> must NOT re-post April
        val aprId = db.costDao().getByVehicle(v).first { it.occurrenceDate == "2026-04-30" }.id
        repo.deleteCostEntry(aprId)
        val reposted = repo.postDueRecurringCosts(LocalDate.of(2026, 5, 1))
        assertEquals(0, reposted)
        assertEquals(listOf("2026-02-28", "2026-03-31"), db.costDao().getByVehicle(v).mapNotNull { it.occurrenceDate }.sorted())
    }

    @Test
    fun a3_implausibleJumpRequiresConfirmationAndConfirmedValueSucceeds() = runBlocking {
        val v = veh()
        val tank = db.vehicleDao().getTanks(v).first().id
        val firstFuel = repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 1, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"),
                paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        assertTrue(firstFuel is DomainResult.Ok)

        // Next day 11,000 km on cost -> IMPLAUSIBLE_JUMP
        val jumpCost = repo.saveCostEntry(
            SaveCostCommand(
                vehicleId = v, categoryId = "cat_service", title = "Oil",
                localDateTime = LocalDateTime.of(2026, 3, 2, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("11000"), amount = BigDecimal("500"), currency = "BDT",
            )
        )
        assertTrue(jumpCost is DomainResult.Err)
        assertEquals("IMPLAUSIBLE_JUMP", ((jumpCost as DomainResult.Err).error as DomainError.Validation).code)

        // Confirmed jump on fuel succeeds
        val confirmedFuel = repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 2, 10, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("11000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"),
                paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL,
                approveLargeOdometerJump = true,
            )
        )
        assertTrue(confirmedFuel is DomainResult.Ok)

        // Cost reset confirmation creates reset segment and succeeds
        val resetCost = repo.saveCostEntry(
            SaveCostCommand(
                vehicleId = v, categoryId = "cat_service", title = "Dash replaced",
                localDateTime = LocalDateTime.of(2026, 3, 3, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("100"), amount = BigDecimal("2000"), currency = "BDT",
                approveOdometerReset = true, resetReason = "OWNER_CONFIRMED_RESET",
            )
        )
        assertTrue(resetCost is DomainResult.Ok)
    }

    @Test
    fun a4_olderTripConflictsWhenExceedingLaterReadingAndDeleteRemovesOdo() = runBlocking {
        val v = veh()
        val tank = db.vehicleDao().getTanks(v).first().id
        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 1, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"),
                paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 10, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1100"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"),
                paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        // Trip of 150 km on March 5 would produce 1150 km > 1100 km on March 10 -> refused
        db.tripDao().upsert(
            TripEntity(
                id = "tr_conflict", vehicleId = v, source = "GPS", status = "SAVED",
                startLocal = "2026-03-05T09:00:00", endLocal = "2026-03-05T10:00:00",
                zone = "Asia/Dhaka", distanceM = 150_000, createdMs = 1, updatedMs = 1,
            )
        )
        val conflictRes = repo.approveTripOdometerProposal("tr_conflict")
        assertTrue(conflictRes is DomainResult.Err)
        assertEquals("HIGHER_THAN_NEXT", ((conflictRes as DomainResult.Err).error as DomainError.Validation).code)

        // Valid trip of 50 km on March 5 -> creates 1050 km reading, then deleting trip removes that reading
        db.tripDao().upsert(
            TripEntity(
                id = "tr_ok", vehicleId = v, source = "GPS", status = "SAVED",
                startLocal = "2026-03-05T09:00:00", endLocal = "2026-03-05T10:00:00",
                zone = "Asia/Dhaka", distanceM = 50_000, createdMs = 1, updatedMs = 1,
            )
        )
        val okRes = repo.approveTripOdometerProposal("tr_ok")
        assertEquals(DomainResult.Ok(1_050_000L), okRes)
        val tripOdoId = db.tripDao().getById("tr_ok")!!.odoId!!
        assertEquals(3, db.odometerDao().getValidObservations(v).size)

        repo.deleteTrip("tr_ok")
        assertNull(db.tripDao().getById("tr_ok"))
        assertTrue(db.odometerDao().getValidObservations(v).none { it.id == tripOdoId })
        assertEquals(2, db.odometerDao().getValidObservations(v).size)
    }
}
