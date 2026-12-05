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
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.RowStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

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
            java.io.File("spec/fixtures/$relativePath"),
            java.io.File("../spec/fixtures/$relativePath"),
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
}
