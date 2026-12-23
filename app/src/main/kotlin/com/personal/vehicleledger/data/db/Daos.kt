package com.personal.vehicleledger.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicle ORDER BY archived ASC, sort_order ASC, created_ms ASC")
    fun observeAll(): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicle ORDER BY archived ASC, sort_order ASC, created_ms ASC")
    suspend fun getAll(): List<VehicleEntity>

    @Query("SELECT * FROM vehicle WHERE id = :id")
    suspend fun getById(id: String): VehicleEntity?

    @Upsert
    suspend fun upsert(vehicle: VehicleEntity)

    @Upsert
    suspend fun upsertAll(vehicles: List<VehicleEntity>)

    @Query("DELETE FROM vehicle WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM tank WHERE vehicle_id = :vehicleId ORDER BY slot ASC")
    fun observeTanks(vehicleId: String): Flow<List<TankEntity>>

    @Query("SELECT * FROM tank WHERE vehicle_id = :vehicleId ORDER BY slot ASC")
    suspend fun getTanks(vehicleId: String): List<TankEntity>

    @Query("SELECT * FROM tank ORDER BY vehicle_id, slot ASC")
    suspend fun getAllTanks(): List<TankEntity>

    @Upsert
    suspend fun upsertTank(tank: TankEntity)

    @Upsert
    suspend fun upsertTanks(tanks: List<TankEntity>)

    @Query("SELECT * FROM bluetooth_binding WHERE vehicle_id = :vehicleId")
    fun observeBluetoothBindings(vehicleId: String): Flow<List<BluetoothBindingEntity>>

    @Query("SELECT * FROM bluetooth_binding")
    suspend fun getAllBluetoothBindings(): List<BluetoothBindingEntity>

    @Query("SELECT * FROM bluetooth_binding WHERE association_key = :key AND enabled = 1")
    suspend fun findEnabledBluetoothBinding(key: String): BluetoothBindingEntity?

    @Upsert
    suspend fun upsertBluetoothBinding(binding: BluetoothBindingEntity)

    @Query("DELETE FROM bluetooth_binding WHERE id = :id")
    suspend fun deleteBluetoothBinding(id: String)
}

@Dao
interface OdometerDao {
    @Query("SELECT * FROM odo_segment WHERE vehicle_id = :vehicleId ORDER BY created_ms ASC")
    fun observeSegments(vehicleId: String): Flow<List<OdoSegmentEntity>>

    @Query("SELECT * FROM odo_segment WHERE vehicle_id = :vehicleId ORDER BY created_ms ASC")
    suspend fun getSegments(vehicleId: String): List<OdoSegmentEntity>

    @Query("SELECT * FROM odo_segment")
    suspend fun getAllSegments(): List<OdoSegmentEntity>

    @Upsert
    suspend fun upsertSegment(segment: OdoSegmentEntity)

    @Upsert
    suspend fun upsertSegments(segments: List<OdoSegmentEntity>)

    @Query("SELECT * FROM odo_observation WHERE vehicle_id = :vehicleId AND valid = 1 ORDER BY local_datetime ASC, source_ordinal ASC")
    suspend fun getValidObservations(vehicleId: String): List<OdoObservationEntity>

    @Query("SELECT * FROM odo_observation WHERE vehicle_id = :vehicleId ORDER BY local_datetime DESC, source_ordinal DESC")
    fun observeObservations(vehicleId: String): Flow<List<OdoObservationEntity>>

    @Query("SELECT * FROM odo_observation")
    suspend fun getAllObservations(): List<OdoObservationEntity>

    @Query("SELECT * FROM odo_observation WHERE id = :id")
    suspend fun getById(id: String): OdoObservationEntity?

    @Upsert
    suspend fun upsertObservation(obs: OdoObservationEntity)

    @Upsert
    suspend fun upsertObservations(obs: List<OdoObservationEntity>)

    @Query("DELETE FROM odo_observation WHERE id = :id")
    suspend fun deleteObservation(id: String)
}

