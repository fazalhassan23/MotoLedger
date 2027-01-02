package com.personal.vehicleledger

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.*
import com.personal.vehicleledger.data.db.*
import com.personal.vehicleledger.importexport.NativeBackupEngine
import com.personal.vehicleledger.tracking.selectAutoBackupFilesToPrune
import com.personal.vehicleledger.ui.computeTripRateEstimate
import com.personal.vehicleledger.ui.isValidWorkWindow
import com.personal.vehicleledger.ui.logs.fuelUnitPricePrefill
import com.pvl.domain.*
import com.pvl.domain.backup.NativeArchiveCodec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

@Config(application = Application::class)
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

    @Test
    fun a5_dateAndDistanceReminderClearsOldTargetAndUndoRestoresAnchorAndDeletesCost() = runBlocking {
        val v = veh()
        db.reminderDao().upsert(
            ReminderEntity(
                id = "rem_both", vehicleId = v, title = "Major Service",
                dueDate = "2026-03-01", dueOdoM = 5_000_000L,
                anchorDate = "2025-09-01", anchorOdoM = 2_000_000L,
                repeatMonths = 6, repeatDistanceM = 3_000_000L,
                status = "ACTIVE", createdMs = 1, updatedMs = 1,
            )
        )
        // Complete without odometer -> stays ACTIVE, next dueDate advances, old dueOdoM is NOT kept
        val res1 = repo.completeReminder("rem_both", LocalDate.of(2026, 2, 20), null)
        assertTrue(res1 is DomainResult.Ok)
        val after1 = db.reminderDao().getById("rem_both")!!
        assertEquals("ACTIVE", after1.status)
        assertEquals("2026-08-20", after1.dueDate)
        assertNull("Old distance target must not be kept", after1.dueOdoM)

        // Complete again with odometer and linked cost
        val costCmd = SaveCostCommand(
            vehicleId = v, categoryId = "cat_service", title = "Major Service",
            localDateTime = LocalDateTime.of(2026, 8, 15, 9, 0), zone = "Asia/Dhaka",
            odoRaw = BigDecimal("6000"), odoUnit = DistanceUnit.KM,
            amount = BigDecimal("2500"), currency = "BDT",
        )
        val res2 = repo.completeReminder("rem_both", LocalDate.of(2026, 8, 15), 6_000_000L, actualCost = costCmd)
        assertTrue(res2 is DomainResult.Ok)
        val linkedCostId = (res2 as DomainResult.Ok).value!!
        assertNotNull(db.costDao().getById(linkedCostId))
        val after2 = db.reminderDao().getById("rem_both")!!
        assertEquals("2027-02-15", after2.dueDate)
        assertEquals(9_000_000L, after2.dueOdoM)
        assertEquals("2026-08-15", after2.anchorDate)
        assertEquals(6_000_000L, after2.anchorOdoM)

        // Undo with deleteLinkedCost = true -> restores previous anchor (2026-02-20, null) and removes cost
        assertTrue(repo.undoLastReminderCompletion("rem_both", deleteLinkedCost = true))
        val undone = db.reminderDao().getById("rem_both")!!
        assertEquals("ACTIVE", undone.status)
        assertEquals("2026-08-20", undone.dueDate)
        assertNull(undone.dueOdoM)
        assertEquals("2026-02-20", undone.anchorDate)
        assertNull(undone.anchorOdoM)
        assertNull(db.costDao().getById(linkedCostId))
    }

    @Test
    fun a7_confirmedResetPreservesAllOptionalFields() = runBlocking {
        val v = veh()
        val tank = db.vehicleDao().getTanks(v).first().id
        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 1, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("5000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"),
                paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        val baseCmd = SaveFuelCommand(
            vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 5, 9, 0), zone = "Asia/Dhaka",
            odoRaw = BigDecimal("100"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
            quantity = BigDecimal("4"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"),
            paid = BigDecimal("480"), discount = BigDecimal("20"), discountInput = BigDecimal("20"),
            currency = "BDT", fillKind = FillKind.PARTIAL, excludedDistanceM = 12_000L,
            beforeLevel = BigDecimal("2"), afterLevel = BigDecimal("6"),
            stationLabel = "Padma", city = "Dhaka", notes = "Reset cluster",
        )
        val firstTry = repo.saveFuelEntry(baseCmd)
        assertTrue(firstTry is DomainResult.Err)

        val confirmed = repo.saveFuelEntry(baseCmd.copy(approveOdometerReset = true, resetReason = "OWNER_CONFIRMED_RESET"))
        assertTrue(confirmed is DomainResult.Ok)
        val saved = db.fuelDao().getById((confirmed as DomainResult.Ok).value)!!
        assertEquals("20", saved.discountDecimal)
        assertEquals(12_000L, saved.excludedDistanceM)
        assertEquals("2", saved.beforeLevelDecimal)
        assertEquals("6", saved.afterLevelDecimal)
        assertEquals("Padma", saved.stationLabel)
        assertEquals("Dhaka", saved.city)
        assertEquals("Reset cluster", saved.notes)
    }

    @Test
    fun a8_numberParserHandlesBengaliAndThousandsAndRejectsAmbiguousAndNegatives() = runBlocking {
        assertEquals(BigDecimal("1250"), "1,250".toDecimalOrNull())
        assertEquals(BigDecimal("125000"), "1,25,000".toDecimalOrNull())
        assertEquals(BigDecimal("1250.50"), "১,২৫০.৫০".toDecimalOrNull())
        assertNull("12,5".toDecimalOrNull())
        assertNull("1,23".toDecimalOrNull())
        assertNull("abc".toDecimalOrNull())

        val v = veh()
        val tank = db.vehicleDao().getTanks(v).first().id
        val negPrice = repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 1, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("-10"),
                paid = BigDecimal("500"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        assertTrue(negPrice is DomainResult.Err)
        val negDiscount = repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 1, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("100"),
                paid = BigDecimal("500"), discount = BigDecimal("-5"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        assertTrue(negDiscount is DomainResult.Err)
    }

    @Test
    fun a10_gallonPriceRoundTripAndTankCapacityCorrectionKeepsIntervalsValid() = runBlocking {
        val v = veh()
        val tank = db.vehicleDao().getTanks(v).first()
        repo.updateTank(tank, "Main Tank", QuantityUnit.US_GAL, EconomyUnit.MPG_US, BigDecimal("15"), null)
        val galTank = db.vehicleDao().getTanks(v).first()

        // Save 10 US gal at $4.00/gal -> stored per canonical litre
        val id1 = (repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = galTank.id, localDateTime = LocalDateTime.of(2026, 3, 1, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("10"), quantityUnit = QuantityUnit.US_GAL, unitPrice = BigDecimal("4.00"),
                paid = BigDecimal("40.00"), currency = "USD", fillKind = FillKind.FULL,
            )
        ) as DomainResult.Ok).value
        val saved1 = db.fuelDao().getById(id1)!!
        val prefilled = fuelUnitPricePrefill(saved1, listOf(saved1), galTank.id, QuantityUnit.US_GAL)
        assertEquals(0, BigDecimal(prefilled).compareTo(BigDecimal("4")))

        // Correct tank capacity from 15 to 16 -> subsequent fill must NOT be invalidated by CAPACITY_CHANGED
        repo.updateTank(galTank, "Main Tank", QuantityUnit.US_GAL, EconomyUnit.MPG_US, BigDecimal("16"), null)
        val id2 = (repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = galTank.id, localDateTime = LocalDateTime.of(2026, 3, 5, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1200"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.US_GAL, unitPrice = BigDecimal("4.00"),
                paid = BigDecimal("20.00"), currency = "USD", fillKind = FillKind.FULL,
            )
        ) as DomainResult.Ok).value
        assertNotNull(id2)
        val segs = db.fuelDao().observeSegments(v).first()
        assertEquals(1, segs.size)
        assertEquals("MEASURED", segs.first().quality)
        assertNull(segs.first().reason)
    }

    @Test
    fun b2_preRestoreRecoveryCopyRestoresAllTables() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<Context>()
        val ms = MediaStoreManager(c)
        val eng = NativeBackupEngine(c, repo, PreferencesRepository(c), ms) { 1_700_000_000_000L }

        val vOrig = veh()
        db.reminderDao().upsert(ReminderEntity(id = "r_orig", vehicleId = vOrig, title = "Chain Lube", status = "ACTIVE", createdMs = 1, updatedMs = 1))
        db.tripDao().upsert(TripEntity(id = "tr_orig", vehicleId = vOrig, source = "GPS", status = "SAVED", startLocal = "2026-03-01T09:00:00", zone = "Asia/Dhaka", distanceM = 5_000, createdMs = 1, updatedMs = 1))

        // Build a second empty-ish backup to restore over original
        val secondOut = ByteArrayOutputStream()
        val tempDb = VehicleLedgerDatabase.create(c, inMemory = true)
        val tempRepo = LedgerRepository(tempDb, ms) { 1_700_000_000_000L }
        val tempEng = NativeBackupEngine(c, tempRepo, PreferencesRepository(c), ms) { 1_700_000_000_000L }
        tempRepo.createVehicleWithDefaultTank("Replacement Car")
        tempEng.exportToStream(secondOut, null)
        tempDb.close()

        // Inspect succeeds before restore
        val insp = eng.inspectBytes(secondOut.toByteArray(), null)
        assertTrue(insp is DomainResult.Ok)
        assertEquals(1, (insp as DomainResult.Ok).value.counts["vehicles"])

        // Restore saves recovery copy automatically, then replaces with Replacement Car
        val restored = eng.restoreFromStream(ByteArrayInputStream(secondOut.toByteArray()), null)
        assertTrue(restored is DomainResult.Ok)
        assertTrue(eng.hasRecoveryCopy())
        assertEquals(listOf("Replacement Car"), db.vehicleDao().getAll().map { it.name })
        assertTrue(db.reminderDao().getAll().isEmpty())

        // Revert via recovery copy restores Bike, reminder, and trip
        val reverted = eng.restoreFromRecoveryCopy()
        assertTrue(reverted is DomainResult.Ok)
        assertEquals(listOf("Bike"), db.vehicleDao().getAll().map { it.name })
        assertEquals(1, db.reminderDao().getAll().size)
        assertEquals(1, db.tripDao().getAll().size)
    }

    @Test
    fun b3_retentionPruningOnlyDeletesOlderAppCreatedBackups() {
        val files = listOf(
            "id1" to "motoledger-auto-2026-03-01.pvl.zip",
            "id2" to "motoledger-auto-2026-03-02.pvl.zip",
            "id3" to "motoledger-auto-2026-03-03.pvl.zip",
            "id4" to "motoledger-auto-2026-03-04.pvl.zip",
            "user_file" to "my-personal-notes.zip",
            "other_backup" to "vehicle-ledger-manual.pvl.zip",
        )
        val toPrune = selectAutoBackupFilesToPrune(files, "motoledger-auto-", retainCount = 2)
        assertEquals(listOf("id2", "id1"), toPrune)
    }

    @Test
    fun b4_bluetoothBindingsBackedUpAndOlderBackupsWithoutThemStillRestore() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<Context>()
        val ms = MediaStoreManager(c)
        val eng = NativeBackupEngine(c, repo, PreferencesRepository(c), ms) { 1_700_000_000_000L }

        val v = veh()
        db.vehicleDao().upsertBluetoothBinding(
            BluetoothBindingEntity(
                id = "bt1", vehicleId = v, associationKey = "AA:BB:CC:DD:EE:FF",
                label = "Yamaha BT", enabled = 1, disconnectPolicy = "STOP", graceSeconds = 120,
            )
        )

        val out = ByteArrayOutputStream()
        assertTrue(eng.exportToStream(out, null) is DomainResult.Ok)
        val archiveBytes = out.toByteArray()

        // Wipe and restore -> bluetooth binding is restored
        repo.wipeAllData()
        assertTrue(db.vehicleDao().getAllBluetoothBindings().isEmpty())
        assertTrue(eng.restoreFromStream(ByteArrayInputStream(archiveBytes), null, saveRecoveryCopy = false) is DomainResult.Ok)
        val restored = db.vehicleDao().getAllBluetoothBindings()
        assertEquals(1, restored.size)
        assertEquals("AA:BB:CC:DD:EE:FF", restored.first().associationKey)

        // Older backup without data/bluetooth_bindings.jsonl still restores cleanly
        val ok = (NativeArchiveCodec.read(ByteArrayInputStream(archiveBytes), null) as DomainResult.Ok).value
        val legacy = ok.copy(files = ok.files - "data/bluetooth_bindings.jsonl")
        assertTrue(eng.applyRestore(legacy) is DomainResult.Ok)
        assertTrue(db.vehicleDao().getAllBluetoothBindings().isEmpty())
    }

    @Test
    fun c6_overnightWorkWindowAllowedAndEvaluatesAcrossMidnight() {
        val mondayMask = WorkRule.maskOf(setOf(DayOfWeek.MONDAY))
        assertTrue(isValidWorkWindow(mondayMask, 22 * 60, 6 * 60))
        assertFalse(isValidWorkWindow(mondayMask, 9 * 60, 9 * 60))
        assertFalse(isValidWorkWindow(0, 22 * 60, 6 * 60))

        val rule = WorkRule(WorkRule.daysOf(mondayMask), 22 * 60, 6 * 60)
        assertTrue(rule.isWork(LocalDateTime.of(2026, 3, 2, 22, 30))) // Monday 22:30
        assertTrue(rule.isWork(LocalDateTime.of(2026, 3, 3, 3, 15)))  // Tuesday 03:15 (same overnight shift)
        assertFalse(rule.isWork(LocalDateTime.of(2026, 3, 3, 6, 0)))  // Tuesday 06:00 (end exclusive)
        assertFalse(rule.isWork(LocalDateTime.of(2026, 3, 2, 3, 15))) // Monday 03:15 (Sunday shift)
    }

    @Test
    fun c7_tripRateEstimateUsesVehicleMilesUnit() {
        val tenMilesM = DistanceUnit.MI.toMetres(BigDecimal("10"))
        val est = computeTripRateEstimate(tenMilesM, BigDecimal("0.50"), DistanceUnit.MI)
        assertEquals(0, est.setScale(2, RoundingMode.HALF_EVEN).compareTo(BigDecimal("5.00")))
    }

    @Test
    fun d1_undoWorksOnCompletedOneOffReminder() = runBlocking {
        val v = veh()
        db.reminderDao().upsert(
            ReminderEntity(
                id = "one_off", vehicleId = v, title = "Registration Renewal",
                dueDate = "2026-04-01", status = "ACTIVE", createdMs = 1, updatedMs = 1,
            )
        )
        assertTrue(repo.completeReminder("one_off", LocalDate.of(2026, 3, 25), null) is DomainResult.Ok)
        assertEquals("COMPLETED", db.reminderDao().getById("one_off")!!.status)
        assertTrue(repo.undoLastReminderCompletion("one_off"))
        val undone = db.reminderDao().getById("one_off")!!
        assertEquals("ACTIVE", undone.status)
        assertEquals(0, undone.occurrence)
        assertEquals("2026-04-01", undone.dueDate)
    }

    @Test
    fun d2_deletingRecurringScheduleKeepsPastPostedCosts() = runBlocking {
        val v = veh()
        val tpl = CostTemplateEntity(
            id = "tpl_del", vehicleId = v, categoryId = "cat_insurance", title = "Parking Pass",
            amountDecimal = "1500", currency = "BDT", direction = "EXPENSE",
            anchorDate = "2026-01-01", intervalDays = 30, nextDate = "2026-01-01",
            autoPost = 1, status = "ACTIVE", createdMs = 1, updatedMs = 1,
        )
        db.costDao().upsertTemplate(tpl)
        val postedId = repo.postTemplateOccurrence(tpl, LocalDate.of(2026, 1, 1))!!
        db.costDao().deleteTemplateById("tpl_del")
        val kept = db.costDao().getById(postedId)
        assertNotNull("Past posted cost must survive template deletion", kept)
        assertNull(kept!!.templateId)
    }

    @Test
    fun d3_deletingStationPreservesStationNameOnPastFills() = runBlocking {
        val v = veh()
        val tank = db.vehicleDao().getTanks(v).first().id
        db.stationDao().upsert(StationEntity(id = "st1", name = "Meghna Pump"))
        val fuelId = (repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v, tankId = tank, localDateTime = LocalDateTime.of(2026, 3, 1, 9, 0), zone = "Asia/Dhaka",
                odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM, fuelType = FuelFamily.PETROL,
                quantity = BigDecimal("5"), quantityUnit = QuantityUnit.L, unitPrice = BigDecimal("125"),
                paid = BigDecimal("625"), currency = "BDT", fillKind = FillKind.FULL,
                stationId = "st1", stationLabel = null,
            )
        ) as DomainResult.Ok).value

        repo.deleteStation("st1")
        assertNull(db.stationDao().getById("st1"))
        val fill = db.fuelDao().getById(fuelId)!!
        assertNull(fill.stationId)
        assertEquals("Meghna Pump", fill.stationLabel)
    }
}
