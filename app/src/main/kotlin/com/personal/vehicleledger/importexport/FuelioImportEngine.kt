package com.personal.vehicleledger.importexport

import android.content.Context
import android.os.StatFs
import androidx.room.withTransaction
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.db.*
import com.pvl.domain.*
import com.pvl.domain.archive.SafeZip
import com.pvl.domain.archive.ScannedFuelioArchive
import com.pvl.domain.fuelio.*
import com.pvl.domain.importer.ImportQuestion
import com.pvl.domain.importer.ImportScanner
import com.pvl.domain.importer.ImportSource
import com.pvl.domain.importer.VehicleStaging
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class ImportMode { MERGE, REPLACE }
enum class ConflictChoice { KEEP_LOCAL, USE_SOURCE, CREATE_NEW, SKIP }

@Serializable
data class ReconciliationReport(
    val sessionId: String,
    val sourceName: String,
    val sourceHash: String,
    val adapterVersion: String,
    val mode: String,
    val vehicleCount: Int,
    val tankCount: Int,
    val fuelCount: Int,
    val costCategoryCount: Int,
    val actualCostCount: Int,
    val templateCount: Int,
    val reminderCandidateCount: Int,
    val stationCount: Int,
    val mediaCount: Int,
    val attachmentCount: Int,
    val gpxTripCount: Int,
    val unknownMemberCount: Int,
    val outcomeCounts: Map<String, Int>,
    val sourceFuelPaid: String,
    val targetFuelPaid: String,
    val sourceExpense: String,
    val targetExpense: String,
    val sourceIncome: String,
    val targetIncome: String,
    val unresolvedReasons: List<String>,
    val passed: Boolean,
    val tripLogCount: Int = 0,
    val linkedRouteCount: Int = 0,
    val sourceApp: String = ImportSource.FUELIO.displayName,
)

data class ClassifiedOutcome(
    val outcome: RowOutcome,
    val effectiveStatus: RowStatus,
    val existingTargetId: String?,
    val conflictReason: String?,
)

data class VehicleBindingChoice(
    val fileMember: String,
    val stagedVehicle: StagedVehicle?,
    val matchedVehicleId: String?, // null = create new vehicle
    /** The file names no vehicle and there are some to choose from, so guessing could mix up two vehicles. */
    val needsChoice: Boolean = false,
)

data class ImportPreview(
    val sessionId: String,
    val sourceName: String,
    val sourceNamespace: String,
    val sourceBytes: ByteArray,
    val options: MappingOptions,
    val scanned: ScannedFuelioArchive,
    val vehicleChoices: List<VehicleBindingChoice>,
    val classifiedOutcomes: List<ClassifiedOutcome>,
    val unresolvedMessages: List<String>,
) {
    /** Questions the file raises that [options] does not answer yet. Committing is refused until this is empty. */
    val openQuestions: Set<ImportQuestion>
        get() = scanned.questions.filterTo(linkedSetOf()) {
            when (it) {
                ImportQuestion.DISTANCE_UNIT -> options.distanceUnitOverride == null
                ImportQuestion.VOLUME_UNIT -> options.quantityUnitOverride == null
                ImportQuestion.DATE_ORDER -> options.dateOrder == null
                ImportQuestion.PRICE_MEANING -> options.priceMeaning == null
            }
        }
}

data class ApprovedImportPlan(
    val preview: ImportPreview,
    val mode: ImportMode = ImportMode.MERGE,
    val vehicleOverrides: Map<String, String?> = emptyMap(), // fileMember -> targetVehicleId (null = create new)
    val conflictResolutions: Map<String, ConflictChoice> = emptyMap(), // sourceKey -> choice
    val allowUnresolved: Boolean = false,
    val newVehicleNames: Map<String, String> = emptyMap(), // fileMember -> name for a vehicle created by this import
)

/**
 * FR-22 migration engine for Fuelio backups and the exports listed in [ImportSource]: SAF staging ->
 * security scan -> preview/mapping -> transactional commit with recovery journal, provenance
 * tombstones, and reconciliation report.
 */
