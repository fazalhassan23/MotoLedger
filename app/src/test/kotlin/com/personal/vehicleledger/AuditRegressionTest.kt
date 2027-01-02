package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.*
import com.personal.vehicleledger.data.db.*
import com.personal.vehicleledger.importexport.NativeBackupEngine
import com.pvl.domain.*
import com.pvl.domain.backup.NativeArchiveCodec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

/** Each test asserts the CORRECT behaviour, so all of them fail before the fixes and must pass after. */
@RunWith(RobolectricTestRunner::class)
class AuditRegressionTest {
    private lateinit var db: VehicleLedgerDatabase
    private lateinit var repo: LedgerRepository
    @Before fun setUp() {
        val c = ApplicationProvider.getApplicationContext<Context>()
        db = VehicleLedgerDatabase.create(c, inMemory = true)
        repo = LedgerRepository(db, MediaStoreManager(c)) { 1_700_000_000_000L }
    }
    @After fun tearDown() = db.close()
    private suspend fun veh() = (repo.createVehicleWithDefaultTank("Bike") as DomainResult.Ok).value
    private suspend fun fuel(v: String, tank: String, day: Int, odo: String, id: String? = null) = repo.saveFuelEntry(SaveFuelCommand(
        id = id, vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, day, 9, 0), zone = "Asia/Dhaka",
        odoRaw = BigDecimal(odo), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL, quantity = BigDecimal("5"),
        quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"), paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL))
    private suspend fun cost(v: String, day: Int, odo: String?, amount: String = "500") = repo.saveCostEntry(SaveCostCommand(
        vehicleId = v, categoryId = "cat_service", title = "Oil", localDateTime = LocalDateTime.of(2026, 3, day, 12, 0),
        zone = "Asia/Dhaka", odoRaw = odo?.let { BigDecimal(it) }, amount = BigDecimal(amount), currency = "BDT"))

    private suspend fun template(v: String) = CostTemplateEntity(id = "t", vehicleId = v, categoryId = "cat_insurance", title = "Insurance",
        amountDecimal = "100", currency = "BDT", direction = "EXPENSE", anchorDate = "2026-01-31", intervalMonths = 1,
        nextDate = "2026-01-31", autoPost = 1, status = "ACTIVE", createdMs = 1, updatedMs = 1).also { db.costDao().upsertTemplate(it) }
    private fun count(table: String) = db.openHelper.readableDatabase.query("select count(*) from $table").use { it.moveToFirst(); it.getInt(0) }

    // A1
    @Test fun a1_recurringCostKeepsPosting() = runBlocking {
        template(veh())
        val posted = (1..4).map {
            val t = db.costDao().getAllTemplates().first()
            val date = t.nextDate!!
            assertNotNull("nothing posted for $date", repo.postTemplateOccurrence(t, LocalDate.parse(date)))
            date
        }
        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"), posted)
    }

    // A1
    @Test fun a1_editingPostedCostKeepsItsRecurringLink() = runBlocking {
        val v = veh(); val t = template(v)
        val id = repo.postTemplateOccurrence(t, LocalDate.of(2026, 1, 31))!!
        repo.saveCostEntry(SaveCostCommand(id = id, vehicleId = v, categoryId = "cat_insurance", title = "Edited",
            localDateTime = LocalDateTime.of(2026, 1, 31, 9, 0), zone = "Asia/Dhaka", amount = BigDecimal("120"), currency = "BDT"))
        assertEquals(1, db.costDao().countTemplateOccurrence("t", "2026-01-31"))
    }

    // A2: 100,000 lost over 731 days of ownership is about 4,100 for a 30-day period.
    @Test fun a2_depreciationIsProratedToThePeriod() {
        val s = TcoEngine.compute("BDT", DistanceUnit.KM, emptyList(), emptyList(), 1_000_000L,
            LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 30),
            TcoCapitalProfile(purchasePrice = BigDecimal("300000"), purchaseDate = LocalDate.of(2024, 3, 30), currentResaleValue = BigDecimal("200000")))
        assertTrue("depreciation=${s.depreciation}", s.depreciation!! > BigDecimal("4000") && s.depreciation!! < BigDecimal("4200"))
    }

    // A3
    @Test fun a3_costOdometerLowerThanPreviousIsRejected() = runBlocking {
        val v = veh(); fuel(v, db.vehicleDao().getTanks(v).first().id, 1, "1000")
        assertTrue(cost(v, 5, "500") is DomainResult.Err)
    }

