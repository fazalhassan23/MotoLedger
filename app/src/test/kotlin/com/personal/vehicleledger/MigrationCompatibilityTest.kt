package com.personal.vehicleledger

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.util.TableInfo
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@Config(application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class MigrationCompatibilityTest {
    @Test
    fun `v1 database migrates through production builder preserving data and unknown capital`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(VehicleLedgerDatabase.DB_NAME)
        val schema = javaClass.getResourceAsStream(
            "/com.personal.vehicleledger.data.db.VehicleLedgerDatabase/1.json"
        )!!.bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(VehicleLedgerDatabase.DB_NAME)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        val entities = schema.getJSONArray("entities")
                        for (i in 0 until entities.length()) {
                            val entity = entities.getJSONObject(i)
                            val table = entity.getString("tableName")
                            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                            val indices = entity.getJSONArray("indices")
                            for (j in 0 until indices.length()) {
                                db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                            }
                        }
                        val queries = schema.getJSONArray("setupQueries")
                        for (i in 0 until queries.length()) db.execSQL(queries.getString(i))
                        VehicleLedgerDatabase.ensurePartialIndexesAndSeeds(db)
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }).build()
        )
        try {
            helper.writableDatabase.execSQL(
                "INSERT INTO vehicle (id,name,kind,currency,distance_unit,timezone,archived,sort_order,created_ms,updated_ms) " +
                    "VALUES ('legacy','Legacy car','CAR','BDT','KM','Asia/Dhaka',0,0,1000,2000)"
            )
            val legacyIndexes = TableInfo.read(helper.writableDatabase, "tracking_session").indices
            assertTrue("Native SQLite must expose the custom index to Room validation",
                legacyIndexes != null && legacyIndexes.any { it.name == "only_one_active_session" })
            helper.writableDatabase.execSQL(
                "INSERT INTO tracking_session (id,vehicle_id,singleton,status,started_ms,segment_no,trigger) " +
                    "VALUES ('legacy-session','legacy',1,'PAUSED',1000,0,'MANUAL')"
            )
            helper.writableDatabase.execSQL(
                "INSERT INTO tank (id,vehicle_id,slot,name,fuel_family,dimension,canonical_unit,display_unit,economy_unit,active) " +
                    "VALUES ('legacy-tank','legacy',1,'Petrol','PETROL','VOLUME','L','L','KM_PER_L',1)"
            )
        } finally {
            helper.close()
        }
        val db = VehicleLedgerDatabase.create(context)
        try {
            // Opening Room validates every table against the generated v2 schema.
            assertEquals(2, db.openHelper.writableDatabase.version)
            val vehicle = db.vehicleDao().getById("legacy")!!
            assertEquals("Legacy car", vehicle.name)
            assertEquals(1000L, vehicle.createdMs)
            assertEquals(2000L, vehicle.updatedMs)
            assertNull(vehicle.purchasePriceDecimal)
            assertNull(vehicle.purchaseDate)
            assertNull(vehicle.resaleValueDecimal)
            assertEquals("legacy-tank", db.vehicleDao().getTanks("legacy").single().id)
            db.openHelper.writableDatabase.query("PRAGMA foreign_keys").use {
                assertTrue(it.moveToFirst())
                assertEquals(1, it.getInt(0))
            }
            db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            db.vehicleDao().upsert(vehicle.copy(purchasePriceDecimal = "250000.25", purchaseDate = "2026-01-01", resaleValueDecimal = "200000.10"))
            assertEquals("250000.25", db.vehicleDao().getById("legacy")!!.purchasePriceDecimal)
            db.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE name='only_one_active_session'").use {
                assertTrue(it.moveToFirst())
            }
            assertEquals("legacy-session", db.tripDao().getActiveSession()!!.id)
            var duplicateRejected = false
            try {
                db.tripDao().insertSession(TrackingSessionEntity(
                    "second-session", "legacy", null, 1, "RECORDING", 2000L, 2000L, 0, "MANUAL",
                ))
            } catch (_: SQLiteConstraintException) {
                duplicateRejected = true
            }
            assertTrue("Migrated partial index must still reject a second active session", duplicateRejected)
            db.tripDao().insertSession(TrackingSessionEntity(
                "ended-session", "legacy", null, 1, "ENDED", 2000L, 2000L, 0, "MANUAL",
            ))
            assertEquals("legacy-session", db.tripDao().getActiveSession()!!.id)
        } finally {
            db.close()
            context.deleteDatabase(VehicleLedgerDatabase.DB_NAME)
        }
    }
}