@Dao
interface FuelDao {
    @Query("SELECT * FROM fuel_entry WHERE vehicle_id = :vehicleId ORDER BY local_datetime DESC, source_ordinal DESC, id DESC")
    fun observeByVehicle(vehicleId: String): Flow<List<FuelEntryEntity>>

    @Query("SELECT * FROM fuel_entry WHERE vehicle_id = :vehicleId AND tank_id = :tankId ORDER BY local_datetime ASC, source_ordinal ASC")
    suspend fun getByTankAsc(vehicleId: String, tankId: String): List<FuelEntryEntity>

    @Query("SELECT * FROM fuel_entry WHERE vehicle_id = :vehicleId ORDER BY local_datetime DESC, source_ordinal DESC")
    suspend fun getByVehicle(vehicleId: String): List<FuelEntryEntity>

    @Query("SELECT * FROM fuel_entry")
    suspend fun getAll(): List<FuelEntryEntity>

    @Query("SELECT * FROM fuel_entry WHERE id = :id")
    suspend fun getById(id: String): FuelEntryEntity?

    @Upsert
    suspend fun upsert(entry: FuelEntryEntity)

    @Upsert
    suspend fun upsertAll(entries: List<FuelEntryEntity>)

    @Query("DELETE FROM fuel_entry WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE fuel_entry SET station_label = :name WHERE station_id = :stationId AND (station_label IS NULL OR station_label = '')")
    suspend fun backfillStationLabel(stationId: String, name: String)

    @Query("SELECT * FROM consumption_segment WHERE vehicle_id = :vehicleId")
    fun observeSegments(vehicleId: String): Flow<List<ConsumptionSegmentEntity>>

    @Query("SELECT * FROM consumption_segment WHERE vehicle_id = :vehicleId")
    suspend fun getSegments(vehicleId: String): List<ConsumptionSegmentEntity>

    @Query("SELECT * FROM consumption_segment")
    suspend fun getAllSegments(): List<ConsumptionSegmentEntity>

    /** In the order they were written, which is also the order the screens read them in. */
    @Query("SELECT * FROM consumption_segment WHERE vehicle_id = :vehicleId AND tank_id = :tankId ORDER BY rowid ASC")
    suspend fun getSegmentsForTank(vehicleId: String, tankId: String): List<ConsumptionSegmentEntity>

    @Delete
    suspend fun deleteSegments(segments: List<ConsumptionSegmentEntity>)

    @Upsert
    suspend fun insertSegments(segments: List<ConsumptionSegmentEntity>)

    @Query("SELECT * FROM weather_observation")
    suspend fun getAllWeather(): List<WeatherObservationEntity>

    @Query("SELECT * FROM weather_observation WHERE id = :id")
    suspend fun getWeatherById(id: String): WeatherObservationEntity?

    @Upsert
    suspend fun upsertWeather(weather: WeatherObservationEntity)

    @Upsert
    suspend fun upsertAllWeather(weather: List<WeatherObservationEntity>)
}

@Dao
interface CostDao {
    @Query("SELECT * FROM cost_category ORDER BY archived ASC, sort_order ASC, name ASC")
    fun observeCategories(): Flow<List<CostCategoryEntity>>

    @Query("SELECT * FROM cost_category ORDER BY sort_order ASC, name ASC")
    suspend fun getCategories(): List<CostCategoryEntity>

    @Upsert
    suspend fun upsertCategory(cat: CostCategoryEntity)

    @Upsert
    suspend fun upsertCategories(cats: List<CostCategoryEntity>)

    @Query("UPDATE cost_entry SET category_id = :toCategoryId WHERE category_id = :fromCategoryId")
    suspend fun reassignCategory(fromCategoryId: String, toCategoryId: String)

    @Query("SELECT * FROM cost_entry WHERE vehicle_id = :vehicleId ORDER BY local_datetime DESC, source_ordinal DESC, id DESC")
    fun observeByVehicle(vehicleId: String): Flow<List<CostEntryEntity>>

