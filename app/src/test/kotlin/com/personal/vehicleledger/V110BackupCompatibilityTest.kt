package com.personal.vehicleledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.PreferencesRepository
import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import com.personal.vehicleledger.importexport.NativeBackupEngine
import com.pvl.domain.DomainResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Version 2.0 installs beside v1.1.0, so a backup file is the only way to carry records over.
 * The fixtures were written by the v1.1.0 tag's own backup code from the synthetic Fuelio data.
 */
@RunWith(RobolectricTestRunner::class)
class V110BackupCompatibilityTest {
    private lateinit var db: VehicleLedgerDatabase
    private lateinit var mediaStore: MediaStoreManager
    private lateinit var engine: NativeBackupEngine

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = VehicleLedgerDatabase.create(context, inMemory = true)
        mediaStore = MediaStoreManager(context)
        val repo = LedgerRepository(db, mediaStore)
        engine = NativeBackupEngine(context, repo, PreferencesRepository(context), mediaStore)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `plain v1_1_0 backup restores every record and photo`() = assertRestores("v1.1.0-plain.pvl.zip", null)

    @Test
    fun `encrypted v1_1_0 backup restores with its password`() =
        assertRestores("v1.1.0-encrypted.pvl.zip", "correct horse")

    @Test
    fun `encrypted v1_1_0 backup is refused with the wrong password`() = runBlocking {
        val result = fixture("v1.1.0-encrypted.pvl.zip").use { engine.restoreFromStream(it, "wrong") }
        assertTrue("Expected a refusal, got $result", result is DomainResult.Err)
        assertTrue(db.vehicleDao().getAll().isEmpty())
    }

    private fun assertRestores(name: String, password: String?) = runBlocking {
        val result = fixture(name).use { engine.restoreFromStream(it, password) }
        assertTrue("Restore failed: $result", result is DomainResult.Ok)

        assertEquals(1, db.vehicleDao().getAll().size)
        assertEquals(1, db.vehicleDao().getAllTanks().size)
        assertEquals(3, db.fuelDao().getAll().size)
        assertEquals(2, db.costDao().getAll().size)
        assertEquals(1, db.tripDao().getAll().size)
        val media = db.mediaDao().getAllMedia()
        assertEquals(3, media.size)
        media.forEach { assertTrue("Missing ${it.relativePath}", mediaStore.resolveFile(it.relativePath).exists()) }
        db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
    }

    private fun fixture(name: String) = checkNotNull(javaClass.getResourceAsStream("/backups/$name")) { name }
}
