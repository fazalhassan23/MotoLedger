package com.personal.vehicleledger.importexport

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.personal.vehicleledger.BuildConfig
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.PreferencesRepository
import com.personal.vehicleledger.data.db.*
import com.pvl.domain.ConsumptionEngine
import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.archive.SafeZip
import com.pvl.domain.backup.NativeArchiveCodec
import com.pvl.domain.backup.NativeArchiveContents
import com.pvl.domain.backup.NativeManifest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.UUID

data class BackupExportResult(
    val manifest: NativeManifest,
    val sha256: String,
    val byteSize: Long,
)

/**
 * FR-23 Native `.pvl.zip` full backup and atomic restore engine.
 * Excludes all secrets/credentials, supports optional AES-256-GCM+SCrypt encryption,
 * validates manifest/SHA-256/FK order, and creates a pre-restore safety snapshot.
 */
class NativeBackupEngine(
    private val context: Context,
    private val repo: LedgerRepository,
    private val prefsRepo: PreferencesRepository,
    private val mediaStore: MediaStoreManager,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val db = repo.db
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private inline fun <reified T> encodeJsonl(items: List<T>): ByteArray =
        items.joinToString("\n") { json.encodeToString(it) }.toByteArray(Charsets.UTF_8)

    private inline fun <reified T> decodeJsonl(bytes: ByteArray?): List<T> {
        if (bytes == null || bytes.isEmpty()) return emptyList()
        return bytes.toString(Charsets.UTF_8)
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { json.decodeFromString<T>(it) }
            .toList()
    }

    suspend fun exportToUri(uri: Uri, password: String? = null): DomainResult<BackupExportResult> {
        return try {
            val baos = ByteArrayOutputStream()
            val res = exportToStream(baos, password)
            if (res is DomainResult.Err) return res
            val bytes = baos.toByteArray()
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: return DomainResult.Err(DomainError.PermissionDenied)
            if (!savedCompletely(uri, bytes)) {
                return DomainResult.Err(DomainError.Validation("backup", "INCOMPLETE", "The backup file was not saved completely. Try again, or choose another place."))
            }
            res
        } catch (t: Throwable) {
            DomainResult.Err(DomainError.Internal("Export failed: ${t.message ?: "io error"}"))
        }
    }

    /** Some storage apps accept a file and store nothing, so it is read back. */
    private fun savedCompletely(uri: Uri, expected: ByteArray): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().contentEquals(expected) }
    }.getOrNull() ?: false

    suspend fun exportToStream(output: OutputStream, password: String? = null): DomainResult<BackupExportResult> {
        val now = clockMillis()
        val files = LinkedHashMap<String, ByteArray>()

        val vehicles = db.vehicleDao().getAll()
        val tanks = db.vehicleDao().getAllTanks()
        val btBindings = db.vehicleDao().getAllBluetoothBindings()
        val odoSegs = db.odometerDao().getAllSegments()
        val odoObs = db.odometerDao().getAllObservations()
        val stations = db.stationDao().getAll()
        val favStations = db.stationDao().getAllFavorites()
        val prices = db.stationDao().getAllPrices()
        val weather = db.fuelDao().getAllWeather()
        val fuels = db.fuelDao().getAll()
        val costCats = db.costDao().getCategories()
        val costTemplates = db.costDao().getAllTemplates()
        val costs = db.costDao().getAll()
        val reminders = db.reminderDao().getAll()
        val completions = db.reminderDao().getAllCompletions()
        val tripCats = db.tripDao().getCategories()
        val workSchedules = db.tripDao().getWorkSchedules()
        val trips = db.tripDao().getAll()
        val tripPoints = db.tripDao().getAllPoints()
        val tripStops = db.tripDao().getAllStops()
        val media = db.mediaDao().getAllMedia()
        val attachments = db.mediaDao().getAllAttachments()
        val routePlans = db.routeDao().getAllPlans()
        val routeStops = db.routeDao().getAllStops()
        val importSessions = db.importBackupDao().getAllSessions()
        val importIdentities = db.importBackupDao().getAllIdentities()
        val importBindings = db.importBackupDao().getAllVehicleBindings()

        files["data/vehicles.jsonl"] = encodeJsonl(vehicles)
        files["data/tanks.jsonl"] = encodeJsonl(tanks)
        files["data/bluetooth_bindings.jsonl"] = encodeJsonl(btBindings)
        files["data/odo_segments.jsonl"] = encodeJsonl(odoSegs)
        files["data/odo_observations.jsonl"] = encodeJsonl(odoObs)
        files["data/stations.jsonl"] = encodeJsonl(stations)
        files["data/favorite_stations.jsonl"] = encodeJsonl(favStations)
        files["data/station_prices.jsonl"] = encodeJsonl(prices)
        files["data/weather_observations.jsonl"] = encodeJsonl(weather)
        files["data/fuel_entries.jsonl"] = encodeJsonl(fuels)
        files["data/cost_categories.jsonl"] = encodeJsonl(costCats)
        files["data/cost_templates.jsonl"] = encodeJsonl(costTemplates)
        files["data/cost_entries.jsonl"] = encodeJsonl(costs)
        files["data/reminders.jsonl"] = encodeJsonl(reminders)
        files["data/reminder_completions.jsonl"] = encodeJsonl(completions)
        files["data/trip_categories.jsonl"] = encodeJsonl(tripCats)
        files["data/work_schedules.jsonl"] = encodeJsonl(workSchedules)
        files["data/trips.jsonl"] = encodeJsonl(trips)
        files["data/trip_points.jsonl"] = encodeJsonl(tripPoints)
        files["data/trip_stops.jsonl"] = encodeJsonl(tripStops)
        files["data/media.jsonl"] = encodeJsonl(media)
        files["data/attachments.jsonl"] = encodeJsonl(attachments)
        files["data/route_plans.jsonl"] = encodeJsonl(routePlans)
        files["data/route_stops.jsonl"] = encodeJsonl(routeStops)
        files["data/import_sessions.jsonl"] = encodeJsonl(importSessions)
        files["data/import_identities.jsonl"] = encodeJsonl(importIdentities)
        files["data/import_vehicle_bindings.jsonl"] = encodeJsonl(importBindings)
        files["preferences.json"] = prefsRepo.exportJson().toByteArray(Charsets.UTF_8)

        for (m in media) {
            val f = mediaStore.resolveFile(m.relativePath)
            if (f.exists()) {
                files["media/${m.relativePath}"] = f.readBytes()
            }
        }

        val counts = mapOf(
            "vehicles" to vehicles.size,
            "tanks" to tanks.size,
            "fuel_entries" to fuels.size,
            "cost_entries" to costs.size,
            "reminders" to reminders.size,
            "trips" to trips.size,
            "media" to media.size,
        )

        val baos = ByteArrayOutputStream()
        val manifest = NativeArchiveCodec.write(
            output = baos,
            appVersion = BuildConfig.VERSION_NAME,
            exportedAt = Instant.ofEpochMilli(now).toString(),
            algorithmVersion = ConsumptionEngine.ALGORITHM_VERSION,
            counts = counts,
            files = files,
            password = password?.ifEmpty { null },
        )
        val archiveBytes = baos.toByteArray()
        output.write(archiveBytes)
        output.flush()
        val sha = SafeZip.sha256(archiveBytes)
        db.importBackupDao().upsertBackupJob(
            BackupJobEntity(
                id = UUID.randomUUID().toString(),
                provider = "LOCAL_NATIVE",
                status = "SUCCESS",
                snapshotHash = sha,
                createdMs = now,
                finishedMs = clockMillis(),
            )
        )
        return DomainResult.Ok(BackupExportResult(manifest, sha, archiveBytes.size.toLong()))
    }

    fun inspect(input: InputStream) = NativeArchiveCodec.inspect(input)

    fun inspectBytes(raw: ByteArray, password: String? = null): DomainResult<NativeManifest> {
        if (raw.isEmpty()) {
            return DomainResult.Err(DomainError.Validation("backup", "EMPTY", "This backup file is empty, so there is nothing to restore. Make a new backup in the app it came from. If that app has app lock on, turn it off first."))
        }
        return when (val readRes = NativeArchiveCodec.read(ByteArrayInputStream(raw), password?.ifEmpty { null })) {
            is DomainResult.Ok -> DomainResult.Ok(readRes.value.manifest)
            is DomainResult.Err -> readRes
        }
    }

    private val recoveryBackupFile: java.io.File
        get() = java.io.File(context.filesDir, "pre_restore_recovery.pvl.zip")

    private val recoveryBackupTmpFile: java.io.File
        get() = java.io.File(context.filesDir, "pre_restore_recovery.pvl.zip.tmp")

    fun hasRecoveryCopy(): Boolean = recoveryBackupFile.exists() && recoveryBackupFile.length() > 0L

    fun deleteRecoveryCopy() {
        runCatching { recoveryBackupFile.deleteRecursively() }
        runCatching { recoveryBackupTmpFile.deleteRecursively() }
    }

    fun recoveryCopyTimestampMs(): Long? =
        recoveryBackupFile.takeIf { it.exists() && it.length() > 0L }?.lastModified()

    suspend fun savePreRestoreRecoveryCopy(): DomainResult<java.io.File> {
        return try {
            val tmp = java.io.File(context.filesDir, "pre_restore_recovery.pvl.zip.tmp")
            val baos = ByteArrayOutputStream()
            val exp = exportToStream(baos, password = null)
            if (exp is DomainResult.Err) return exp
            tmp.writeBytes(baos.toByteArray())
            val dest = recoveryBackupFile
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            DomainResult.Ok(dest)
        } catch (t: Throwable) {
            DomainResult.Err(DomainError.Internal("Could not save pre-restore recovery copy: ${t.message ?: "io error"}"))
        }
    }

    suspend fun restoreFromRecoveryCopy(): DomainResult<NativeManifest> {
        val file = recoveryBackupFile
        if (!file.exists() || file.length() == 0L) {
            return DomainResult.Err(DomainError.Validation("recovery", "NOT_FOUND", "No pre-restore recovery copy found."))
        }
        val bytes = file.readBytes()
        return restoreFromStream(ByteArrayInputStream(bytes), password = null, saveRecoveryCopy = false)
    }

    suspend fun restoreFromStream(
        input: InputStream,
        password: String? = null,
        saveRecoveryCopy: Boolean = true,
    ): DomainResult<NativeManifest> {
        val raw = input.readBytes()
        val readRes = NativeArchiveCodec.read(ByteArrayInputStream(raw), password?.ifEmpty { null })
        if (readRes is DomainResult.Err) return readRes
        val contents = (readRes as DomainResult.Ok).value
        if (saveRecoveryCopy) {
            val copyRes = savePreRestoreRecoveryCopy()
            if (copyRes is DomainResult.Err) return copyRes
        }
        return applyRestore(contents)
    }

    suspend fun applyRestore(contents: NativeArchiveContents): DomainResult<NativeManifest> {
        val now = clockMillis()
        val journalId = UUID.randomUUID().toString()
        val tempMediaDir = java.io.File(mediaStore.stagingDir, "restore_$journalId")
        val stagedFiles = mutableListOf<Pair<java.io.File, String>>()
        var dbCommitted = false
        var postCommitStage = "finishing restore"

        try {
            val vehicles = decodeJsonl<VehicleEntity>(contents.files["data/vehicles.jsonl"])
            val tanks = decodeJsonl<TankEntity>(contents.files["data/tanks.jsonl"])
            val btBindings = decodeJsonl<BluetoothBindingEntity>(contents.files["data/bluetooth_bindings.jsonl"])
            val odoSegs = decodeJsonl<OdoSegmentEntity>(contents.files["data/odo_segments.jsonl"])
            val odoObs = decodeJsonl<OdoObservationEntity>(contents.files["data/odo_observations.jsonl"])
            val stations = decodeJsonl<StationEntity>(contents.files["data/stations.jsonl"])
            val favStations = decodeJsonl<FavoriteStationEntity>(contents.files["data/favorite_stations.jsonl"])
            val prices = decodeJsonl<StationPriceEntity>(contents.files["data/station_prices.jsonl"])
            val weather = decodeJsonl<WeatherObservationEntity>(contents.files["data/weather_observations.jsonl"])
            val fuels = decodeJsonl<FuelEntryEntity>(contents.files["data/fuel_entries.jsonl"])
            val costCats = decodeJsonl<CostCategoryEntity>(contents.files["data/cost_categories.jsonl"])
            val costTemplates = decodeJsonl<CostTemplateEntity>(contents.files["data/cost_templates.jsonl"])
            val costs = decodeJsonl<CostEntryEntity>(contents.files["data/cost_entries.jsonl"])
            val reminders = decodeJsonl<ReminderEntity>(contents.files["data/reminders.jsonl"])
            val completions = decodeJsonl<ReminderCompletionEntity>(contents.files["data/reminder_completions.jsonl"])
            val tripCats = decodeJsonl<TripCategoryEntity>(contents.files["data/trip_categories.jsonl"])
            val workSchedules = decodeJsonl<WorkScheduleEntity>(contents.files["data/work_schedules.jsonl"])
            val trips = decodeJsonl<TripEntity>(contents.files["data/trips.jsonl"])
            val tripPoints = decodeJsonl<TripPointEntity>(contents.files["data/trip_points.jsonl"])
            val tripStops = decodeJsonl<TripStopEntity>(contents.files["data/trip_stops.jsonl"])
            val media = decodeJsonl<MediaEntity>(contents.files["data/media.jsonl"])
            val attachments = decodeJsonl<AttachmentEntity>(contents.files["data/attachments.jsonl"])
            val routePlans = decodeJsonl<RoutePlanEntity>(contents.files["data/route_plans.jsonl"])
            val routeStops = decodeJsonl<RouteStopEntity>(contents.files["data/route_stops.jsonl"])
            val importSessions = decodeJsonl<ImportSessionEntity>(contents.files["data/import_sessions.jsonl"])
            val importIdentities = decodeJsonl<ImportIdentityEntity>(contents.files["data/import_identities.jsonl"])
            val importBindings = decodeJsonl<ImportVehicleBindingEntity>(contents.files["data/import_vehicle_bindings.jsonl"])

            // Stage media bytes to a temporary directory first and validate SHA-256
            tempMediaDir.mkdirs()
            for (m in media) {
                val mBytes = contents.files["media/${m.relativePath}"] ?: continue
                if (SafeZip.sha256(mBytes) != m.sha256) {
                    tempMediaDir.deleteRecursively()
                    return DomainResult.Err(DomainError.CorruptArchive("Media checksum mismatch for ${m.relativePath}"))
                }
                val tmpFile = java.io.File(tempMediaDir, m.relativePath)
                tmpFile.parentFile?.mkdirs()
                tmpFile.writeBytes(mBytes)
                stagedFiles += tmpFile to m.relativePath
            }

            db.withTransaction {
                db.clearAllTables()
                VehicleLedgerDatabase.ensurePartialIndexesAndSeeds(db.openHelper.writableDatabase)

                db.vehicleDao().upsertAll(vehicles)
                db.vehicleDao().upsertTanks(tanks)
                btBindings.forEach { db.vehicleDao().upsertBluetoothBinding(it) }
                db.odometerDao().upsertSegments(odoSegs)
                db.odometerDao().upsertObservations(odoObs)
                db.stationDao().upsertAll(stations)
                db.stationDao().upsertFavorites(favStations)
                db.stationDao().upsertPrices(prices)
                db.fuelDao().upsertAllWeather(weather)
                db.mediaDao().upsertAllMedia(media)
                db.fuelDao().upsertAll(fuels)
                db.costDao().upsertCategories(costCats)
                db.costDao().upsertTemplates(costTemplates)
                db.costDao().upsertAll(costs)
                db.reminderDao().upsertAll(reminders)
                db.reminderDao().upsertCompletions(completions)
                db.tripDao().upsertCategories(tripCats)
                db.tripDao().upsertWorkSchedules(workSchedules)
                db.tripDao().upsertAll(trips)
                db.tripDao().insertPoints(tripPoints)
                db.tripDao().insertStops(tripStops)
                db.mediaDao().upsertAllAttachments(attachments)
                db.routeDao().upsertAllPlans(routePlans)
                db.routeDao().upsertStops(routeStops)
                db.importBackupDao().upsertSessions(importSessions)
                db.importBackupDao().upsertIdentities(importIdentities)
                db.importBackupDao().upsertVehicleBindings(importBindings)

                for (v in vehicles) {
                    repo.rebuildConsumptionSegments(v.id)
                }
            }
            dbCommitted = true

            // DB transaction committed — now move staged media into final locations
            postCommitStage = "moving photos"
            for ((tmpFile, relPath) in stagedFiles) {
                val dest = mediaStore.resolveFile(relPath)
                dest.parentFile?.mkdirs()
                if (dest.exists()) dest.delete()
                if (!tmpFile.renameTo(dest)) {
                    tmpFile.copyTo(dest, overwrite = true)
                    tmpFile.delete()
                }
            }
            tempMediaDir.deleteRecursively()

            postCommitStage = "restoring preferences"
            contents.files["preferences.json"]?.let {
                prefsRepo.restoreFromJson(it.toString(Charsets.UTF_8))
            }
            return DomainResult.Ok(contents.manifest)
        } catch (t: Throwable) {
            tempMediaDir.deleteRecursively()
            return if (dbCommitted) {
                val recoveryHint = if (hasRecoveryCopy()) " A pre-restore recovery copy is available via Revert." else ""
                DomainResult.Err(
                    DomainError.Internal(
                        "Database records were replaced, but $postCommitStage failed (${t.message ?: "error"}).$recoveryHint"
                    )
                )
            } else {
                DomainResult.Err(DomainError.CorruptArchive("Restore aborted cleanly: ${t.message ?: "error"}"))
            }
        }
    }
}