    @Query("SELECT * FROM cost_entry WHERE vehicle_id = :vehicleId ORDER BY local_datetime DESC")
    suspend fun getByVehicle(vehicleId: String): List<CostEntryEntity>

    @Query("SELECT * FROM cost_entry")
    suspend fun getAll(): List<CostEntryEntity>

    @Query("SELECT * FROM cost_entry WHERE id = :id")
    suspend fun getById(id: String): CostEntryEntity?

    @Upsert
    suspend fun upsert(entry: CostEntryEntity)

    @Upsert
    suspend fun upsertAll(entries: List<CostEntryEntity>)

    @Query("DELETE FROM cost_entry WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM cost_template WHERE vehicle_id = :vehicleId ORDER BY anchor_date ASC")
    fun observeTemplates(vehicleId: String): Flow<List<CostTemplateEntity>>

    @Query("SELECT * FROM cost_template")
    suspend fun getAllTemplates(): List<CostTemplateEntity>

    @Query("SELECT * FROM cost_template WHERE id = :id")
    suspend fun getTemplateById(id: String): CostTemplateEntity?

    @Upsert
    suspend fun upsertTemplate(template: CostTemplateEntity)

    @Upsert
    suspend fun upsertTemplates(templates: List<CostTemplateEntity>)

    @Query("DELETE FROM cost_template WHERE id = :id")
    suspend fun deleteTemplateById(id: String)

    @Query("SELECT COUNT(*) FROM cost_entry WHERE template_id = :templateId AND occurrence_date = :occurrenceDate")
    suspend fun countTemplateOccurrence(templateId: String, occurrenceDate: String): Int
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminder WHERE vehicle_id = :vehicleId ORDER BY due_date ASC, due_odo_m ASC")
    fun observeByVehicle(vehicleId: String): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminder WHERE status = 'ACTIVE'")
    suspend fun getActiveReminders(): List<ReminderEntity>

    @Query("SELECT * FROM reminder")
    suspend fun getAll(): List<ReminderEntity>

    @Query("SELECT * FROM reminder WHERE id = :id")
    suspend fun getById(id: String): ReminderEntity?

    @Upsert
    suspend fun upsert(reminder: ReminderEntity)

    @Upsert
    suspend fun upsertAll(reminders: List<ReminderEntity>)

    @Query("DELETE FROM reminder WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM reminder_completion WHERE reminder_id = :reminderId ORDER BY occurrence DESC")
    fun observeCompletions(reminderId: String): Flow<List<ReminderCompletionEntity>>

    @Query("SELECT * FROM reminder_completion")
    suspend fun getAllCompletions(): List<ReminderCompletionEntity>

    @Query("SELECT * FROM reminder_completion WHERE reminder_id = :reminderId AND occurrence = :occurrence")
    suspend fun getCompletion(reminderId: String, occurrence: Int): ReminderCompletionEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCompletion(completion: ReminderCompletionEntity): Long

    @Upsert
    suspend fun upsertCompletions(completions: List<ReminderCompletionEntity>)

    @Query("DELETE FROM reminder_completion WHERE id = :id")
    suspend fun deleteCompletion(id: String)

    @Query("SELECT * FROM notification_delivery")
    suspend fun getAllNotificationDeliveries(): List<NotificationDeliveryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNotificationDelivery(delivery: NotificationDeliveryEntity): Long
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trip_category ORDER BY archived ASC, name ASC")
    fun observeCategories(): Flow<List<TripCategoryEntity>>

    @Query("SELECT * FROM trip_category")
    suspend fun getCategories(): List<TripCategoryEntity>

    @Upsert
    suspend fun upsertCategory(cat: TripCategoryEntity)

    @Upsert
    suspend fun upsertCategories(cats: List<TripCategoryEntity>)

    @Query("SELECT * FROM work_schedule")
    fun observeWorkSchedules(): Flow<List<WorkScheduleEntity>>

    @Query("SELECT * FROM work_schedule")
    suspend fun getWorkSchedules(): List<WorkScheduleEntity>