    // A3
    @Test fun a3_backdatedCostOdometerAboveLaterReadingIsRejected() = runBlocking {
        val v = veh(); val tank = db.vehicleDao().getTanks(v).first().id
        fuel(v, tank, 1, "1000"); fuel(v, tank, 9, "1200")
        assertTrue(cost(v, 5, "11000") is DomainResult.Err)
    }

    // A4
    @Test fun a4_olderTripIsNotCountedTwice() = runBlocking {
        val v = veh(); val tank = db.vehicleDao().getTanks(v).first().id
        fuel(v, tank, 1, "1000"); fuel(v, tank, 10, "1100")
        db.tripDao().upsert(TripEntity(id = "tr", vehicleId = v, source = "GPS", status = "SAVED", startLocal = "2026-03-05T09:00:00",
            endLocal = "2026-03-05T10:00:00", zone = "Asia/Dhaka", distanceM = 50_000, createdMs = 1, updatedMs = 1))
        val r = repo.approveTripOdometerProposal("tr")
        assertFalse("odometer now $r", r is DomainResult.Ok && r.value > 1_100_000L)
    }

    // A5: repository level. The screen passes the latest odometer, so users hit this only with no odometer logged.
    @Test fun a5_repeatingDistanceReminderIsNotEndedByAnUnknownOdometer() = runBlocking {
        val v = veh()
        db.reminderDao().upsert(ReminderEntity(id = "r", vehicleId = v, title = "Oil", dueOdoM = 5_000_000, repeatDistanceM = 3_000_000,
            status = "ACTIVE", createdMs = 1, updatedMs = 1))
        repo.completeReminder("r", LocalDate.of(2026, 2, 10), null)
        assertEquals("ACTIVE", db.reminderDao().getById("r")!!.status)
    }

    // A6
    @Test fun a6_saveFuelReturnsTheRealId() = runBlocking {
        val v = veh()
        val id = (fuel(v, db.vehicleDao().getTanks(v).first().id, 1, "1000") as DomainResult.Ok).value
        assertNotNull("returned '$id'", db.fuelDao().getById(id))
    }

    // A8
    @Test fun a8_negativeCostIsRejected() = runBlocking {
        assertTrue(cost(veh(), 1, null, "-500") is DomainResult.Err)
    }

    // A9
    @Test fun a9_movingAFillRebuildsBothTanks() = runBlocking {
        val v = veh(); val t1 = db.vehicleDao().getTanks(v).first()
        val t2 = t1.copy(id = "tank2", slot = 2); db.vehicleDao().upsertTanks(listOf(t2))
        fuel(v, t1.id, 1, "1000"); fuel(v, t1.id, 5, "1200"); fuel(v, t1.id, 9, "1400")
        val mid = db.fuelDao().getByVehicle(v).first { it.localDatetime.startsWith("2026-03-05") }.id
        fuel(v, "tank2", 5, "1200", mid)
        fun segs() = db.openHelper.readableDatabase.query("select tank_id,start_fuel_id,end_fuel_id from consumption_segment").use { c ->
            buildList { while (c.moveToNext()) add("" + (c.getString(0) == "tank2") + ":" + (c.getString(1) == mid) + ":" + (c.getString(2) == mid)) } }
        val stale = segs(); repo.rebuildConsumptionSegments(v); val fresh = segs()
        assertEquals(fresh, stale)
    }

    // B1
    @Test fun b1_failedRestoreKeepsLivePhotos() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<Context>(); val ms = MediaStoreManager(c)
        val eng = NativeBackupEngine(c, repo, PreferencesRepository(c), ms) { 1_700_000_000_000L }
        val v = veh()
        repo.attachMediaBytesToVehicle(v, ByteArray(500) { it.toByte() }, "image/jpeg", "a.jpg", "PHOTO", null)
        val path = db.openHelper.readableDatabase.query("select relative_path from media").use { it.moveToFirst(); it.getString(0) }
        val out = ByteArrayOutputStream(); eng.exportToStream(out, null)
        val ok = (NativeArchiveCodec.read(out.toByteArray().inputStream(), null) as DomainResult.Ok).value
        val bad = ok.copy(files = ok.files + ("data/tanks.jsonl" to String(ok.files["data/tanks.jsonl"]!!).replace(v, "missing-vehicle").toByteArray()))
        assertTrue(ms.resolveFile(path).exists())
        assertTrue(eng.applyRestore(bad) is DomainResult.Err)
        assertTrue("photo was deleted", ms.resolveFile(path).exists())
        assertEquals(1, count("media"))
    }
}
