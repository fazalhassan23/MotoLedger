package com.personal.vehicleledger

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.db.MediaEntity
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.ImportMode
import com.personal.vehicleledger.ui.MainViewModel
import com.pvl.domain.DomainResult
import com.pvl.domain.fuelio.MappingOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File

/** Nothing private stays behind after a wipe, and nothing is lost or opened by accident. */
@RunWith(RobolectricTestRunner::class)
class DataSafetyTest {
    private lateinit var app: VehicleLedgerApp
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        container = AppContainer(app, inMemoryDb = true)
        app.replaceContainerForTest(container)
    }

    @After
    fun tearDown() = container.db.close()

    private suspend fun replaceEverything(): DomainResult<*> {
        val export = """
            car_name,model,l/100km,odometer,km,litres,price,fuelup_date,missed_fuelup,partial_fuelup,brand
            New car,Suzuki,8.0,10500,500,40,1.5,2024-01-13,0,0,Shell
        """.trimIndent().toByteArray()
        val inspected = container.importEngine.inspectBytes("export.csv", export, "test", MappingOptions(), emptyMap())
        val preview = (inspected as DomainResult.Ok).value
        val plan = ApprovedImportPlan(preview, ImportMode.REPLACE, allowUnresolved = true)
        return container.importEngine.commit(plan, container.backupEngine)
    }

    private suspend fun vehicleNames() = container.db.vehicleDao().getAll().map { it.name }

    @Test
    fun replacingEverythingKeepsACopyThatBringsTheOldRecordsBack() = runBlocking {
        container.repo.createVehicleWithDefaultTank("Old bike")
        assertTrue(replaceEverything() is DomainResult.Ok)
        assertEquals(listOf("New car"), vehicleNames())

        assertTrue(container.backupEngine.restoreFromRecoveryCopy() is DomainResult.Ok)
        assertEquals(listOf("Old bike"), vehicleNames())
    }

    @Test
    fun nothingIsReplacedWhenTheSafetyCopyFails() = runBlocking {
        container.repo.createVehicleWithDefaultTank("Old bike")
        // A folder in the way of the file makes writing it fail.
        val blocker = File(app.filesDir, "pre_restore_recovery.pvl.zip.tmp").apply { mkdirs() }
        try {
            assertTrue(replaceEverything() is DomainResult.Err)
        } finally {
            blocker.delete()
        }
        assertEquals(listOf("Old bike"), vehicleNames())
    }

    @Test
    fun resettingSettingsKeepsAppLockOn() = runBlocking {
        container.prefs.update { it.copy(biometricLock = true, privacyMode = true) }
        container.prefs.resetToDefaults()
        assertTrue(container.prefs.current().biometricLock)
        assertFalse(container.prefs.current().privacyMode)
        container.prefs.update { it.copy(biometricLock = false) }
    }

    @Test
    fun settingsChangedAtTheSameMomentAreAllKept() = runBlocking {
        val before = container.prefs.current().mutedVehicleIds
        val added = (1..30).map { "vehicle-$it" }
        added.map { id ->
            async(Dispatchers.IO) { container.prefs.update { it.copy(mutedVehicleIds = it.mutedVehicleIds + id) } }
        }.awaitAll()
        assertEquals(before + added, container.prefs.current().mutedVehicleIds)
        container.prefs.update { it.copy(mutedVehicleIds = before) }
    }

    @Test
    fun wipeAlsoRemovesSharedCopiesScansAndTheCrashReport() = runBlocking {
        val shared = container.mediaStore.sharedDir.apply { mkdirs() }.resolve("report.pdf").apply { writeText("x") }
        val scan = container.mediaStore.stagingDir.resolve("scan.jpg").apply { writeText("x") }
        container.crashReports.writeCrash("main", IllegalStateException("x"))

        val wipe = MainViewModel(app).wipeAllData()
        val deadline = System.nanoTime() + 20_000_000_000
        while (wipe.isActive && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertTrue("the wipe did not finish", wipe.isCompleted)
        assertFalse(shared.exists())
        assertFalse(scan.exists())
        assertNull(container.crashReports.readLastCrash())
    }

    @Test
    fun onlyOldTemporaryFilesAreClearedAtStart() {
        val hour = 3_600_000L
        val old = container.mediaStore.stagingDir.resolve("old.jpg").apply { writeText("x") }
        old.setLastModified(System.currentTimeMillis() - 48 * hour)
        val fresh = container.mediaStore.stagingDir.resolve("fresh.jpg").apply { writeText("x") }

        container.mediaStore.deleteTemporaryFiles(olderThanMs = 24 * hour)

        assertFalse(old.exists())
        assertTrue(fresh.exists())
        fresh.delete()
    }

    @Test
    fun aPictureRecordWithoutAFileDoesNotStopTheBackup() = runBlocking {
        val record = MediaEntity(id = "m", relativePath = "", sha256 = "0", mimeType = "image/jpeg", byteLength = 1, createdMs = 1)
        container.db.mediaDao().upsertMedia(record)
        assertTrue(container.backupEngine.exportToStream(ByteArrayOutputStream(), null) is DomainResult.Ok)
    }
}
