package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.HomeLayout
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.PreferencesRepository
import com.personal.vehicleledger.data.SaveCostCommand
import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.data.db.BluetoothBindingEntity
import com.personal.vehicleledger.data.db.RoutePlanEntity
import com.personal.vehicleledger.data.db.RouteStopEntity
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import com.personal.vehicleledger.data.db.WorkScheduleEntity
import com.pvl.domain.Direction
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.EconomyUnit
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import com.pvl.domain.WorkRule
import com.pvl.domain.describe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import java.time.DayOfWeek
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

    @Test
    fun `bluetooth binding, work schedule, route plan cascade, and tank economy unit update`() = runBlocking {
        val v1 = (repo.createVehicleWithDefaultTank("Sedan") as DomainResult.Ok).value
        val t1 = db.vehicleDao().getTanks(v1).single()

        // 1. Bluetooth binding upsert, lookup, toggle, delete
        val btId = UUID.randomUUID().toString()
        val mac = "AA:BB:CC:DD:EE:FF"
        db.vehicleDao().upsertBluetoothBinding(
            BluetoothBindingEntity(
                id = btId,
                vehicleId = v1,
                associationKey = mac,
                label = "Car Audio",
                enabled = 1,
                disconnectPolicy = "STOP",
                graceSeconds = 120,
            )
        )
        assertNotNull(db.vehicleDao().findEnabledBluetoothBinding(mac))
        db.vehicleDao().upsertBluetoothBinding(
            BluetoothBindingEntity(id = btId, vehicleId = v1, associationKey = mac, label = "Car Audio", enabled = 0)
        )
        assertNull(db.vehicleDao().findEnabledBluetoothBinding(mac))
        db.vehicleDao().deleteBluetoothBinding(btId)
        assertTrue(db.vehicleDao().getAllBluetoothBindings().isEmpty())

        // 2. Work schedule mask + DAO CRUD
        db.tripDao().upsertCategory(
            com.personal.vehicleledger.data.db.TripCategoryEntity(
                id = "trip_business",
                name = "Business",
                color = null,
                archived = 0,
            )
        )
        val mask = WorkRule.maskOf(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY))
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), WorkRule.daysOf(mask))
        val wsId = UUID.randomUUID().toString()
        db.tripDao().upsertWorkSchedule(
            WorkScheduleEntity(
                id = wsId,
                vehicleId = v1,
                categoryId = "trip_business",
                dayMask = mask,
                startMinute = 9 * 60,
                endMinute = 18 * 60,
                zone = "Asia/Dhaka",
                active = 1,
            )
        )
        assertEquals(1, db.tripDao().getWorkSchedules().size)
        db.tripDao().deleteWorkSchedule(wsId)
        assertTrue(db.tripDao().getWorkSchedules().isEmpty())

        // 3. Route plan + stop upsert & deletePlan cascade
        val planId = UUID.randomUUID().toString()
        db.routeDao().upsertPlan(
            RoutePlanEntity(
                id = planId,
                vehicleId = v1,
                tankId = t1.id,
                title = "Dhaka -> Chattogram",
                originJson = "{\"lat\":23.8103,\"lon\":90.4125}",
                destinationJson = "{\"lat\":22.3569,\"lon\":91.7832}",
                optionsJson = "{\"km\":\"250\"}",
                provider = "OFFLINE",
                distanceM = 250_000L,
                createdMs = 1_700_000_000_000L,
            )
        )
        db.routeDao().upsertStops(
            listOf(
                RouteStopEntity(
                    id = UUID.randomUUID().toString(),
                    planId = planId,
                    seq = 0,
                    stationId = null,
                    projectedDistanceM = 120_000L,
                    assumptionsJson = "{\"name\":\"Comilla Stop\"}",
                )
            )
        )
        assertEquals(1, db.routeDao().observeByVehicle(v1).first().size)
        assertEquals(1, db.routeDao().getStops(planId).size)
        db.routeDao().deletePlan(planId)
        assertTrue(db.routeDao().observeByVehicle(v1).first().isEmpty())
        assertTrue(db.routeDao().getStops(planId).isEmpty())

        // 4. Tank defaultEconomyUnit update preserves canonical quantities & rebuilds segments
        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v1, tankId = t1.id, localDateTime = LocalDateTime.of(2026, 2, 1, 9, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("20"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("125"), paid = BigDecimal("2500"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = v1, tankId = t1.id, localDateTime = LocalDateTime.of(2026, 2, 10, 9, 0),
                zone = "Asia/Dhaka", odoRaw = BigDecimal("1250"), odoUnit = DistanceUnit.KM,
                fuelType = FuelFamily.PETROL, quantity = BigDecimal("20"), quantityUnit = QuantityUnit.L,
                unitPrice = BigDecimal("125"), paid = BigDecimal("2500"), currency = "BDT", fillKind = FillKind.FULL,
            )
        )
        db.vehicleDao().upsertTank(t1.copy(economyUnit = EconomyUnit.L_PER_100KM.name))
        repo.rebuildConsumptionSegments(v1)
        val fuels = db.fuelDao().getByVehicle(v1)
        assertEquals(2, fuels.size)
        assertTrue(fuels.all { BigDecimal(it.quantityDecimal).compareTo(BigDecimal("20")) == 0 })
        assertEquals(EconomyUnit.L_PER_100KM.name, db.vehicleDao().getTanks(v1).single().economyUnit)
        assertEquals(250_000L, db.fuelDao().getSegments(v1).single().distanceM)
    }

    @Test
    fun `glovebox vehicle document sha256 deduplication and orphan media cleanup`() = runBlocking {
        val v1 = (repo.createVehicleWithDefaultTank("Cruiser") as DomainResult.Ok).value
        val sampleBytes = "fake-brta-registration-card-bytes".toByteArray()

        val att1 = repo.attachMediaBytesToVehicle(v1, sampleBytes, "image/jpeg", "reg.jpg", "REGISTRATION", "BRTA Card")
        val att2 = repo.attachMediaBytesToVehicle(v1, sampleBytes, "image/jpeg", "reg_copy.jpg", "INSURANCE", "Duplicate Copy")

        val allMedia = db.mediaDao().getAllMedia()
        assertEquals(1, allMedia.size)
        val relPath = allMedia.single().relativePath
        assertTrue(mediaStore.resolveFile(relPath).exists())
        assertEquals(2, db.mediaDao().observeForVehicle(v1).first().size)

        // Deleting first attachment preserves underlying file because att2 still references it
        repo.deleteAttachmentAndCleanupMedia(att1.id)
        assertEquals(1, db.mediaDao().getAllMedia().size)
        assertTrue(mediaStore.resolveFile(relPath).exists())

        // Deleting second attachment removes MediaEntity and file from storage
        repo.deleteAttachmentAndCleanupMedia(att2.id)
        assertTrue(db.mediaDao().getAllMedia().isEmpty())
        assertTrue(!mediaStore.resolveFile(relPath).exists())
    }

    @Test
    fun `cloud backup PKCE authorization stores verifier and builds valid redirect uri`() {
        val creds = com.personal.vehicleledger.data.SecureCredentialStore(context)
        val cloud = com.personal.vehicleledger.providers.CloudBackupManager(context, creds)
        val driveUri = cloud.startPkceAuthorization("DRIVE", "test-client-123")
        assertEquals("https", driveUri.scheme)
        assertEquals("accounts.google.com", driveUri.host)
        assertEquals("S256", driveUri.getQueryParameter("code_challenge_method"))
        assertEquals(com.personal.vehicleledger.providers.CloudBackupManager.REDIRECT_URI, driveUri.getQueryParameter("redirect_uri"))
        assertEquals("test-client-123", creds.get(com.personal.vehicleledger.data.SecureCredentialStore.KEY_DRIVE_CLIENT_ID))
        assertNotNull(creds.get(com.personal.vehicleledger.data.SecureCredentialStore.KEY_OAUTH_PKCE_VERIFIER))

        creds.put(com.personal.vehicleledger.data.SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN, "tok-abc")
        cloud.disconnect("DRIVE")
        assertNull(creds.get(com.personal.vehicleledger.data.SecureCredentialStore.KEY_DRIVE_ACCESS_TOKEN))
    }

    @Test
    fun `reminder check scheduler computes initial delay to next target hour`() {
        val morning = java.time.LocalDateTime.of(2026, 6, 15, 7, 30)
        // Target 09:00 same day -> 90 minutes away
        assertEquals(90L, com.personal.vehicleledger.tracking.WorkScheduler.computeInitialDelayMinutes(morning, 9))
        // Target 07:00 already passed -> next day 07:00 -> 23h 30m = 1410 minutes
        assertEquals(1410L, com.personal.vehicleledger.tracking.WorkScheduler.computeInitialDelayMinutes(morning, 7))
        // Out-of-range hours clamp cleanly to [0, 23] (23:00 - 07:30 = 15h 30m = 930m)
        assertEquals(15 * 60L + 30L, com.personal.vehicleledger.tracking.WorkScheduler.computeInitialDelayMinutes(morning, 24))
    }

    @Test
    fun `feedback diagnostics builds non-PII report, GitHub URL, and persists crash logs`() {
        val store = com.personal.vehicleledger.support.CrashReportStore(context)
        store.clearLastCrash()
        assertNull(store.readLastCrash())

        store.writeCrash("main", IllegalStateException("Synthetic test crash"))
        val saved = store.readLastCrash()
        assertNotNull(saved)
        assertTrue(saved!!.contains("Synthetic test crash"))

        val diag = com.personal.vehicleledger.support.FeedbackDiagnostics.buildDiagnosticBlock(
            localeTag = "en",
            themeMode = "SYSTEM",
            capabilitySummary = listOf("Weather=READY"),
            crashLog = saved,
        )
        assertTrue(diag.contains("MotoLedger"))
        assertTrue(diag.contains("Weather=READY"))
        assertTrue(diag.contains("Synthetic test crash"))

        val url = com.personal.vehicleledger.support.FeedbackDiagnostics.buildGitHubIssueUrl(
            kind = com.personal.vehicleledger.support.FeedbackKind.BUG,
            summary = "Chart glitch",
            details = "Steps to reproduce",
            diagnostics = diag,
        )
        assertTrue(url.startsWith("https://github.com/fazalhassan23/MotoLedger/issues/new?"))
        assertTrue(url.contains("labels=bug"))

        val plain = com.personal.vehicleledger.support.FeedbackDiagnostics.buildPlainReport(
            kind = com.personal.vehicleledger.support.FeedbackKind.BUG,
            summary = "Chart glitch",
            details = "Steps to reproduce",
            diagnostics = diag,
        )
        assertTrue(plain.contains("Chart glitch"))
        assertTrue(plain.contains("Steps to reproduce"))

        store.clearLastCrash()
        assertNull(store.readLastCrash())
    }

    @Test
    fun `home layout preference persists, preserves other prefs, and defaults to Classic`() = runBlocking {
        val prefsRepo = PreferencesRepository(context)
        assertEquals(HomeLayout.CLASSIC.id, prefsRepo.current().homeLayout)

        prefsRepo.update { it.copy(themeMode = "DARK", privacyMode = true, homeLayout = HomeLayout.GARAGE.id) }
        val reloaded = PreferencesRepository(context).current()
        assertEquals(HomeLayout.GARAGE.id, reloaded.homeLayout)
        assertEquals("DARK", reloaded.themeMode)
        assertTrue(reloaded.privacyMode)

        // Older backup JSON without homeLayout defaults to Classic
        prefsRepo.restoreFromJson("""{"themeMode":"LIGHT","localeTag":"bn"}""")
        assertEquals(HomeLayout.CLASSIC.id, prefsRepo.current().homeLayout)
        assertEquals("LIGHT", prefsRepo.current().themeMode)

        // Invalid homeLayout normalizes to Classic
        prefsRepo.update { it.copy(homeLayout = "UNKNOWN_LAYOUT") }
        assertEquals(HomeLayout.CLASSIC.id, prefsRepo.current().homeLayout)

        // Reset to defaults restores Classic
        prefsRepo.update { it.copy(homeLayout = HomeLayout.GARAGE.id) }
        prefsRepo.resetToDefaults()
        assertEquals(HomeLayout.CLASSIC.id, prefsRepo.current().homeLayout)
    }

    @Test
    fun `vehicle hero photo uses dedicated role, replaces cleanly, and survives removal`() = runBlocking {
        val vId = (repo.createVehicleWithDefaultTank("NTorq 125") as DomainResult.Ok).value
        val docAtt = repo.attachMediaBytesToVehicle(vId, byteArrayOf(1, 2, 3), "image/png", "ins.png", "INSURANCE", "Policy")
        val hero1 = repo.replaceVehicleHeroPhoto(vId, byteArrayOf(10, 20, 30), "image/jpeg", "hero1.jpg")
        assertEquals(LedgerRepository.ROLE_HERO_PHOTO, hero1.role)

        val hero2 = repo.replaceVehicleHeroPhoto(vId, byteArrayOf(40, 50, 60), "image/jpeg", "hero2.jpg")
        assertEquals(LedgerRepository.ROLE_HERO_PHOTO, hero2.role)
        val attsAfterReplace = db.mediaDao().getForVehicle(vId)
        assertEquals(2, attsAfterReplace.size)
        assertTrue(attsAfterReplace.any { it.id == docAtt.id && it.role == "INSURANCE" })
        assertTrue(attsAfterReplace.any { it.id == hero2.id && it.role == LedgerRepository.ROLE_HERO_PHOTO })

        repo.removeVehicleHeroPhoto(vId)
        val attsAfterRemove = db.mediaDao().getForVehicle(vId)
        assertEquals(1, attsAfterRemove.size)
        assertEquals("INSURANCE", attsAfterRemove.single().role)
    }
    @Test
    fun `capital values persist exactly and absent values remain unknown`() = runBlocking {
        val id = (repo.createVehicleWithDefaultTank(
            "Capital car", purchasePrice = BigDecimal("250000.123456789"),
            purchaseDate = "2026-01-01", resaleValue = BigDecimal("200000.123456788"),
        ) as DomainResult.Ok).value
        val vehicle = db.vehicleDao().getById(id)!!
        assertEquals("250000.123456789", vehicle.purchasePriceDecimal)
        assertEquals("2026-01-01", vehicle.purchaseDate)
        assertEquals("200000.123456788", vehicle.resaleValueDecimal)
        val unknownId = (repo.createVehicleWithDefaultTank("Unknown capital") as DomainResult.Ok).value
        val unknown = db.vehicleDao().getById(unknownId)!!
        assertNull(unknown.purchasePriceDecimal)
        assertNull(unknown.purchaseDate)
        assertNull(unknown.resaleValueDecimal)
    }

    @Test
    fun `quick fuel defaults stay within tank and editing an unknown price preserves unknown`() = runBlocking {
        val id = (repo.createVehicleWithDefaultTank("Quick log") as DomainResult.Ok).value
        val tankId = db.vehicleDao().getTanks(id).single().id
        repo.saveFuelEntry(SaveFuelCommand(
            vehicleId = id, tankId = tankId, localDateTime = LocalDateTime.of(2026, 1, 1, 9, 0),
            zone = "Asia/Dhaka", odoRaw = BigDecimal("1000"), odoUnit = DistanceUnit.KM,
            fuelType = FuelFamily.PETROL, quantity = BigDecimal("10"), quantityUnit = QuantityUnit.L,
            unitPrice = BigDecimal("123.456789"), paid = null, currency = "BDT", fillKind = FillKind.FULL,
        ))
        val fuel = db.fuelDao().getByVehicle(id).single()
        val fuels = listOf(fuel.copy(id = "unknown", unitPriceDecimal = null), fuel)
        assertEquals("123.456789", com.personal.vehicleledger.ui.logs.fuelUnitPricePrefill(null, fuels, tankId))
        assertEquals("", com.personal.vehicleledger.ui.logs.fuelUnitPricePrefill(null, fuels, "other-tank"))
        assertEquals("", com.personal.vehicleledger.ui.logs.fuelUnitPricePrefill(fuels.first(), fuels, tankId))
        assertEquals("123.456789", com.personal.vehicleledger.ui.logs.fuelUnitPricePrefill(fuel, emptyList(), tankId))
    }

    @Test
    fun `service completion links actual cost and failed cost write rolls back all changes`() = runBlocking {
        val id = (repo.createVehicleWithDefaultTank("Service car") as DomainResult.Ok).value
        val reminder = com.personal.vehicleledger.data.db.ReminderEntity(
            id = "actual-service", vehicleId = id, title = "Oil change", categoryId = "cat_service",
            dueDate = "2026-02-01", dueOdoM = 5_000_000L, repeatMonths = 6, repeatDistanceM = 5_000_000L,
            status = "ACTIVE", createdMs = 1000L, updatedMs = 1000L,
        )
        db.reminderDao().upsert(reminder)
        val cost = SaveCostCommand(
            vehicleId = id, categoryId = "cat_service", title = reminder.title,
            localDateTime = LocalDateTime.of(2026, 2, 10, 9, 0), zone = "Asia/Dhaka",
            odoRaw = BigDecimal("5200"), amount = BigDecimal("1250.123456789"), currency = "BDT",
            vendor = "Garage", notes = "Synthetic service",
        )
        // Failing the completion after a successful cost insert must roll back cost + odometer writes.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_completion BEFORE INSERT ON reminder_completion BEGIN SELECT RAISE(ABORT, 'test failure'); END"
        )
        var failed = false
        try {
            repo.completeReminder(reminder.id, LocalDate.of(2026, 2, 10), 5_200_000L, actualCost = cost)
        } catch (_: android.database.sqlite.SQLiteException) {
            failed = true
        } finally {
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_completion")
        }
        assertTrue("Injected completion failure must propagate", failed)
        assertEquals(reminder, db.reminderDao().getById(reminder.id))
        assertTrue(db.costDao().getAll().isEmpty())
        assertTrue(db.odometerDao().getAllObservations().isEmpty())
        val rejected = repo.completeReminder(reminder.id, LocalDate.of(2026, 2, 10), null, actualCost = cost.copy(title = ""))
        assertTrue(rejected is DomainResult.Err)
        assertEquals(0, db.reminderDao().getById(reminder.id)!!.occurrence)
        val result = repo.completeReminder(reminder.id, LocalDate.of(2026, 2, 10), 5_200_000L, actualCost = cost)
        assertTrue(result is DomainResult.Ok)
        val saved = db.costDao().getAll().single()
        assertEquals("ACTUAL", saved.status)
        assertEquals("1250.123456789", saved.amountDecimal)
        assertEquals("Garage", saved.vendor)
        assertEquals(saved.id, db.reminderDao().getCompletion(reminder.id, 1)!!.linkedCostId)
        val updated = db.reminderDao().getById(reminder.id)!!
        assertEquals("2026-08-10", updated.dueDate)
        assertEquals(10_200_000L, updated.dueOdoM)
        assertTrue(repo.undoLastReminderCompletion(reminder.id))
        assertEquals("2026-02-01", db.reminderDao().getById(reminder.id)!!.dueDate)
        // Undo restores the reminder schedule and retains the actual expense in the ledger.
        assertEquals(saved.id, db.costDao().getAll().single().id)
    }

    @Test
    fun `gallon and mile vehicles keep their units in the tank and in odometer messages`() = runBlocking {
        val vehicleId = (
            repo.createVehicleWithDefaultTank(
                "Truck", currency = "USD", distanceUnit = DistanceUnit.MI, initialOdoRaw = BigDecimal("1000"),
                volumeUnit = QuantityUnit.US_GAL, volumeEconomyUnit = EconomyUnit.MPG_US,
            ) as DomainResult.Ok
        ).value
        val tank = db.vehicleDao().getTanks(vehicleId).single()
        assertEquals("US_GAL", tank.displayUnit)
        assertEquals("MPG_US", tank.economyUnit)
        assertEquals("L", tank.canonicalUnit)

        val lower = repo.saveFuelEntry(
            SaveFuelCommand(
                vehicleId = vehicleId, tankId = tank.id, localDateTime = LocalDateTime.of(2030, 1, 1, 9, 0), zone = "UTC",
                odoRaw = BigDecimal("900"), odoUnit = DistanceUnit.MI, fuelType = FuelFamily.PETROL, quantity = BigDecimal.TEN,
                quantityUnit = QuantityUnit.US_GAL, unitPrice = null, paid = null, currency = "USD", fillKind = FillKind.FULL,
            )
        ) as DomainResult.Err
        assertTrue(lower.error.describe(), lower.error.describe().contains("1000 mi"))
    }

    @Test
    fun `backup reminder settings survive a reload`() = runBlocking {
        val prefs = PreferencesRepository(context)
        prefs.update { it.copy(lastManualBackupAt = "2026-06-01T00:00:00Z", backupReminderSnoozedUntil = "2026-07-01") }
        val reloaded = PreferencesRepository(context).current()
        assertEquals("2026-06-01T00:00:00Z", reloaded.lastManualBackupAt)
        assertEquals("2026-07-01", reloaded.backupReminderSnoozedUntil)
    }
}
