package com.personal.vehicleledger

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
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

@org.robolectric.annotation.Config(application = android.app.Application::class)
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
        } finally {
            db.close()
            context.deleteDatabase(VehicleLedgerDatabase.DB_NAME)
        }
    }
}