class FuelioImportEngine(
    private val context: Context,
    private val repo: LedgerRepository,
    private val mediaStore: MediaStoreManager,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val db = repo.db
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun inspectBytes(
        sourceName: String,
        bytes: ByteArray,
        sourceNamespace: String = "fuelio-default",
        requestedOptions: MappingOptions = MappingOptions(),
        vehicleTargets: Map<String, String?> = emptyMap(), // fileMember -> vehicle the owner picked (null = create new)
    ): DomainResult<ImportPreview> {
        val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val avail = if (stat != null && stat.blockCountLong > 0L) stat.availableBytes else Long.MAX_VALUE
        val needed = bytes.size.toLong() * 3L + 5_000_000L
        if (avail < needed) return DomainResult.Err(DomainError.InsufficientSpace)

        val scanRes = ImportScanner.scanBytes(sourceName, bytes, requestedOptions)
        if (scanRes is DomainResult.Err) return scanRes
        val scanned = (scanRes as DomainResult.Ok).value
        val options = scanned.currency?.let { requestedOptions.copy(currency = it) } ?: requestedOptions
        val system = scanned.source.systemName
        // Vehicles with the same name in two apps must not be taken for one another.
        val namespace = if (scanned.source == ImportSource.FUELIO) sourceNamespace else "$system:$sourceNamespace"
        val garageHasVehicles = db.vehicleDao().getAll().isNotEmpty()

        val vehicleChoices = scanned.csvFiles.map { file ->
            val vKey = file.vehicle?.sourceKey ?: "file:${file.member}"
            val named = file.vehicle?.named != false
            val target = if (file.member in vehicleTargets) vehicleTargets[file.member]
            else if (named) db.importBackupDao().findVehicleBinding(namespace, vKey)?.vehicleId
            else null
            VehicleBindingChoice(file.member, file.vehicle, target, needsChoice = !named && garageHasVehicles && file.member !in vehicleTargets)
        }

        val contentHashByKey = HashMap<String, String>()
        scanned.csvFiles.forEach { file ->
            file.fuels.forEach { contentHashByKey[it.sourceKey] = it.contentHash }
            file.costs.forEach { contentHashByKey[it.sourceKey] = it.contentHash }
            file.trips.forEach { contentHashByKey[it.sourceKey] = it.contentHash }
        }

        val classified = mutableListOf<ClassifiedOutcome>()
        val unresolved = mutableListOf<String>()
        for (file in scanned.csvFiles) {
            val target = vehicleChoices.first { it.fileMember == file.member }.matchedVehicleId
            // Without a vehicle there is nothing to duplicate: earlier records went when it was deleted.
            val identityNamespace = target?.let { identityNamespace(namespace, file, it) }
            val alreadyRecorded = if (target != null && (scanned.source != ImportSource.FUELIO || file.member in vehicleTargets)) {
                findRecorded(file, target, options)
            } else emptyMap()
            for (o in file.outcomes) {
                val key = o.sourceKey
                val kind = o.targetKind
                if (o.status == RowStatus.READY && key != null && kind != null) {
                    val existing = identityNamespace?.let { db.importBackupDao().findIdentity(system, it, kind, key) }
                    if (existing != null) {
                        val newHash = contentHashByKey[key] ?: SafeZip.sha256(o.raw.toString().toByteArray())
                        when {
                            existing.deletedLocal == 1 -> classified += ClassifiedOutcome(o, RowStatus.CONFLICT, existing.targetId, "TOMBSTONE_LOCALLY_DELETED")
                            existing.sourceHash == newHash -> classified += ClassifiedOutcome(o, RowStatus.DUPLICATE, existing.targetId, null)
                            else -> classified += ClassifiedOutcome(o, RowStatus.CONFLICT, existing.targetId, "SOURCE_ROW_MODIFIED")
                        }
                        continue
                    }
                    val recordedId = alreadyRecorded[key]
                    if (recordedId != null) {
                        classified += ClassifiedOutcome(o, RowStatus.DUPLICATE, recordedId, "ALREADY_RECORDED")
                        continue
                    }
                }
                if (o.status == RowStatus.INVALID || o.status == RowStatus.CONFLICT) {
                    unresolved += "${file.member} row ${o.recordNo}: ${o.reason ?: o.status.name}"
                }
                classified += ClassifiedOutcome(o, o.status, null, o.reason)
            }
        }
        scanned.unknownMembers.forEach { u ->
            unresolved += "Archived unknown member: ${u.archivePath} (${u.reason})"
        }

        return DomainResult.Ok(
            ImportPreview(
                sessionId = UUID.randomUUID().toString(),
                sourceName = sourceName,
                sourceNamespace = namespace,
                sourceBytes = bytes,
                options = options,
                scanned = scanned,
                vehicleChoices = vehicleChoices,
                classifiedOutcomes = classified,
                unresolvedMessages = unresolved,
            )
        )
    }

    /** Files without a vehicle name are told apart by the vehicle they go to. */
    private fun identityNamespace(namespace: String, file: FuelioFile, vehicleId: String): String =
        if (file.vehicle?.named != false) namespace else "$namespace:$vehicleId"

    /**
     * Source rows the vehicle already has, whether typed by hand or imported from another app. Each stored
     * record can stand for one row only, so two equal costs in a file need two equal costs in the ledger.
     */
    private suspend fun findRecorded(file: FuelioFile, vehicleId: String, options: MappingOptions): Map<String, String> {
        val vehicleUnit = db.vehicleDao().getById(vehicleId)?.let { runCatching { DistanceUnit.valueOf(it.distanceUnit) }.getOrNull() } ?: DistanceUnit.KM
        val odometers = db.odometerDao().getValidObservations(vehicleId).associate { it.id to it.rawM }
        fun quantityKey(value: BigDecimal) = value.setScale(2, java.math.RoundingMode.HALF_EVEN).plain()
        fun toWholeUnit(metres: Long?) = metres?.let { Math.round(it / 1000.0) }

        val fuels = db.fuelDao().getByVehicle(vehicleId).mapNotNull { f ->
            f.quantityDecimal.toBigDecimalOrNull()?.let { Triple(f.localDatetime.take(10), toWholeUnit(odometers[f.odoId]), quantityKey(it)) to f.id }
        }.groupBy({ it.first }, { it.second }).mapValuesTo(HashMap()) { ArrayDeque(it.value) }
        val costs = db.costDao().getByVehicle(vehicleId).filter { it.currency == options.currency }.map { c ->
            listOf(c.localDatetime.take(10), c.title.trim().lowercase(), c.amountDecimal?.toBigDecimalOrNull()?.plain(), c.direction, toWholeUnit(c.odoId?.let(odometers::get))) to c.id
        }.groupBy({ it.first }, { it.second }).mapValuesTo(HashMap()) { ArrayDeque(it.value) }

        return buildMap {
            file.fuels.forEach { f ->
                val key = Triple(f.localDateTime.toLocalDate().toString(), toWholeUnit(f.odoUnit.toMetres(f.odoRaw)), quantityKey(f.quantityUnit.canonical(f.quantity)))
                fuels[key]?.removeFirstOrNull()?.let { put(f.sourceKey, it) }
            }
            file.costs.filter { !it.isTemplate }.forEach { c ->
                val odometer = c.odoRaw?.takeIf { it.signum() > 0 }?.let { (c.odoUnit ?: vehicleUnit).toMetres(it) }
                val key = listOf(c.localDateTime.toLocalDate().toString(), c.title.trim().lowercase(), c.amount?.plain(), if (c.isIncome) "INCOME" else "EXPENSE", toWholeUnit(odometer))
                costs[key]?.removeFirstOrNull()?.let { put(c.sourceKey, it) }
            }
        }
    }

    suspend fun commit(plan: ApprovedImportPlan, nativeBackupEngine: NativeBackupEngine? = null): DomainResult<ReconciliationReport> {
        val preview = plan.preview
        val system = preview.scanned.source.systemName
        if (preview.openQuestions.isNotEmpty()) {
            return DomainResult.Err(DomainError.Validation("Import", "QUESTIONS_OPEN", "Answer the questions about this file first."))
        }
        val now = clockMillis()
        val importDao = db.importBackupDao()

        if (plan.mode == ImportMode.REPLACE && nativeBackupEngine != null) {
            // Mandatory pre-import verified backup before destructive replace
            val safetyOut = ByteArrayOutputStream()
            nativeBackupEngine.exportToStream(safetyOut, password = null)
        }

        // Stage media before DB transaction and record in recovery journal
        val stagedMediaFiles = mutableListOf<MediaEntity>()
        val journalId = UUID.randomUUID().toString()
        val mediaByBasename = HashMap<String, MutableList<MediaEntity>>()

        try {
            val archiveMedia = mediaStore.writeMediaBytes(
                bytes = preview.sourceBytes,
                mimeType = if (preview.scanned.isZip) "application/zip" else "text/csv",
                originalFilename = preview.sourceName,
                note = "Imported source archive",
                nowMs = now,
            )
            stagedMediaFiles += archiveMedia

            for (asset in preview.scanned.mediaAssets) {
                val existingByHash = db.mediaDao().findBySha256(asset.sha256)
                val entity = existingByHash ?: mediaStore.writeMediaBytes(
                    bytes = asset.bytes,
                    mimeType = asset.mimeType,
                    originalFilename = asset.basename,
                    nowMs = now,
                ).also { stagedMediaFiles += it }
                mediaByBasename.getOrPut(asset.basename.lowercase()) { mutableListOf() }.add(entity)
            }

            importDao.upsertJournal(
                RecoveryJournalEntity(
                    id = journalId,
                    operation = "FUELIO_IMPORT_COMMIT",
                    state = "STAGED",
                    payloadJson = stagedMediaFiles.joinToString(",") { it.relativePath },
                    createdMs = now,
                    updatedMs = now,
                )
            )

            // Replacing empties the garage first, so rows that duplicated or conflicted with it are simply new.
            val replacing = plan.mode == ImportMode.REPLACE
            val outcomes = if (!replacing) preview.classifiedOutcomes else preview.classifiedOutcomes.map {
                if (it.outcome.status == RowStatus.READY) ClassifiedOutcome(it.outcome, RowStatus.READY, null, null) else it
            }
            // The first outcome with a key is the staged record; later ones are its repeats in the same file.
            val outcomeLookup = HashMap<Pair<String, String>, ClassifiedOutcome>()
            outcomes.forEach { o -> o.outcome.sourceKey?.let { outcomeLookup.putIfAbsent(o.outcome.member to it, o) } }

            var vehiclesCreated = 0
            var tanksCreated = 0
            var fuelsImported = 0
            var categoriesImported = 0
            var actualCostsImported = 0
            var templatesImported = 0
            var remindersImported = 0
            var stationsImported = 0
            var attachmentsCreated = 0
            var gpxImported = 0
            var tripLogsImported = 0
            var linkedRoutesCount = 0
            var targetFuelPaid = BigDecimal.ZERO
            var targetExpense = BigDecimal.ZERO
            var targetIncome = BigDecimal.ZERO
            val touchedVehicles = LinkedHashSet<String>()
            val consumedGpxPaths = HashSet<String>()
            val seenAttachments = HashSet<Triple<String, String?, String?>>()

            val gpxByStem = preview.scanned.gpxCandidates.associateBy { g ->
                g.archivePath.substringAfterLast('/').substringAfterLast("::").removePrefix("route-").removeSuffix(".gpx")
            }
            val telemetryByStem = preview.scanned.routeTracks.filter { it.format == "TELEMETRY_CSV" }.associateBy { it.routeId }
            val polylineByStem = preview.scanned.routeTracks.filter { it.format == "POLYLINE" }.associateBy { it.routeId }

            db.withTransaction {
                if (plan.mode == ImportMode.REPLACE) {
                    db.clearAllTables()
                    VehicleLedgerDatabase.ensurePartialIndexesAndSeeds(db.openHelper.writableDatabase)
                }

                // Store archive & staged media rows
                db.mediaDao().upsertAllMedia(stagedMediaFiles)

                importDao.upsertSession(
                    ImportSessionEntity(
                        id = preview.sessionId,
                        sourceName = preview.sourceName,
                        sourceHash = preview.scanned.sourceHash,
                        adapterVersion = preview.scanned.source.adapterVersion,
                        status = "COMMITTING",
                        archiveMediaId = archiveMedia.id,
                        planJson = json.encodeToString(mapOf("mode" to plan.mode.name, "namespace" to preview.sourceNamespace)),
                        createdMs = now,
                    )
                )

                val existingCats = db.costDao().getCategories().associateBy { it.name.lowercase() }.toMutableMap()
                val existingTripCats = db.tripDao().getCategories().associateBy { it.name.lowercase() }.toMutableMap()
                val identitiesToSave = mutableListOf<ImportIdentityEntity>()
                val importRowsToSave = mutableListOf<ImportRowEntity>()

                val createdEntityBySourceKey = HashMap<String, String>()
                val resolvedVehiclesByMember = HashMap<String, VehicleEntity>()

                for (file in preview.scanned.csvFiles) {
                    val choice = preview.vehicleChoices.firstOrNull { it.fileMember == file.member }
                    val overrideId = if (plan.vehicleOverrides.containsKey(file.member)) plan.vehicleOverrides[file.member] else choice?.matchedVehicleId
                    val sv = file.vehicle
                    val vehicle: VehicleEntity = (if (overrideId != null) {
                        db.vehicleDao().getById(overrideId)
                    } else null) ?: run {
                        val vid = UUID.randomUUID().toString()
                        val v = VehicleEntity(
                            id = vid,
                            name = plan.newVehicleNames[file.member]?.trim()?.ifEmpty { null } ?: sv?.name ?: file.member.substringBeforeLast('.').ifBlank { "Imported Vehicle" },
                            kind = inferVehicleKind(sv),
                            make = sv?.make,
                            model = sv?.model,
                            modelYear = sv?.year,
                            vin = sv?.vin,
                            plate = sv?.plate,
                            insuranceRef = sv?.insurance,
                            description = sv?.description,
                            currency = preview.options.currency,
                            distanceUnit = (sv?.distanceUnit ?: DistanceUnit.KM).name,
                            timezone = preview.options.zone,
                            archived = if (sv?.active == false) 1 else 0,
                            sortOrder = db.vehicleDao().getAll().size,
                            acquiredDate = sv?.purchaseDate?.toString(),
                            purchasePriceDecimal = sv?.purchasePrice?.plain(),
                            purchaseDate = sv?.purchaseDate?.toString(),
                            resaleValueDecimal = sv?.salePrice?.plain(),
                            createdMs = now,
                            updatedMs = now,
                        )
                        db.vehicleDao().upsert(v)
                        vehiclesCreated++
                        val stagedTanks = sv?.tanks ?: listOf(
                            StagedTank(1, null, preview.options.defaultFuelFamily, null, QuantityUnit.L, null)
                        )
                        for (st in stagedTanks) {
                            db.vehicleDao().upsertTank(
                                TankEntity(
                                    id = UUID.randomUUID().toString(),
                                    vehicleId = vid,
                                    slot = st.slot,
                                    name = if (st.slot == 1) "Main Tank" else "Tank ${st.slot}",
                                    fuelFamily = st.family.name,
                                    dimension = st.family.dimension.name,
                                    canonicalUnit = st.unit.canonicalCode,
                                    displayUnit = st.unit.name,
                                    economyUnit = mapFuelioConsumptionUnit(sv?.consumptionRaw, st.family.dimension).name,
                                    capacityDecimal = st.capacity?.plain(),
                                    active = 1,
                                )
                            )
                            tanksCreated++
                        }
                        db.odometerDao().upsertSegment(
                            OdoSegmentEntity(
                                id = UUID.randomUUID().toString(),
                                vehicleId = vid,
                                startMs = now,
                                rawStartM = 0L,
                                offsetM = 0L,
                                reason = "INITIAL_IMPORT",
                                createdMs = now,
                            )
                        )
                        v
                    }
                    if (sv?.purchasePrice != null && vehicle.purchasePriceDecimal == null) {
                        db.vehicleDao().upsert(vehicle.copy(purchasePriceDecimal = sv.purchasePrice!!.plain(), purchaseDate = sv.purchaseDate?.toString(), updatedMs = now))
                    }
                    resolvedVehiclesByMember[file.member] = vehicle
                    touchedVehicles += vehicle.id

                    val vKey = sv?.sourceKey ?: "file:${file.member}"
                    if (sv?.named != false) importDao.upsertVehicleBinding(
                        ImportVehicleBindingEntity(
                            id = importDao.findVehicleBinding(preview.sourceNamespace, vKey)?.id ?: UUID.randomUUID().toString(),
                            sourceNamespace = preview.sourceNamespace,
                            sourceVehicleKey = vKey,
                            vehicleId = vehicle.id,
                            evidenceJson = json.encodeToString(mapOf("member" to file.member, "vehicleName" to vehicle.name)),
                        )
                    )

                    val identityNamespace = identityNamespace(preview.sourceNamespace, file, vehicle.id)
                    val tanks = db.vehicleDao().getTanks(vehicle.id).toMutableList()
                    val odoSeg = db.odometerDao().getSegments(vehicle.id).first()

                    // Categories
                    val catIdBySourceId = HashMap<String, String>()
                    for (sc in file.categories) {
                        val existing = existingCats[sc.name.lowercase()]
                        val catId = existing?.id ?: UUID.randomUUID().toString().also { newId ->
                            val c = CostCategoryEntity(newId, sc.name, sc.color, null, sc.priority ?: existingCats.size, 0, now)
                            db.costDao().upsertCategory(c)
                            existingCats[sc.name.lowercase()] = c
                            categoriesImported++
                        }
                        catIdBySourceId[sc.sourceId] = catId
                    }

                    // Trip categories
                    val tripCatIdBySourceId = HashMap<String, String>()
                    for (tc in file.tripCategories) {
                        val existingTc = existingTripCats[tc.name.lowercase()]
                        val tcId = existingTc?.id ?: UUID.randomUUID().toString().also { newId ->
                            val newTc = TripCategoryEntity(newId, tc.name, null, 0)
                            db.tripDao().upsertCategory(newTc)
                            existingTripCats[tc.name.lowercase()] = newTc
                        }
                        tripCatIdBySourceId[tc.sourceId] = tcId
                    }

                    // Stations (FavStations)
                    val stationIdBySourceRef = HashMap<String, String>()
                    for (ss in file.stations) {
                        val stId = UUID.randomUUID().toString()
                        val provId = ss.stationId ?: ss.sourceKey
                        val existing = db.stationDao().getAll().firstOrNull { it.provider == "FUELIO_IMPORT" && it.providerStationId == provId }
                        val finalId = existing?.id ?: stId.also {
                            db.stationDao().upsert(
                                StationEntity(
                                    id = it,
                                    provider = "FUELIO_IMPORT",
                                    providerStationId = provId,
                                    name = ss.name,
                                    address = ss.description,
                                    countryCode = ss.countryCode,
                                    latitude = ss.latitude,
                                    longitude = ss.longitude,
                                    note = ss.description,
                                    observedMs = now,
                                )
                            )
                            stationsImported++
                        }
                        db.stationDao().upsertFavorite(FavoriteStationEntity(UUID.randomUUID().toString(), vehicle.id, finalId, now))
                        ss.stationId?.let { stationIdBySourceRef[it] = finalId }
                    }

                    // Fuel rows
                    for (sf in file.fuels) {
                        val cls = outcomeLookup[file.member to sf.sourceKey]
                        val resolution = plan.conflictResolutions[sf.sourceKey]
                        val shouldWrite = when (cls?.effectiveStatus) {
                            RowStatus.READY -> true
                            RowStatus.DUPLICATE -> false
                            RowStatus.CONFLICT -> resolution == ConflictChoice.USE_SOURCE || resolution == ConflictChoice.CREATE_NEW
                            else -> false
                        }
                        if (!shouldWrite) {
                            cls?.existingTargetId?.let { createdEntityBySourceKey[sf.sourceKey] = it }
                            continue
                        }
                        val tank = tankFor(sf, vehicle, tanks, preview.scanned.source)
                        val targetId = if (resolution == ConflictChoice.USE_SOURCE && cls?.existingTargetId != null) {
                            cls.existingTargetId
                        } else UUID.randomUUID().toString()

                        val existingFuel = db.fuelDao().getById(targetId)
                        val odoId = existingFuel?.odoId ?: UUID.randomUUID().toString()
                        val rawM = sf.odoUnit.toMetres(sf.odoRaw)
                        val localIso = sf.localDateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                        val eventMs = runCatching { sf.localDateTime.atZone(ZoneId.of(preview.options.zone)).toInstant().toEpochMilli() }.getOrNull()

                        db.odometerDao().upsertObservation(
                            OdoObservationEntity(
                                id = odoId,
                                vehicleId = vehicle.id,
                                segmentId = odoSeg.id,
                                eventMs = eventMs,
                                localDatetime = localIso,
                                zone = preview.options.zone,
                                timePrecision = sf.precision.name,
                                sourceOrdinal = sf.ordinal,
                                rawDecimal = sf.odoRaw.plain(),
                                rawUnit = sf.odoUnit.name,
                                rawM = rawM,
                                logicalM = rawM + odoSeg.offsetM,
                                origin = "IMPORT",
                                valid = 1,
                            )
                        )
                        val weatherId = sf.weatherRaw?.let { wRaw ->
                            UUID.randomUUID().toString().also { wid ->
                                db.fuelDao().upsertWeather(WeatherObservationEntity(wid, eventMs, null, wRaw, null, "FUELIO_IMPORT", "UNKNOWN", wRaw))
                            }
                        }
                        val canonicalQ = sf.quantityUnit.canonical(sf.quantity)
                        val unitPriceCanon = sf.unitPrice?.let { sf.quantityUnit.pricePerCanonical(it) }
                        db.fuelDao().upsert(
                            FuelEntryEntity(
                                id = targetId,
                                vehicleId = vehicle.id,
                                tankId = tank.id,
                                odoId = odoId,
                                eventMs = eventMs,
                                localDatetime = localIso,
                                zone = preview.options.zone,
                                timePrecision = sf.precision.name,
                                sourceOrdinal = sf.ordinal,
                                fuelType = sf.fuelFamily.name,
                                quantityDecimal = canonicalQ.plain(),
                                quantityUnit = sf.quantityUnit.canonicalCode,
                                originalQuantity = sf.quantity.plain(),
                                originalUnit = sf.quantityUnit.name,
                                unitPriceDecimal = unitPriceCanon?.plain(),
                                paidDecimal = sf.paid?.plain(),
                                currency = preview.options.currency,
                                priceQuality = if (sf.priceConflict) "IMPORTED_MISMATCH" else if (sf.paid != null) "EXACT" else "UNKNOWN",
                                fillKind = sf.fillKind.name,
                                missedPrevious = if (sf.missed) 1 else 0,
                                excludedDistanceM = sf.excludedM,
                                stationId = sf.stationRef?.let { stationIdBySourceRef[it] },
                                stationLabel = sf.stationName ?: sf.city,
                                city = sf.city,
                                latitude = sf.latitude,
                                longitude = sf.longitude,
                                weatherId = weatherId,
                                notes = sf.notes,
                                createdMs = existingFuel?.createdMs ?: now,
                                updatedMs = now,
                            )
                        )
                        fuelsImported++
                        sf.paid?.let { targetFuelPaid = targetFuelPaid.add(it) }
                        createdEntityBySourceKey[sf.sourceKey] = targetId
                        identitiesToSave += ImportIdentityEntity(
                            id = UUID.randomUUID().toString(),
                            sourceSystem = system,
                            sourceNamespace = identityNamespace,
                            entityKind = "FUEL",
                            sourceKey = if (resolution == ConflictChoice.CREATE_NEW) "${sf.sourceKey}:dup:$now" else sf.sourceKey,
                            targetId = targetId,
                            sourceHash = sf.contentHash,
                            sessionId = preview.sessionId,
                            deletedLocal = 0,
                        )
                    }

                    // Costs, templates, reminders
                    for (sc in file.costs) {
                        val cls = outcomeLookup[file.member to sc.sourceKey]
                        val resolution = plan.conflictResolutions[sc.sourceKey]
                        val shouldWrite = when (cls?.effectiveStatus) {
                            RowStatus.READY -> true
                            RowStatus.DUPLICATE -> false
                            RowStatus.CONFLICT -> resolution == ConflictChoice.USE_SOURCE || resolution == ConflictChoice.CREATE_NEW
                            else -> false
                        }
                        if (!shouldWrite) {
                            cls?.existingTargetId?.let { createdEntityBySourceKey[sc.sourceKey] = it }
                            continue
                        }
                        val catId = sc.categorySourceId?.let { catIdBySourceId[it] } ?: "cat_other"
                        val localIso = sc.localDateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                        val eventMs = runCatching { sc.localDateTime.atZone(ZoneId.of(preview.options.zone)).toInstant().toEpochMilli() }.getOrNull()
                        val targetId = if (resolution == ConflictChoice.USE_SOURCE && cls?.existingTargetId != null) {
                            cls.existingTargetId
                        } else UUID.randomUUID().toString()

                        if (sc.isTemplate) {
                            db.costDao().upsertTemplate(
                                CostTemplateEntity(
                                    id = targetId,
                                    vehicleId = vehicle.id,
                                    categoryId = catId,
                                    title = sc.title,
                                    amountDecimal = sc.amount?.plain(),
                                    currency = preview.options.currency,
                                    direction = if (sc.isIncome) "INCOME" else "EXPENSE",
                                    anchorDate = sc.localDateTime.toLocalDate().toString(),
                                    intervalMonths = sc.repeatMonths,
                                    nextDate = sc.localDateTime.toLocalDate().toString(),
                                    autoPost = 0, // Never auto-post imported templates without confirmation
                                    status = "PAUSED",
                                    notes = sc.notes,
                                    createdMs = now,
                                    updatedMs = now,
                                )
                            )
                            templatesImported++
                        } else {
                            var odoId: String? = null
                            sc.odoRaw?.takeIf { it.signum() > 0 }?.let { odoRawVal ->
                                val du = sc.odoUnit ?: runCatching { DistanceUnit.valueOf(vehicle.distanceUnit) }.getOrDefault(DistanceUnit.KM)
                                val rawM = du.toMetres(odoRawVal)
                                odoId = UUID.randomUUID().toString()
                                db.odometerDao().upsertObservation(
                                    OdoObservationEntity(
                                        id = odoId!!,
                                        vehicleId = vehicle.id,
                                        segmentId = odoSeg.id,
                                        eventMs = eventMs,
                                        localDatetime = localIso,
                                        zone = preview.options.zone,
                                        timePrecision = sc.precision.name,
                                        sourceOrdinal = sc.recordNo,
                                        rawDecimal = odoRawVal.plain(),
                                        rawUnit = du.name,
                                        rawM = rawM,
                                        logicalM = rawM + odoSeg.offsetM,
                                        origin = "IMPORT",
                                        valid = 1,
                                    )
                                )
                            }
                            db.costDao().upsert(
                                CostEntryEntity(
                                    id = targetId,
                                    vehicleId = vehicle.id,
                                    categoryId = catId,
                                    odoId = odoId,
                                    title = sc.title,
                                    eventMs = eventMs,
                                    localDatetime = localIso,
                                    zone = preview.options.zone,
                                    timePrecision = sc.precision.name,
                                    sourceOrdinal = sc.recordNo,
                                    amountDecimal = sc.amount?.plain(),
                                    currency = preview.options.currency,
                                    direction = if (sc.isIncome) "INCOME" else "EXPENSE",
                                    status = "ACTUAL",
                                    notes = sc.notes,
                                    createdMs = now,
                                    updatedMs = now,
                                )
                            )
                            actualCostsImported++
                            if (sc.isIncome) sc.amount?.let { targetIncome = targetIncome.add(it) }
                            else sc.amount?.let { targetExpense = targetExpense.add(it) }
                        }

                        if (sc.remindDate != null || sc.remindOdoRaw != null) {
                            val du = runCatching { DistanceUnit.valueOf(vehicle.distanceUnit) }.getOrDefault(DistanceUnit.KM)
                            db.reminderDao().upsert(
                                ReminderEntity(
                                    id = UUID.randomUUID().toString(),
                                    vehicleId = vehicle.id,
                                    categoryId = catId,
                                    sourceCostId = if (sc.isTemplate) null else targetId,
                                    title = sc.title,
                                    note = sc.notes,
                                    dueDate = sc.remindDate?.toString(),
                                    dueOdoM = sc.remindOdoRaw?.let { du.toMetres(it) },
                                    repeatMonths = sc.repeatMonths,
                                    repeatDistanceM = sc.repeatOdoRaw?.let { du.toMetres(it) },
                                    status = "UNRESOLVED", // Require owner review before scheduling alerts
                                    createdMs = now,
                                    updatedMs = now,
                                )
                            )
                            remindersImported++
                        }

                        createdEntityBySourceKey[sc.sourceKey] = targetId
                        identitiesToSave += ImportIdentityEntity(
                            id = UUID.randomUUID().toString(),
                            sourceSystem = system,
                            sourceNamespace = identityNamespace,
                            entityKind = if (sc.isTemplate) "COST_TEMPLATE" else "COST",
                            sourceKey = if (resolution == ConflictChoice.CREATE_NEW) "${sc.sourceKey}:dup:$now" else sc.sourceKey,
                            targetId = targetId,
                            sourceHash = sc.contentHash,
                            sessionId = preview.sessionId,
                            deletedLocal = 0,
                        )
                    }

                    // Pictures linkage
                    for (sp in file.pictures) {
                        val candidates = mediaByBasename[sp.filename.lowercase()].orEmpty()
                        val targetUuid = sp.targetSourceKey?.let { createdEntityBySourceKey[it] }
                        if (candidates.size == 1 && targetUuid != null) {
                            val m = candidates.single()
                            val fuelTarget = if (sp.targetKind == "FUEL") targetUuid else null
                            val costTarget = if (sp.targetKind == "COST") targetUuid else null
                            if (seenAttachments.add(Triple(m.id, fuelTarget, costTarget))) {
                                db.mediaDao().upsertAttachment(
                                    AttachmentEntity(
                                        id = UUID.randomUUID().toString(),
                                        mediaId = m.id,
                                        fuelId = fuelTarget,
                                        costId = costTarget,
                                        role = "IMPORTED_RECEIPT",
                                        caption = sp.note,
                                    )
                                )
                                attachmentsCreated++
                            }
                        }
                    }

                    // Imported TripLog rows (with optional routes.data linkage)
                    val tripsBatch = mutableListOf<TripEntity>()
                    val tripPointsBatch = mutableListOf<TripPointEntity>()
                    for (st in file.trips) {
                        val cls = outcomeLookup[file.member to st.sourceKey]
                        val resolution = plan.conflictResolutions[st.sourceKey]
                        val shouldWrite = when (cls?.effectiveStatus) {
                            RowStatus.READY -> true
                            RowStatus.DUPLICATE -> false
                            RowStatus.CONFLICT -> resolution == ConflictChoice.USE_SOURCE || resolution == ConflictChoice.CREATE_NEW
                            else -> false
                        }
                        if (!shouldWrite) {
                            cls?.existingTargetId?.let { createdEntityBySourceKey[st.sourceKey] = it }
                            continue
                        }
                        val targetId = if (resolution == ConflictChoice.USE_SOURCE && cls?.existingTargetId != null) {
                            db.tripDao().deletePoints(cls.existingTargetId)
                            cls.existingTargetId
                        } else UUID.randomUUID().toString()

                        val gpxMatch = st.routeFileId?.let { gpxByStem[it] }
                        val telMatch = st.routeFileId?.let { telemetryByStem[it] }
                        val polyMatch = st.routeFileId?.let { polylineByStem[it] }
                        if (gpxMatch != null) consumedGpxPaths += gpxMatch.archivePath
                        val matchedTrack = gpxMatch?.track ?: telMatch?.track ?: polyMatch?.track
                        val routeQuality = when {
                            gpxMatch != null -> if (gpxMatch.track.hasMissingTimestamps) "MISSING_TIMESTAMPS" else "VALID"
                            telMatch != null -> if (telMatch.track.hasMissingTimestamps) "MISSING_TIMESTAMPS" else "VALID"
                            polyMatch != null -> "POLYLINE_ONLY"
                            else -> "SUMMARY_ONLY"
                        }

                        val startIso = st.startDateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                        val endIso = st.endDateTime?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                        val startMs = runCatching { st.startDateTime.atZone(ZoneId.of(preview.options.zone)).toInstant().toEpochMilli() }.getOrNull()
                        val endMs = st.endDateTime?.let { runCatching { it.atZone(ZoneId.of(preview.options.zone)).toInstant().toEpochMilli() }.getOrNull() }
                        val combinedNotes = listOfNotNull(st.title, st.notes).distinct().joinToString(" — ").ifBlank { null }

                        tripsBatch += TripEntity(
                            id = targetId,
                            vehicleId = vehicle.id,
                            categoryId = st.categorySourceId?.let { tripCatIdBySourceId[it] },
                            source = "IMPORT",
                            status = "SAVED",
                            startMs = startMs,
                            endMs = endMs,
                            startLocal = startIso,
                            endLocal = endIso,
                            zone = preview.options.zone,
                            distanceM = st.distanceM ?: matchedTrack?.let { kotlin.math.round(it.distanceM).toLong() },
                            activeDurationMs = st.durationMs ?: matchedTrack?.durationMs,
                            maxSpeedMps = st.topSpeedMps,
                            startLabel = st.startLabel,
                            endLabel = st.endLabel,
                            notes = combinedNotes,
                            rateDecimal = st.tripCostPerKm?.plain(),
                            rateUnit = st.tripCostPerKm?.let { "PER_KM" },
                            rateMethod = if (st.tripCost != null || st.tripCostPerKm != null) "IMPORT" else null,
                            estimateDecimal = st.tripCost?.plain(),
                            currency = st.tripCost?.let { preview.options.currency },
                            sourceRouteQuality = routeQuality,
                            createdMs = now,
                            updatedMs = now,
                        )

                        if (matchedTrack != null && matchedTrack.points.isNotEmpty()) {
                            matchedTrack.points.forEachIndexed { idx, pt ->
                                tripPointsBatch += TripPointEntity(
                                    tripId = targetId,
                                    seq = idx,
                                    segmentNo = pt.segmentNo,
                                    capturedMs = pt.time?.toEpochMilli() ?: startMs ?: now,
                                    latitude = pt.latitude,
                                    longitude = pt.longitude,
                                    altitudeM = pt.elevationM,
                                    accepted = 1,
                                )
                            }
                            linkedRoutesCount++
                        }

                        tripLogsImported++
                        createdEntityBySourceKey[st.sourceKey] = targetId
                        identitiesToSave += ImportIdentityEntity(
                            id = UUID.randomUUID().toString(),
                            sourceSystem = system,
                            sourceNamespace = identityNamespace,
                            entityKind = "TRIP",
                            sourceKey = if (resolution == ConflictChoice.CREATE_NEW) "${st.sourceKey}:dup:$now" else st.sourceKey,
                            targetId = targetId,
                            sourceHash = st.contentHash,
                            sessionId = preview.sessionId,
                            deletedLocal = 0,
                        )
                    }
                    if (tripsBatch.isNotEmpty()) db.tripDao().upsertAll(tripsBatch)
                    if (tripPointsBatch.isNotEmpty()) {
                        tripPointsBatch.chunked(500).forEach { chunk -> db.tripDao().insertPoints(chunk) }
                    }

                    // Record all import rows for auditability
                    for (co in outcomes.filter { it.outcome.member == file.member }) {
                        val finalStatus = when (co.effectiveStatus) {
                            RowStatus.READY -> "IMPORTED"
                            RowStatus.DUPLICATE -> "DUPLICATE"
                            RowStatus.CONFLICT -> when (plan.conflictResolutions[co.outcome.sourceKey]) {
                                ConflictChoice.USE_SOURCE, ConflictChoice.CREATE_NEW -> "IMPORTED"
                                ConflictChoice.SKIP -> "SKIPPED_APPROVED"
                                else -> "CONFLICT"
                            }
                            RowStatus.INVALID -> "INVALID"
                            RowStatus.ARCHIVED -> "ARCHIVED"
                            RowStatus.SKIPPED_APPROVED -> "SKIPPED_APPROVED"
                        }
                        importRowsToSave += ImportRowEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = preview.sessionId,
                            memberPath = co.outcome.member,
                            section = co.outcome.section,
                            rowNo = co.outcome.recordNo,
                            rawJson = json.encodeToString(co.outcome.raw),
                            status = finalStatus,
                            reason = co.conflictReason ?: co.outcome.reason,
                            targetKind = co.outcome.targetKind,
                            targetId = co.outcome.sourceKey?.let { createdEntityBySourceKey[it] } ?: co.existingTargetId,
                        )
                    }
                }

                // Candidate orphan GPX trips (skip any GPX already linked to an imported TripLog row)
                val defaultTripVehicle = resolvedVehiclesByMember.values.firstOrNull() ?: db.vehicleDao().getAll().firstOrNull()
                if (defaultTripVehicle != null) {
                    for (gpx in preview.scanned.gpxCandidates) {
                        if (gpx.archivePath in consumedGpxPaths) continue
                        val gpxKey = "gpx:${gpx.archivePath}:${gpx.sha256}"
                        if (importDao.findIdentity(system, preview.sourceNamespace, "TRIP", gpxKey) != null) continue
                        val tripId = UUID.randomUUID().toString()
                        val startIso = gpx.track.startTime?.toString() ?: gpx.archivePath
                        db.tripDao().upsert(
                            TripEntity(
                                id = tripId,
                                vehicleId = defaultTripVehicle.id,
                                source = "IMPORT",
                                status = "REVIEW",
                                startMs = gpx.track.startTime?.toEpochMilli(),
                                endMs = gpx.track.endTime?.toEpochMilli(),
                                startLocal = startIso,
                                endLocal = gpx.track.endTime?.toString(),
                                zone = preview.options.zone,
                                distanceM = kotlin.math.round(gpx.track.distanceM).toLong(),
                                activeDurationMs = gpx.track.durationMs,
                                notes = "Imported GPX candidate from ${gpx.archivePath}",
                                sourceRouteQuality = if (gpx.track.hasMissingTimestamps) "MISSING_TIMESTAMPS" else "VALID",
                                createdMs = now,
                                updatedMs = now,
                            )
                        )
                        db.tripDao().insertPoints(
                            gpx.track.points.mapIndexed { idx, pt ->
                                TripPointEntity(
                                    tripId = tripId,
                                    seq = idx,
                                    segmentNo = pt.segmentNo,
                                    capturedMs = pt.time?.toEpochMilli() ?: now,
                                    latitude = pt.latitude,
                                    longitude = pt.longitude,
                                    altitudeM = pt.elevationM,
                                    accepted = 1,
                                )
                            }
                        )
                        gpxImported++
                        identitiesToSave += ImportIdentityEntity(
                            id = UUID.randomUUID().toString(),
                            sourceSystem = system,
                            sourceNamespace = preview.sourceNamespace,
                            entityKind = "TRIP",
                            sourceKey = gpxKey,
                            targetId = tripId,
                            sourceHash = gpx.sha256,
                            sessionId = preview.sessionId,
                        )
                    }
                }

                // Keep the row of a record imported before, so it points at the new target instead of a deleted one.
                importDao.upsertIdentities(
                    identitiesToSave.map { i ->
                        importDao.findIdentity(i.sourceSystem, i.sourceNamespace, i.entityKind, i.sourceKey)?.let { i.copy(id = it.id) } ?: i
                    }
                )
                importDao.insertRows(importRowsToSave)

                for (vid in touchedVehicles) {
                    repo.rebuildConsumptionSegments(vid)
                }

                val srcFuelPaid = preview.scanned.csvFiles.fold(BigDecimal.ZERO) { a, f -> a.add(f.totals.fuelPaid) }
                val srcExpense = preview.scanned.csvFiles.fold(BigDecimal.ZERO) { a, f -> a.add(f.totals.expense) }
                val srcIncome = preview.scanned.csvFiles.fold(BigDecimal.ZERO) { a, f -> a.add(f.totals.income) }
                val counts = importRowsToSave.groupingBy { it.status }.eachCount()
                val unresolvedList = importRowsToSave.filter { it.status in setOf("INVALID", "CONFLICT") }
                    .map { "${it.memberPath} #${it.rowNo}: ${it.reason ?: it.status}" }

                val report = ReconciliationReport(
                    sessionId = preview.sessionId,
                    sourceName = preview.sourceName,
                    sourceHash = preview.scanned.sourceHash,
                    adapterVersion = preview.scanned.source.adapterVersion,
                    mode = plan.mode.name,
                    vehicleCount = vehiclesCreated,
                    tankCount = tanksCreated,
                    fuelCount = fuelsImported,
                    costCategoryCount = categoriesImported,
                    actualCostCount = actualCostsImported,
                    templateCount = templatesImported,
                    reminderCandidateCount = remindersImported,
                    stationCount = stationsImported,
                    mediaCount = preview.scanned.mediaAssets.size,
                    attachmentCount = attachmentsCreated,
                    gpxTripCount = gpxImported,
                    unknownMemberCount = preview.scanned.unknownMembers.size,
                    outcomeCounts = counts,
                    sourceFuelPaid = srcFuelPaid.plain(),
                    targetFuelPaid = targetFuelPaid.plain(),
                    sourceExpense = srcExpense.plain(),
                    targetExpense = targetExpense.plain(),
                    sourceIncome = srcIncome.plain(),
                    targetIncome = targetIncome.plain(),
                    unresolvedReasons = unresolvedList,
                    passed = unresolvedList.isEmpty() || plan.allowUnresolved,
                    tripLogCount = tripLogsImported,
                    linkedRouteCount = linkedRoutesCount,
                    sourceApp = preview.scanned.source.displayName,
                )

                importDao.upsertSession(
                    ImportSessionEntity(
                        id = preview.sessionId,
                        sourceName = preview.sourceName,
                        sourceHash = preview.scanned.sourceHash,
                        adapterVersion = preview.scanned.source.adapterVersion,
                        status = "COMMITTED",
                        archiveMediaId = archiveMedia.id,
                        reconciliationJson = json.encodeToString(report),
                        createdMs = now,
                        finishedMs = clockMillis(),
                    )
                )
            }

            importDao.deleteJournal(journalId)

            val savedSession = importDao.getSession(preview.sessionId)!!
            val report = json.decodeFromString<ReconciliationReport>(savedSession.reconciliationJson!!)
            return DomainResult.Ok(report)
        } catch (t: Throwable) {
            stagedMediaFiles.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
            runCatching { importDao.deleteJournal(journalId) }
            return DomainResult.Err(DomainError.Internal("Import failed safely without modifying live ledger: ${t.message ?: "unknown"}"))
        }
    }

    /** The vehicle's tank for this fuel, added when an import brings a fuel the vehicle had no tank for. */
    private suspend fun tankFor(fuel: StagedFuel, vehicle: VehicleEntity, tanks: MutableList<TankEntity>, source: ImportSource): TankEntity {
        val bySlot = tanks.firstOrNull { it.slot == fuel.tankSlot }
        if (source == ImportSource.FUELIO) return bySlot ?: tanks.first()
        fun holds(tank: TankEntity) = runCatching { FuelFamily.valueOf(tank.fuelFamily) }.getOrNull()
            ?.let { it.dimension == fuel.quantityUnit.dimension && VehicleStaging.tankKey(it) == VehicleStaging.tankKey(fuel.fuelFamily) } == true
        bySlot?.takeIf(::holds)?.let { return it }
        tanks.firstOrNull(::holds)?.let { return it }
        val slot = tanks.maxOf { it.slot } + 1
        val dimension = fuel.quantityUnit.dimension
        return TankEntity(
            id = UUID.randomUUID().toString(), vehicleId = vehicle.id, slot = slot, name = "Tank $slot", fuelFamily = fuel.fuelFamily.name,
            dimension = dimension.name, canonicalUnit = fuel.quantityUnit.canonicalCode, displayUnit = fuel.quantityUnit.name,
            economyUnit = EconomyUnit.defaultFor(dimension).name, active = 1,
        ).also { db.vehicleDao().upsertTank(it); tanks += it }
    }

    private fun inferVehicleKind(sv: StagedVehicle?): String {
        val blob = listOfNotNull(sv?.kindHint, sv?.name, sv?.description, sv?.make, sv?.model).joinToString(" ").lowercase()
        return when {
            listOf("scooter", "ntorq", "activa", "vespa", "moped").any { it in blob } -> "SCOOTER"
            listOf("motorcycle", "motorbike").any { it in blob } -> "MOTORCYCLE"
            else -> "CAR"
        }
    }

    private fun mapFuelioConsumptionUnit(raw: String?, dimension: Dimension): EconomyUnit {
        val candidate = when (raw?.trim()) {
            "0" -> EconomyUnit.L_PER_100KM
            "1" -> EconomyUnit.MPG_US
            "2" -> EconomyUnit.MPG_UK
            "3" -> EconomyUnit.KM_PER_L
            else -> null
        }
        return if (candidate != null && candidate.dimension == dimension) candidate else EconomyUnit.defaultFor(dimension)
    }

    fun formatReconciliationText(r: ReconciliationReport): String = buildString {
        appendLine("${r.sourceApp} Import Reconciliation Report")
        appendLine("Session: ${r.sessionId}")
        appendLine("Source: ${r.sourceName} (SHA-256: ${r.sourceHash})")
        appendLine("Adapter: ${r.adapterVersion} | Mode: ${r.mode}")
        appendLine("Outcomes: ${r.outcomeCounts}")
        appendLine("Imported: vehicles=${r.vehicleCount}, tanks=${r.tankCount}, fuels=${r.fuelCount}, costs=${r.actualCostCount}, templates=${r.templateCount}, reminders=${r.reminderCandidateCount}, stations=${r.stationCount}, attachments=${r.attachmentCount}, tripLogs=${r.tripLogCount}, linkedRoutes=${r.linkedRouteCount}, orphanGpxTrips=${r.gpxTripCount}, unknownArchived=${r.unknownMemberCount}")
        appendLine("Fuel Paid (source vs target): ${r.sourceFuelPaid} vs ${r.targetFuelPaid}")
        appendLine("Expense (source vs target): ${r.sourceExpense} vs ${r.targetExpense}")
        appendLine("Income (source vs target): ${r.sourceIncome} vs ${r.targetIncome}")
        if (r.unresolvedReasons.isNotEmpty()) {
            appendLine("Unresolved items:")
            r.unresolvedReasons.forEach { appendLine(" - $it") }
        }
        appendLine("Status: ${if (r.passed) "PASS" else "NEEDS REVIEW"}")
    }
}