    @Upsert
    suspend fun upsertWorkSchedule(ws: WorkScheduleEntity)

    @Upsert
    suspend fun upsertWorkSchedules(ws: List<WorkScheduleEntity>)

    @Query("DELETE FROM work_schedule WHERE id = :id")
    suspend fun deleteWorkSchedule(id: String)

    @Query("SELECT * FROM trip WHERE vehicle_id = :vehicleId ORDER BY start_local DESC, id DESC")
    fun observeByVehicle(vehicleId: String): Flow<List<TripEntity>>

    @Query("SELECT * FROM trip WHERE vehicle_id = :vehicleId ORDER BY start_local DESC")
    suspend fun getByVehicle(vehicleId: String): List<TripEntity>

    @Query("SELECT * FROM trip")
    suspend fun getAll(): List<TripEntity>

    @Query("SELECT * FROM trip WHERE id = :id")
    suspend fun getById(id: String): TripEntity?

    @Upsert
    suspend fun upsert(trip: TripEntity)

    @Upsert
    suspend fun upsertAll(trips: List<TripEntity>)

    @Query("DELETE FROM trip WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM tracking_session WHERE status IN ('STARTING','RECORDING','PAUSED','FINALIZING','RECOVERABLE') LIMIT 1")
    fun observeActiveSession(): Flow<TrackingSessionEntity?>

    @Query("SELECT * FROM tracking_session WHERE status IN ('STARTING','RECORDING','PAUSED','FINALIZING','RECOVERABLE') LIMIT 1")
    suspend fun getActiveSession(): TrackingSessionEntity?

    @Query("SELECT * FROM tracking_session")
    suspend fun getAllSessions(): List<TrackingSessionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(session: TrackingSessionEntity)

    @Update
    suspend fun updateSession(session: TrackingSessionEntity)

    /**
     * Marks a recording the app didn't get to end. One that was started or resumed since [appStartedMs] is left
     * alone: Bluetooth or the tile can start the app and a trip at the same moment.
     */
    @Query(
        "UPDATE tracking_session SET status = 'RECOVERABLE' " +
            "WHERE status = 'RECORDING' AND COALESCE(last_checkpoint_ms, started_ms) < :appStartedMs"
    )
    suspend fun markInterruptedSessions(appStartedMs: Long)

    @Upsert
    suspend fun upsertSessions(sessions: List<TrackingSessionEntity>)

    @Query("SELECT * FROM trip_point WHERE trip_id = :tripId ORDER BY seq ASC")
    fun observePoints(tripId: String): Flow<List<TripPointEntity>>

    @Query("SELECT * FROM trip_point WHERE trip_id = :tripId ORDER BY seq ASC")
    suspend fun getPoints(tripId: String): List<TripPointEntity>

    @Query("SELECT * FROM trip_point ORDER BY trip_id, seq ASC")
    suspend fun getAllPoints(): List<TripPointEntity>

    @Query("SELECT COALESCE(MAX(seq), -1) FROM trip_point WHERE trip_id = :tripId")
    suspend fun maxSeq(tripId: String): Int

    @Upsert
    suspend fun insertPoints(points: List<TripPointEntity>)

    @Query("UPDATE trip_point SET accepted = :accepted, rejection_reason = :reason WHERE trip_id = :tripId AND segment_no = :segmentNo AND elapsed_nanos = :elapsedNanos")
    suspend fun reviewPoint(tripId: String, segmentNo: Int, elapsedNanos: Long, accepted: Int, reason: String?)

    @Query("DELETE FROM trip_point WHERE trip_id = :tripId")
    suspend fun deletePoints(tripId: String)

    @Query("SELECT * FROM trip_stop WHERE trip_id = :tripId ORDER BY start_ms ASC")
    fun observeStops(tripId: String): Flow<List<TripStopEntity>>

    @Query("SELECT * FROM trip_stop WHERE trip_id = :tripId ORDER BY start_ms ASC")
    suspend fun getStops(tripId: String): List<TripStopEntity>

