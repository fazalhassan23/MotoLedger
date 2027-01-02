package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.PreferencesRepository
import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.ConflictChoice
import com.personal.vehicleledger.importexport.FuelioImportEngine
import com.personal.vehicleledger.importexport.NativeBackupEngine
import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.backup.NativeArchiveCodec
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.RowStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class ImportAndBackupIntegrationTest {
    private lateinit var context: Context
    private lateinit var db: VehicleLedgerDatabase
    private lateinit var mediaStore: MediaStoreManager
    private lateinit var prefs: PreferencesRepository
    private lateinit var repo: LedgerRepository
    private lateinit var importer: FuelioImportEngine
    private lateinit var backupEngine: NativeBackupEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = VehicleLedgerDatabase.create(context, inMemory = true)
        mediaStore = MediaStoreManager(context)
        prefs = PreferencesRepository(context)
        repo = LedgerRepository(db, mediaStore) { 1_700_000_000_000L }
        importer = FuelioImportEngine(context, repo, mediaStore) { 1_700_000_000_000L }
        backupEngine = NativeBackupEngine(context, repo, prefs, mediaStore) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun readRootFixture(relativePath: String): ByteArray {
        val candidates = listOf(
            File("spec/fixtures/$relativePath"),
            File("../spec/fixtures/$relativePath"),
        )
        return candidates.first { it.exists() }.readBytes()
    }

    @Test
    fun `TC-FR-22 full zip import reconciles totals, links photos, creates GPX trip and reimport is idempotent`() = runBlocking {
        val zipBytes = readRootFixture("synthetic-full.fuelio.zip")
        val inspectRes = importer.inspectBytes("synthetic-full.fuelio.zip", zipBytes, "ns1", MappingOptions(currency = "BDT", zone = "Asia/Dhaka"))
        assertTrue("Expected inspect Ok, got: $inspectRes", inspectRes is DomainResult.Ok)
        val preview = (inspectRes as DomainResult.Ok).value
        val commitRes = importer.commit(ApprovedImportPlan(preview, allowUnresolved = true), backupEngine)
        assertTrue("Expected commit Ok, got: $commitRes", commitRes is DomainResult.Ok)
        val report = (commitRes as DomainResult.Ok).value

        assertEquals(1, report.vehicleCount)
        assertEquals(3, report.fuelCount)
        assertEquals(2, report.actualCostCount)
        assertEquals(1, report.templateCount)
        assertEquals(1, report.stationCount)
        assertEquals(2, report.attachmentCount)
        assertEquals(1, report.gpxTripCount)
        assertEquals(1, report.unknownMemberCount)
        assertEquals("8700", report.targetFuelPaid)
        assertEquals("500", report.targetExpense)
        assertEquals("200", report.targetIncome)

        // Verify consumption segment computed: 500 km, 40 L
        val vId = db.vehicleDao().getAll().single().id
        assertEquals(500_000L, db.fuelDao().getSegments(vId).single().distanceM)

        // Reimport identical archive -> all rows classified DUPLICATE, 0 new rows added
        val preview2 = (importer.inspectBytes("synthetic-full.fuelio.zip", zipBytes, "ns1", MappingOptions(currency = "BDT", zone = "Asia/Dhaka")) as DomainResult.Ok).value
        assertTrue(preview2.classifiedOutcomes.filter { it.outcome.targetKind in setOf("FUEL", "COST", "COST_TEMPLATE") }.all { it.effectiveStatus == RowStatus.DUPLICATE })
        val report2 = (importer.commit(ApprovedImportPlan(preview2, allowUnresolved = true), backupEngine) as DomainResult.Ok).value
        assertEquals(0, report2.fuelCount)
        assertEquals(0, report2.actualCostCount)
        assertEquals(3, db.fuelDao().getAll().size)

        // Modify a row in CSV -> triggers CONFLICT and supports USE_SOURCE resolution
        val csvMod = String(readRootFixture("synthetic-fuelio.csv"), Charsets.UTF_8).replace("Closing", "Closing-Edited")
        val preview3 = (importer.inspectBytes("synthetic-fuelio.csv", csvMod.toByteArray(), "ns1", MappingOptions(currency = "BDT", zone = "Asia/Dhaka")) as DomainResult.Ok).value
        val conflicts = preview3.classifiedOutcomes.filter { it.effectiveStatus == RowStatus.CONFLICT }
        assertEquals(1, conflicts.size)
        val key = conflicts.single().outcome.sourceKey!!
        val report3 = (importer.commit(ApprovedImportPlan(preview3, conflictResolutions = mapOf(key to ConflictChoice.USE_SOURCE)), backupEngine) as DomainResult.Ok).value
        assertEquals(1, report3.fuelCount)
        assertEquals(3, db.fuelDao().getAll().size)
    }

    @Test
    fun `TC-FR-23 encrypted native backup restores identically into fresh database and rejects wrong password`() = runBlocking {
        val zipBytes = readRootFixture("synthetic-full.fuelio.zip")
        val inspectRes = importer.inspectBytes("synthetic-full.fuelio.zip", zipBytes)
        assertTrue("Expected inspect Ok, got: $inspectRes", inspectRes is DomainResult.Ok)
        val preview = (inspectRes as DomainResult.Ok).value
        val commitRes = importer.commit(ApprovedImportPlan(preview, allowUnresolved = true), backupEngine)
        assertTrue("Expected commit Ok, got: $commitRes", commitRes is DomainResult.Ok)

        val baos = ByteArrayOutputStream()
        val exportRes = backupEngine.exportToStream(baos, password = "OwnerSecretPassword123")
        assertTrue(exportRes is DomainResult.Ok)
        val archiveBytes = baos.toByteArray()

        // Wipe database completely (simulating fresh install)
        repo.wipeAllData()
        assertEquals(0, db.vehicleDao().getAll().size)

        // Wrong password fails cleanly without partial write
        val wrongRes = backupEngine.restoreFromStream(ByteArrayInputStream(archiveBytes), password = "bad-password")
        assertTrue(wrongRes is DomainResult.Err)
        assertTrue((wrongRes as DomainResult.Err).error is DomainError.CorruptArchive)
        assertEquals(0, db.vehicleDao().getAll().size)

        // Correct password restores exact counts & totals
        val okRes = backupEngine.restoreFromStream(ByteArrayInputStream(archiveBytes), password = "OwnerSecretPassword123")
        assertTrue(okRes is DomainResult.Ok)
        assertEquals(1, db.vehicleDao().getAll().size)
        assertEquals(3, db.fuelDao().getAll().size)
        assertEquals(2, db.costDao().getAll().size)
        assertEquals(1, db.tripDao().getAll().size)
    }

    @Test
    fun `multi-vehicle Fuelio zip import creates distinct vehicles and isolates ledger records across switches`() = runBlocking {
        val carCsv = """
            "## Vehicle"
            "Name","Description","DistUnit","FuelUnit","ConsumptionUnit","ImportCSVDateFormat","Make","Model","Year","TankCount","Tank1Type","Active","Tank1Capacity","guid"
            "Toyota Allion 2009","","0","0","3","yyyy-MM-dd","Toyota","Allion","2009","1","100","1","60.0","car-guid-1"
            "## Log"
            "Data","Odo (km)","Fuel (litres)","Full","Price (optional)","UniqueId","guid"
            "2026-10-10 11:31","16717.0","35.0","1","5250.0","1","car-fuel-1"
            "## CostCategories"
            "CostTypeID","Name"
            "1","Service"
            "## Costs"
            "CostTitle","Date","Cost","Odo","CostTypeID","UniqueId","guid"
            "Allion Oil","2026-10-01 10:00","4500","16600","1","1","car-cost-1"
            "## TripLog"
            "StartDate","EndDate","StartName","EndName","TripDist","TripDuration","guid"
            "2026-10-05 08:00","2026-10-05 08:45","Dhaka","Gazipur","28000","2700","car-trip-1"
        """.trimIndent()

        val scooterCsv = """
            "## Vehicle"
            "Name","Description","DistUnit","FuelUnit","ConsumptionUnit","ImportCSVDateFormat","Make","Model","Year","TankCount","Tank1Type","Active","Tank1Capacity","guid"
            "TVS NTorq","125cc Scooter","0","0","3","yyyy-MM-dd","TVS","Ntorq","2025","1","100","1","5.2","scoot-guid-2"
            "## Log"
            "Data","Odo (km)","Fuel (litres)","Full","Price (optional)","UniqueId","guid"
            "2026-12-01 09:00","5100.0","3.5","1","560.0","10","scoot-fuel-1"
            "2026-12-02 10:00","5220.0","3.6","1","576.0","11","scoot-fuel-2"
            "## CostCategories"
            "CostTypeID","Name"
            "1","Service"
            "## Costs"
            "CostTitle","Date","Cost","Odo","CostTypeID","UniqueId","guid"
            "NTorq Service","2026-11-20 12:00","800","5000","1","10","scoot-cost-1"
            "2nd Service","2026-11-25 14:00","600","5050","1","11","scoot-cost-2"
            "## TripLog"
            "StartDate","EndDate","StartName","EndName","TripDist","TripDuration","guid"
            "2026-12-01 08:30","2026-12-01 08:50","Home","Office","6500","1200","scoot-trip-1"
            "2026-12-02 09:00","2026-12-02 09:20","Office","Home","6800","1200","scoot-trip-2"
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("vehicle-1-local.csv"))
            zos.write(carCsv.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("vehicle-2-local.csv"))
            zos.write(scooterCsv.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val inspectRes = importer.inspectBytes(
            "multi-vehicle.fuelio.zip",
            baos.toByteArray(),
            "ns-multi",
            MappingOptions(currency = "BDT", zone = "Asia/Dhaka"),
        )
        assertTrue("Expected Ok preview, got $inspectRes", inspectRes is DomainResult.Ok)
        val preview = (inspectRes as DomainResult.Ok).value
        val commitRes = importer.commit(ApprovedImportPlan(preview, allowUnresolved = true), backupEngine)
        assertTrue("Expected Ok commit, got $commitRes", commitRes is DomainResult.Ok)
        val report = (commitRes as DomainResult.Ok).value

        assertEquals(2, report.vehicleCount)
        assertEquals(3, report.fuelCount)
        assertEquals(3, report.actualCostCount)
        assertEquals(3, report.tripLogCount)

        val vehicles = db.vehicleDao().getAll()
        assertEquals(2, vehicles.size)
        val car = vehicles.first { it.name == "Toyota Allion 2009" }
        val scooter = vehicles.first { it.name == "TVS NTorq" }
        assertEquals("CAR", car.kind)
        assertEquals("SCOOTER", scooter.kind)

        assertEquals(1, db.fuelDao().getByVehicle(car.id).size)
        assertEquals(2, db.fuelDao().getByVehicle(scooter.id).size)
        assertEquals(1, db.costDao().getByVehicle(car.id).size)
        assertEquals(2, db.costDao().getByVehicle(scooter.id).size)
        assertEquals(1, db.tripDao().getByVehicle(car.id).size)
        assertEquals(2, db.tripDao().getByVehicle(scooter.id).size)

        prefs.setActiveVehicle(car.id)
        assertEquals(car.id, prefs.current().activeVehicleId)
        prefs.setActiveVehicle(scooter.id)
        assertEquals(scooter.id, prefs.current().activeVehicleId)
    }
    @Test
    fun `v1 pvl zip without capital fields restores legacy vehicle and tank`() = runBlocking {
        // Literal pre-v2 payloads ensure newly added serializer defaults cannot mask missing fields.
        val files = mapOf(
            "data/vehicles.jsonl" to """{"id":"legacy","name":"Legacy car","kind":"CAR","currency":"BDT","distanceUnit":"KM","timezone":"Asia/Dhaka","createdMs":1000,"updatedMs":2000}""".toByteArray(),
            "data/tanks.jsonl" to """{"id":"legacy-tank","vehicleId":"legacy","slot":1,"name":"Petrol","fuelFamily":"PETROL","dimension":"VOLUME","canonicalUnit":"L","displayUnit":"L","economyUnit":"KM_PER_L"}""".toByteArray(),
        )
        for (password in listOf(null, "synthetic-test-password")) {
            val archive = ByteArrayOutputStream()
            val manifest = NativeArchiveCodec.write(
                output = archive, appVersion = "1.0.0", exportedAt = "2026-01-01T00:00:00Z",
                algorithmVersion = 1, counts = mapOf("vehicles" to 1, "tanks" to 1),
                files = files, password = password,
            )
            assertEquals(1, manifest.schemaVersion)
            repo.createVehicleWithDefaultTank("Replaced by restore")
            val result = backupEngine.restoreFromStream(ByteArrayInputStream(archive.toByteArray()), password)
            assertTrue("Expected legacy restore success: $result", result is DomainResult.Ok)
            val vehicle = db.vehicleDao().getAll().single()
            assertEquals("legacy", vehicle.id)
            assertEquals("Legacy car", vehicle.name)
            assertEquals(1000L, vehicle.createdMs)
            Assert.assertNull(vehicle.purchasePriceDecimal)
            Assert.assertNull(vehicle.purchaseDate)
            Assert.assertNull(vehicle.resaleValueDecimal)
            assertEquals("legacy-tank", db.vehicleDao().getTanks(vehicle.id).single().id)
            db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertTrue(!it.moveToFirst()) }
        }
    }

}
