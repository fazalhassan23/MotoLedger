package com.personal.vehicleledger.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        VehicleEntity::class,
        TankEntity::class,
        OdoSegmentEntity::class,
        OdoObservationEntity::class,
        StationEntity::class,
        FavoriteStationEntity::class,
        StationPriceEntity::class,
        WeatherObservationEntity::class,
        FuelEntryEntity::class,
        ConsumptionSegmentEntity::class,
        CostCategoryEntity::class,
        CostTemplateEntity::class,
        CostEntryEntity::class,
        ReminderEntity::class,
        ReminderCompletionEntity::class,
        TripCategoryEntity::class,
        WorkScheduleEntity::class,
        TripEntity::class,
        TrackingSessionEntity::class,
        TripPointEntity::class,
        TripStopEntity::class,
        BluetoothBindingEntity::class,
        MediaEntity::class,
        AttachmentEntity::class,
        RoutePlanEntity::class,
        RouteStopEntity::class,
        ImportSessionEntity::class,
        ImportRowEntity::class,
        ImportIdentityEntity::class,
        ImportVehicleBindingEntity::class,
        BackupJobEntity::class,
        RecoveryJournalEntity::class,
        NotificationDeliveryEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class VehicleLedgerDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun odometerDao(): OdometerDao
    abstract fun fuelDao(): FuelDao
    abstract fun costDao(): CostDao
    abstract fun reminderDao(): ReminderDao
    abstract fun tripDao(): TripDao
    abstract fun stationDao(): StationDao
    abstract fun mediaDao(): MediaDao
    abstract fun routeDao(): RouteDao
    abstract fun importBackupDao(): ImportBackupDao

    companion object {
        const val DB_NAME = "vehicle_ledger.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Room validates indexes before onOpen and cannot model this partial index.
                // Drop only its metadata during the upgrade; onOpen recreates it before use.
                db.execSQL("DROP INDEX IF EXISTS only_one_active_session")
                db.execSQL("ALTER TABLE vehicle ADD COLUMN purchase_price_decimal TEXT")
                db.execSQL("ALTER TABLE vehicle ADD COLUMN purchase_date TEXT")
                db.execSQL("ALTER TABLE vehicle ADD COLUMN resale_value_decimal TEXT")
            }
        }

        fun create(context: Context, inMemory: Boolean = false): VehicleLedgerDatabase {
            val builder = if (inMemory) {
                Room.inMemoryDatabaseBuilder(context.applicationContext, VehicleLedgerDatabase::class.java)
                    .allowMainThreadQueries()
            } else {
                Room.databaseBuilder(context.applicationContext, VehicleLedgerDatabase::class.java, DB_NAME)
            }
            return builder
                .addMigrations(MIGRATION_1_2)
                .addCallback(DatabaseCallback())
                .build()
        }

        fun ensurePartialIndexesAndSeeds(db: SupportSQLiteDatabase) {
            db.execSQL("PRAGMA foreign_keys=ON")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS only_one_active_session " +
                    "ON tracking_session(singleton) " +
                    "WHERE status IN ('STARTING','RECORDING','PAUSED','FINALIZING','RECOVERABLE')"
            )
            seedDefaults(db)
        }

        private fun seedDefaults(db: SupportSQLiteDatabase) {
            val now = System.currentTimeMillis()
            val defaultCategories = listOf(
                Triple("cat_service", "Service", 1),
                Triple("cat_repairs", "Repairs", 2),
                Triple("cat_tyres", "Tyres", 3),
                Triple("cat_oil", "Oil", 4),
                Triple("cat_insurance", "Insurance", 5),
                Triple("cat_registration", "Registration", 6),
                Triple("cat_tax", "Tax", 7),
                Triple("cat_parking", "Parking", 8),
                Triple("cat_toll", "Toll", 9),
                Triple("cat_wash", "Wash", 10),
                Triple("cat_accessories", "Accessories", 11),
                Triple("cat_finance", "Finance", 12),
                Triple("cat_other", "Other", 13),
            )
            for ((id, name, order) in defaultCategories) {
                db.execSQL(
                    "INSERT OR IGNORE INTO cost_category(id, name, color, icon, sort_order, archived, created_ms) VALUES (?, ?, NULL, NULL, ?, 0, ?)",
                    arrayOf<Any>(id, name, order, now),
                )
            }
            val defaultTripCats = listOf(
                "tcat_private" to "Private",
                "tcat_work" to "Work",
            )
            for ((id, name) in defaultTripCats) {
                db.execSQL(
                    "INSERT OR IGNORE INTO trip_category(id, name, color, archived) VALUES (?, ?, NULL, 0)",
                    arrayOf<Any>(id, name),
                )
            }
        }
    }

    private class DatabaseCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            ensurePartialIndexesAndSeeds(db)
        }

        override fun onOpen(db: SupportSQLiteDatabase) {
            super.onOpen(db)
            // Configure the entire Android connection pool, including WAL reader connections.
            db.setForeignKeyConstraintsEnabled(true)
            ensurePartialIndexesAndSeeds(db)
        }
    }
}