    @Query("SELECT * FROM trip_stop")
    suspend fun getAllStops(): List<TripStopEntity>

    @Query("DELETE FROM trip_stop WHERE trip_id = :tripId")
    suspend fun deleteStops(tripId: String)

    @Upsert
    suspend fun insertStops(stops: List<TripStopEntity>)
}

@Dao
interface StationDao {
    @Query("SELECT * FROM station ORDER BY name ASC")
    fun observeStations(): Flow<List<StationEntity>>

    @Query("SELECT * FROM station ORDER BY name ASC")
    suspend fun getAll(): List<StationEntity>

    @Query("SELECT * FROM station WHERE id = :id")
    suspend fun getById(id: String): StationEntity?

    @Upsert
    suspend fun upsert(station: StationEntity)

    @Upsert
    suspend fun upsertAll(stations: List<StationEntity>)

    @Query("DELETE FROM station WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM favorite_station WHERE vehicle_id = :vehicleId")
    fun observeFavorites(vehicleId: String): Flow<List<FavoriteStationEntity>>

    @Query("SELECT * FROM favorite_station")
    suspend fun getAllFavorites(): List<FavoriteStationEntity>

    @Upsert
    suspend fun upsertFavorite(fav: FavoriteStationEntity)

    @Upsert
    suspend fun upsertFavorites(favs: List<FavoriteStationEntity>)

    @Query("DELETE FROM favorite_station WHERE vehicle_id = :vehicleId AND station_id = :stationId")
    suspend fun deleteFavorite(vehicleId: String, stationId: String)

    @Query("SELECT * FROM station_price ORDER BY observed_ms DESC")
    fun observePrices(): Flow<List<StationPriceEntity>>

    @Query("SELECT * FROM station_price WHERE station_id = :stationId ORDER BY observed_ms DESC")
    suspend fun getPricesForStation(stationId: String): List<StationPriceEntity>

    @Query("SELECT * FROM station_price")
    suspend fun getAllPrices(): List<StationPriceEntity>

    @Upsert
    suspend fun upsertPrice(price: StationPriceEntity)

    @Upsert
    suspend fun upsertPrices(prices: List<StationPriceEntity>)
}

@Dao
interface MediaDao {
    @Query("SELECT * FROM media WHERE sha256 = :sha256 LIMIT 1")
    suspend fun findBySha256(sha256: String): MediaEntity?

    @Query("SELECT * FROM media WHERE id IN (:ids)")
    suspend fun getMediaByIds(ids: List<String>): List<MediaEntity>

    @Query("SELECT * FROM media")
    suspend fun getAllMedia(): List<MediaEntity>

    @Upsert
    suspend fun upsertMedia(media: MediaEntity)

    @Upsert
    suspend fun upsertAllMedia(media: List<MediaEntity>)

