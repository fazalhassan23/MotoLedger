package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.SaveCostCommand
import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import com.pvl.domain.Direction
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class DatabaseAndLedgerTest {
    private lateinit var context: Context
    private lateinit var db: VehicleLedgerDatabase
    private lateinit var mediaStore: MediaStoreManager
    private lateinit var repo: LedgerRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = VehicleLedgerDatabase.create(context, inMemory = true)
        mediaStore = MediaStoreManager(context)
        repo = LedgerRepository(db, mediaStore) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `schema integrity check and partial unique tracking_session index enforced`() = runBlocking {
        val openDb = db.openHelper.writableDatabase
        val cursor = openDb.query("PRAGMA integrity_check")
        assertTrue(cursor.moveToFirst())
        assertEquals("ok", cursor.getString(0))
        cursor.close()

        val vId = (repo.createVehicleWithDefaultTank("Test Car") as DomainResult.Ok).value
        db.tripDao().insertSession(
            TrackingSessionEntity("s1", vId, null, 1, "RECORDING", 1000L, 1000L, 0, "MANUAL")
        )

        var threw = false
        try {
            db.tripDao().insertSession(
                TrackingSessionEntity("s2", vId, null, 1, "PAUSED", 2000L, 2000L, 0, "MANUAL")
            )
        } catch (_: Exception) {
            threw = true
        }
        assertTrue("Second active tracking session must be rejected by partial unique index", threw)
    }

    @Test
    fun `TC-FR-01 vehicle isolation, delete preview and orphan media cleanup`() = runBlocking {
        val v1 = (repo.createVehicleWithDefaultTank("Car A") as DomainResult.Ok).value
        val v2 = (repo.createVehicleWithDefaultTank("Car B") as DomainResult.Ok).value
        val t1 = db.vehicleDao().getTanks(v1).first().id
        val t2 = db.vehicleDao().getTanks(v2).first().id

        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v1, tankId = t1, localDateTime = LocalDateTime.of(2026, 1, 1, 10, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("40"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("100"), paid = BigDecimal("4000"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v2, tankId = t2, localDateTime = LocalDateTime.of(2026, 1, 2, 10, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("500"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("20"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("100"), paid = BigDecimal("2000"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )

        assertEquals(1, db.fuelDao().getByVehicle(v1).size)
        assertEquals(1, db.fuelDao().getByVehicle(v2).size)

        val media = mediaStore.writeMediaBytes(byteArrayOf(1, 2, 3), "image/png", "v1.png")
        db.mediaDao().upsertMedia(media)
        val fuel1 = db.fuelDao().getByVehicle(v1).first()
        db.mediaDao().upsertAttachment(
            com.personal.vehicleledger.data.db.AttachmentEntity(UUID.randomUUID().toString(), media.id, fuelId = fuel1.id, role = "RECEIPT")
        )

        val preview = repo.previewDeleteVehicle(v1)
        assertEquals(1, preview.fuelCount)
        repo.deleteVehicleAndCleanupMedia(v1)

        assertEquals(0, db.fuelDao().getByVehicle(v1).size)
        assertEquals(1, db.fuelDao().getByVehicle(v2).size)
        assertEquals(0, db.mediaDao().getAllMedia().size)
    }

    @Test
    fun `TC-FR-03 and FR-06 fuel edit rebuilds segments and lower reading blocked until reset`() = runBlocking {
        val v1 = (repo.createVehicleWithDefaultTank("Sedan") as DomainResult.Ok).value
        val t1 = db.vehicleDao().getTanks(v1).first().id

        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v1, tankId = t1, localDateTime = LocalDateTime.of(2026, 1, 1, 10, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("40"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("100"), paid = BigDecimal("4000"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v1, tankId = t1, localDateTime = LocalDateTime.of(2026, 1, 10, 10, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("1500"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("40"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("110"), paid = BigDecimal("4400"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        assertEquals(500_000L, db.fuelDao().getSegments(v1).single().distanceM)

        // Lower odometer without reset flag is blocked
        val blocked = repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v1, tankId = t1, localDateTime = LocalDateTime.of(2026, 1, 20, 10, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("50"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("10"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("110"), paid = BigDecimal("1100"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        assertTrue(blocked is DomainResult.Err)
        assertEquals("LOWER_THAN_PREVIOUS", ((blocked as DomainResult.Err).error as DomainError.Validation).code)

        // Approved reset creates segment and advances logical odometer
        val resetOk = repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v1, tankId = t1, localDateTime = LocalDateTime.of(2026, 1, 20, 10, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("50"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("10"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("110"), paid = BigDecimal("1100"), currency = "BDT", fillKind = FillKind.FULL,
                approveOdometerReset = true, resetReason = "CLUSTER_REPLACED",
            )
        )
        assertTrue(resetOk is DomainResult.Ok)
        assertEquals(2, db.odometerDao().getSegments(v1).size)
    }

    @Test
    fun `TC-FR-10 and FR-11 recurring template idempotent and reminder completion atomic`() = runBlocking {
        val v1 = (repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
        val tmpl = com.personal.vehicleledger.data.db.CostTemplateEntity(
            id = "t1", vehicleId = v1, categoryId = "cat_insurance", title = "Insurance",
            amountDecimal = "5000", currency = "BDT", direction = Direction.EXPENSE.name,
            anchorDate = "2026-01-31", intervalMonths = 1, nextDate = "2026-01-31",
            autoPost = 0, status = "ACTIVE", createdMs = 1000L, updatedMs = 1000L,
        )
        db.costDao().upsertTemplate(tmpl)
        val firstId = repo.postTemplateOccurrence(tmpl, LocalDate.of(2026, 2, 28), asDraft = false)
        val secondId = repo.postTemplateOccurrence(tmpl, LocalDate.of(2026, 2, 28), asDraft = false)
        assertNotNull(firstId)
        assertEquals(null, secondId)

        val remId = "r1"
        db.reminderDao().upsert(
            com.personal.vehicleledger.data.db.ReminderEntity(
                id = remId, vehicleId = v1, title = "Oil Change",
                dueDate = "2026-02-01", dueOdoM = 5_000_000L, repeatMonths = 6, repeatDistanceM = 5_000_000L,
                status = "ACTIVE", createdMs = 1000L, updatedMs = 1000L,
            )
        )
        val res = repo.completeReminder(remId, LocalDate.of(2026, 2, 10), 5_200_000L, createCostDraft = true)
        assertTrue(res is DomainResult.Ok)
        val updated = db.reminderDao().getById(remId)!!
        assertEquals("2026-08-10", updated.dueDate)
        assertEquals(10_200_000L, updated.dueOdoM)
        assertEquals(1, updated.occurrence)
        assertEquals(2, db.costDao().observeByVehicle(v1).first().size)

        assertTrue(repo.undoLastReminderCompletion(remId))
        assertEquals("2026-02-01", db.reminderDao().getById(remId)!!.dueDate)
    }
}