    @Query("SELECT * FROM attachment WHERE fuel_id = :fuelId")
    fun observeForFuel(fuelId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachment WHERE cost_id = :costId")
    fun observeForCost(costId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachment WHERE vehicle_id = :vehicleId")
    fun observeForVehicle(vehicleId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachment WHERE vehicle_id = :vehicleId")
    suspend fun getForVehicle(vehicleId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachment")
    suspend fun getAllAttachments(): List<AttachmentEntity>

    @Upsert
    suspend fun upsertAttachment(att: AttachmentEntity)

    @Upsert
    suspend fun upsertAllAttachments(atts: List<AttachmentEntity>)

    @Query("DELETE FROM attachment WHERE id = :id")
    suspend fun deleteAttachment(id: String)

    @Query("SELECT * FROM media WHERE id NOT IN (SELECT DISTINCT media_id FROM attachment) AND id NOT IN (SELECT DISTINCT archive_media_id FROM import_session WHERE archive_media_id IS NOT NULL)")
    suspend fun findUnreferencedMedia(): List<MediaEntity>

    @Query("DELETE FROM media WHERE id = :id")
    suspend fun deleteMediaById(id: String)
}

@Dao
interface RouteDao {
    @Query("SELECT * FROM route_plan WHERE vehicle_id = :vehicleId ORDER BY created_ms DESC")
    fun observeByVehicle(vehicleId: String): Flow<List<RoutePlanEntity>>

    @Query("SELECT * FROM route_plan")
    suspend fun getAllPlans(): List<RoutePlanEntity>

    @Upsert
    suspend fun upsertPlan(plan: RoutePlanEntity)

    @Upsert
    suspend fun upsertAllPlans(plans: List<RoutePlanEntity>)

    @Query("SELECT * FROM route_stop WHERE plan_id = :planId ORDER BY seq ASC")
    suspend fun getStops(planId: String): List<RouteStopEntity>

    @Query("SELECT * FROM route_stop")
    suspend fun getAllStops(): List<RouteStopEntity>

    @Upsert
    suspend fun upsertStops(stops: List<RouteStopEntity>)

    @Query("DELETE FROM route_plan WHERE id = :id")
    suspend fun deletePlan(id: String)
}

@Dao
interface ImportBackupDao {
    @Query("SELECT * FROM import_session ORDER BY created_ms DESC")
    fun observeSessions(): Flow<List<ImportSessionEntity>>

    @Query("SELECT * FROM import_session")
    suspend fun getAllSessions(): List<ImportSessionEntity>

    @Query("SELECT * FROM import_session WHERE id = :id")
    suspend fun getSession(id: String): ImportSessionEntity?

    @Upsert
    suspend fun upsertSession(session: ImportSessionEntity)

    @Upsert
    suspend fun upsertSessions(sessions: List<ImportSessionEntity>)

    @Query("SELECT * FROM import_row WHERE session_id = :sessionId ORDER BY row_no ASC")
    suspend fun getRows(sessionId: String): List<ImportRowEntity>

    @Query("SELECT * FROM import_row")
    suspend fun getAllRows(): List<ImportRowEntity>

    @Upsert
    suspend fun insertRows(rows: List<ImportRowEntity>)

    @Query("SELECT * FROM import_identity WHERE source_system = :system AND source_namespace = :ns AND entity_kind = :kind AND source_key = :key LIMIT 1")
    suspend fun findIdentity(system: String, ns: String, kind: String, key: String): ImportIdentityEntity?

    @Query("SELECT * FROM import_identity")
    suspend fun getAllIdentities(): List<ImportIdentityEntity>

    @Query("UPDATE import_identity SET deleted_local = 1 WHERE target_id = :targetId")
    suspend fun markTombstoneByTargetId(targetId: String)

    @Upsert
    suspend fun upsertIdentities(items: List<ImportIdentityEntity>)

    @Query("SELECT * FROM import_vehicle_binding WHERE source_namespace = :ns AND source_vehicle_key = :key LIMIT 1")
    suspend fun findVehicleBinding(ns: String, key: String): ImportVehicleBindingEntity?

    @Query("SELECT * FROM import_vehicle_binding")
    suspend fun getAllVehicleBindings(): List<ImportVehicleBindingEntity>

    @Upsert
    suspend fun upsertVehicleBinding(binding: ImportVehicleBindingEntity)

    @Upsert
    suspend fun upsertVehicleBindings(bindings: List<ImportVehicleBindingEntity>)

    @Query("SELECT * FROM backup_job ORDER BY created_ms DESC")
    fun observeBackupJobs(): Flow<List<BackupJobEntity>>

    @Query("SELECT * FROM backup_job")
    suspend fun getAllBackupJobs(): List<BackupJobEntity>

    @Upsert
    suspend fun upsertBackupJob(job: BackupJobEntity)

    @Query("SELECT * FROM recovery_journal WHERE state != 'DONE' ORDER BY created_ms ASC")
    suspend fun getPendingJournal(): List<RecoveryJournalEntity>

    @Upsert
    suspend fun upsertJournal(entry: RecoveryJournalEntity)

    @Query("DELETE FROM recovery_journal WHERE id = :id")
    suspend fun deleteJournal(id: String)
}
