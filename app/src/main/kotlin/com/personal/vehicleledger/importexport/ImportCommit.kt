package com.personal.vehicleledger.importexport

import androidx.room.withTransaction
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.db.*
import com.pvl.domain.*
import com.pvl.domain.archive.StagedGpxCandidate
import com.pvl.domain.fuelio.*
import com.pvl.domain.gpx.GpxTrack
import com.pvl.domain.importer.ImportSource
import com.pvl.domain.importer.VehicleStaging
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.round

/**
 * Writes one approved import. Everything goes into a single transaction, so an import is saved whole or
 * not at all. Used once per import, because it counts what it writes for the report.
 */
internal class ImportCommit(
    private val plan: ApprovedImportPlan,
    private val repo: LedgerRepository,
    private val mediaStore: MediaStoreManager,
    private val json: Json,
    private val clockMillis: () -> Long,
) {
    private val db = repo.db
    private val preview = plan.preview
    private val scanned = preview.scanned
    private val system = scanned.source.systemName
    private val zone = preview.options.zone
    private val currency = preview.options.currency
    private val replacing = plan.mode == ImportMode.REPLACE
    private val now = clockMillis()

    /** Replacing empties the garage first, so rows that duplicated or conflicted with it are simply new. */
    private val outcomes = if (!replacing) preview.classifiedOutcomes else preview.classifiedOutcomes.map {
        if (it.outcome.status == RowStatus.READY) ClassifiedOutcome(it.outcome, RowStatus.READY, null, null) else it
    }

    /** By file and key. The first outcome with a key is the staged record; later ones are its repeats in the same file. */
    private val outcomeOfRecord = HashMap<Pair<String, String>, ClassifiedOutcome>().apply {
        outcomes.forEach { o -> o.outcome.sourceKey?.let { putIfAbsent(o.outcome.member to it, o) } }
    }

    private val gpxByRoute = scanned.gpxCandidates.associateBy {
        it.archivePath.substringAfterLast('/').substringAfterLast("::").removePrefix("route-").removeSuffix(".gpx")
    }
    private val telemetryByRoute = scanned.routeTracks.filter { it.format == "TELEMETRY_CSV" }.associateBy { it.routeId }
    private val polylineByRoute = scanned.routeTracks.filter { it.format == "POLYLINE" }.associateBy { it.routeId }

    private val newMedia = mutableListOf<MediaEntity>()
    private val mediaByFilename = HashMap<String, MutableList<MediaEntity>>()
    private val attached = HashSet<Triple<String, String?, String?>>()

    private val costCategories = HashMap<String, CostCategoryEntity>()
    private val tripCategories = HashMap<String, TripCategoryEntity>()
    private val recordIds = HashMap<String, String>()
    private val identities = mutableListOf<ImportIdentityEntity>()
    private val rows = mutableListOf<ImportRowEntity>()
    private val vehicles = mutableListOf<VehicleEntity>()
    private val linkedGpxPaths = HashSet<String>()
    private val count = Counts()

    private class Counts {
        var vehicles = 0
        var tanks = 0
        var fuels = 0
        var categories = 0
        var costs = 0
        var templates = 0
        var reminders = 0
        var stations = 0
        var attachments = 0
        var gpxTrips = 0
        var tripLogs = 0
        var linkedRoutes = 0
        var fuelPaid: BigDecimal = BigDecimal.ZERO
        var expense: BigDecimal = BigDecimal.ZERO
        var income: BigDecimal = BigDecimal.ZERO
    }

    /** One source file and the vehicle its records go to. */
    private class Target(
        val file: FuelioFile,
        val vehicle: VehicleEntity,
        val identityNamespace: String,
        val segment: OdoSegmentEntity,
        val tanks: MutableList<TankEntity>,
    ) {
        val distanceUnit = runCatching { DistanceUnit.valueOf(vehicle.distanceUnit) }.getOrDefault(DistanceUnit.KM)
        val costCategoryIds = HashMap<String, String>()
        val tripCategoryIds = HashMap<String, String>()
        val stationIds = HashMap<String, String>()
    }

    /** Where a source record is written to: its own new row, or the row it replaces. */
    private class Slot(val id: String, val sourceKey: String, val replacesExisting: Boolean)

    suspend fun run(): DomainResult<ReconciliationReport> {
        val importDao = db.importBackupDao()
        val journalId = newId()
        return try {
            // Files can't be rolled back with the database, so the journal lists them until the commit is through.
            val archive = stageMedia()
            importDao.upsertJournal(
                RecoveryJournalEntity(
                    id = journalId,
                    operation = "FUELIO_IMPORT_COMMIT",
                    state = "STAGED",
                    payloadJson = newMedia.joinToString(",") { it.relativePath },
                    createdMs = now,
                    updatedMs = now,
                )
            )
            val report = db.withTransaction { writeEverything(archive) }
            importDao.deleteJournal(journalId)
            DomainResult.Ok(report)
        } catch (t: Throwable) {
            newMedia.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
            runCatching { importDao.deleteJournal(journalId) }
            DomainResult.Err(DomainError.Internal("Import failed safely without modifying live ledger: ${t.message ?: "unknown"}"))
        }
    }

    /** Saves the source file and its pictures, and returns the record of the source file. */
    private suspend fun stageMedia(): MediaEntity {
        val archive = mediaStore.writeMediaBytes(
            bytes = preview.sourceBytes,
            mimeType = if (scanned.isZip) "application/zip" else "text/csv",
            originalFilename = preview.sourceName,
            note = "Imported source archive",
            nowMs = now,
        )
        newMedia += archive
        for (asset in scanned.mediaAssets) {
            val media = db.mediaDao().findBySha256(asset.sha256) ?: mediaStore.writeMediaBytes(
                bytes = asset.bytes,
                mimeType = asset.mimeType,
                originalFilename = asset.basename,
                nowMs = now,
            ).also { newMedia += it }
            mediaByFilename.getOrPut(asset.basename.lowercase()) { mutableListOf() }.add(media)
        }
        return archive
    }

    private suspend fun writeEverything(archive: MediaEntity): ReconciliationReport {
        if (replacing) {
            db.clearAllTables()
            VehicleLedgerDatabase.ensurePartialIndexesAndSeeds(db.openHelper.writableDatabase)
        }
        db.mediaDao().upsertAllMedia(newMedia)
        val session = ImportSessionEntity(
            id = preview.sessionId,
            sourceName = preview.sourceName,
            sourceHash = scanned.sourceHash,
            adapterVersion = scanned.source.adapterVersion,
            status = "COMMITTING",
            archiveMediaId = archive.id,
            planJson = json.encodeToString(mapOf("mode" to plan.mode.name, "namespace" to preview.sourceNamespace)),
            createdMs = now,
        )
        db.importBackupDao().upsertSession(session)

        db.costDao().getCategories().associateByTo(costCategories) { it.name.lowercase() }
        db.tripDao().getCategories().associateByTo(tripCategories) { it.name.lowercase() }

        scanned.csvFiles.forEach { importFile(it) }
        importUnlinkedGpxTrips()
        saveProvenance()
        vehicles.map { it.id }.distinct().forEach { repo.rebuildConsumptionSegments(it) }

        val report = report()
        db.importBackupDao().upsertSession(
            session.copy(
                status = "COMMITTED",
                planJson = null,
                reconciliationJson = json.encodeToString(report),
                finishedMs = clockMillis(),
            )
        )
        return report
    }

    private suspend fun importFile(file: FuelioFile) {
        val vehicle = resolveVehicle(file)
        vehicles += vehicle
        bindVehicle(file, vehicle)
        val target = Target(
            file = file,
            vehicle = vehicle,
            identityNamespace = importIdentityNamespace(preview.sourceNamespace, file, vehicle.id),
            segment = db.odometerDao().getSegments(vehicle.id).first(),
            tanks = db.vehicleDao().getTanks(vehicle.id).toMutableList(),
        )
        importCategories(target)
        importStations(target)
        file.fuels.forEach { importFuel(target, it) }
        file.costs.forEach { importCost(target, it) }
        file.pictures.forEach { attachPicture(it) }
        importTrips(target)
        outcomes.filter { it.outcome.member == file.member }.mapTo(rows, ::importRow)
    }

    // Vehicles

    private suspend fun resolveVehicle(file: FuelioFile): VehicleEntity {
        val chosenId = if (file.member in plan.vehicleOverrides) {
            plan.vehicleOverrides[file.member]
        } else {
            preview.vehicleChoices.firstOrNull { it.fileMember == file.member }?.matchedVehicleId
        }
        val vehicle = chosenId?.let { db.vehicleDao().getById(it) } ?: createVehicle(file)
        val price = file.vehicle?.purchasePrice
        if (price != null && vehicle.purchasePriceDecimal == null) {
            val purchaseDate = file.vehicle?.purchaseDate?.toString()
            db.vehicleDao().upsert(vehicle.copy(purchasePriceDecimal = price.plain(), purchaseDate = purchaseDate, updatedMs = now))
        }
        return vehicle
    }

    private suspend fun createVehicle(file: FuelioFile): VehicleEntity {
        val source = file.vehicle
        val name = plan.newVehicleNames[file.member]?.trim()?.ifEmpty { null }
            ?: source?.name
            ?: file.member.substringBeforeLast('.').ifBlank { "Imported Vehicle" }
        val vehicle = VehicleEntity(
            id = newId(),
            name = name,
            kind = inferVehicleKind(source),
            make = source?.make,
            model = source?.model,
            modelYear = source?.year,
            vin = source?.vin,
            plate = source?.plate,
            insuranceRef = source?.insurance,
            description = source?.description,
            currency = currency,
            distanceUnit = (source?.distanceUnit ?: DistanceUnit.KM).name,
            timezone = zone,
            archived = if (source?.active == false) 1 else 0,
            sortOrder = db.vehicleDao().getAll().size,
            acquiredDate = source?.purchaseDate?.toString(),
            purchasePriceDecimal = source?.purchasePrice?.plain(),
            purchaseDate = source?.purchaseDate?.toString(),
            resaleValueDecimal = source?.salePrice?.plain(),
            createdMs = now,
            updatedMs = now,
        )
        db.vehicleDao().upsert(vehicle)
        count.vehicles++

        val tanks = source?.tanks ?: listOf(StagedTank(1, null, preview.options.defaultFuelFamily, null, QuantityUnit.L, null))
        for (tank in tanks) {
            db.vehicleDao().upsertTank(
                TankEntity(
                    id = newId(),
                    vehicleId = vehicle.id,
                    slot = tank.slot,
                    name = if (tank.slot == 1) "Main Tank" else "Tank ${tank.slot}",
                    fuelFamily = tank.family.name,
                    dimension = tank.family.dimension.name,
                    canonicalUnit = tank.unit.canonicalCode,
                    displayUnit = tank.unit.name,
                    economyUnit = mapFuelioConsumptionUnit(source?.consumptionRaw, tank.family.dimension).name,
                    capacityDecimal = tank.capacity?.plain(),
                    active = 1,
                )
            )
            count.tanks++
        }
        db.odometerDao().upsertSegment(
            OdoSegmentEntity(
                id = newId(),
                vehicleId = vehicle.id,
                startMs = now,
                rawStartM = 0L,
                offsetM = 0L,
                reason = "INITIAL_IMPORT",
                createdMs = now,
            )
        )
        return vehicle
    }

    /** Remembers which vehicle a name in the source stands for. A file without a name says nothing to remember. */
    private suspend fun bindVehicle(file: FuelioFile, vehicle: VehicleEntity) {
        if (file.vehicle?.named == false) return
        val dao = db.importBackupDao()
        val key = importVehicleKey(file)
        dao.upsertVehicleBinding(
            ImportVehicleBindingEntity(
                id = dao.findVehicleBinding(preview.sourceNamespace, key)?.id ?: newId(),
                sourceNamespace = preview.sourceNamespace,
                sourceVehicleKey = key,
                vehicleId = vehicle.id,
                evidenceJson = json.encodeToString(mapOf("member" to file.member, "vehicleName" to vehicle.name)),
            )
        )
    }

    private fun inferVehicleKind(source: StagedVehicle?): String {
        val words = listOfNotNull(source?.kindHint, source?.name, source?.description, source?.make, source?.model).joinToString(" ").lowercase()
        return when {
            listOf("scooter", "ntorq", "activa", "vespa", "moped").any { it in words } -> "SCOOTER"
            listOf("motorcycle", "motorbike").any { it in words } -> "MOTORCYCLE"
            else -> "CAR"
        }
    }

    private fun mapFuelioConsumptionUnit(raw: String?, dimension: Dimension): EconomyUnit {
        val unit = when (raw?.trim()) {
            "0" -> EconomyUnit.L_PER_100KM
            "1" -> EconomyUnit.MPG_US
            "2" -> EconomyUnit.MPG_UK
            "3" -> EconomyUnit.KM_PER_L
            else -> null
        }
        return unit?.takeIf { it.dimension == dimension } ?: EconomyUnit.defaultFor(dimension)
    }

    // Categories and stations

    private suspend fun importCategories(target: Target) {
        for (category in target.file.categories) {
            val key = category.name.lowercase()
            val saved = costCategories[key] ?: CostCategoryEntity(
                newId(), category.name, category.color, null, category.priority ?: costCategories.size, 0, now,
            ).also {
                db.costDao().upsertCategory(it)
                costCategories[key] = it
                count.categories++
            }
            target.costCategoryIds[category.sourceId] = saved.id
        }
        for (category in target.file.tripCategories) {
            val key = category.name.lowercase()
            val saved = tripCategories[key] ?: TripCategoryEntity(newId(), category.name, null, 0).also {
                db.tripDao().upsertCategory(it)
                tripCategories[key] = it
            }
            target.tripCategoryIds[category.sourceId] = saved.id
        }
    }

    private suspend fun importStations(target: Target) {
        for (station in target.file.stations) {
            val providerId = station.stationId ?: station.sourceKey
            val known = db.stationDao().getAll().firstOrNull { it.provider == STATION_PROVIDER && it.providerStationId == providerId }
            val stationId = known?.id ?: newId().also {
                db.stationDao().upsert(
                    StationEntity(
                        id = it,
                        provider = STATION_PROVIDER,
                        providerStationId = providerId,
                        name = station.name,
                        address = station.description,
                        countryCode = station.countryCode,
                        latitude = station.latitude,
                        longitude = station.longitude,
                        note = station.description,
                        observedMs = now,
                    )
                )
                count.stations++
            }
            db.stationDao().upsertFavorite(FavoriteStationEntity(newId(), target.vehicle.id, stationId, now))
            station.stationId?.let { target.stationIds[it] = stationId }
        }
    }

    // Fuel, costs and reminders

    private suspend fun importFuel(target: Target, fuel: StagedFuel) {
        val slot = slotFor(target, fuel.sourceKey) ?: return
        val tank = tankFor(target, fuel)
        val existing = db.fuelDao().getById(slot.id)
        val eventMs = epochMs(fuel.localDateTime)
        val odoId = saveOdometer(
            target, existing?.odoId ?: newId(), fuel.odoRaw, fuel.odoUnit, fuel.localDateTime, fuel.precision, fuel.ordinal,
        )
        val weatherId = fuel.weatherRaw?.let { raw ->
            newId().also { db.fuelDao().upsertWeather(WeatherObservationEntity(it, eventMs, null, raw, null, "FUELIO_IMPORT", "UNKNOWN", raw)) }
        }
        db.fuelDao().upsert(
            FuelEntryEntity(
                id = slot.id,
                vehicleId = target.vehicle.id,
                tankId = tank.id,
                odoId = odoId,
                eventMs = eventMs,
                localDatetime = fuel.localDateTime.iso(),
                zone = zone,
                timePrecision = fuel.precision.name,
                sourceOrdinal = fuel.ordinal,
                fuelType = fuel.fuelFamily.name,
                quantityDecimal = fuel.quantityUnit.canonical(fuel.quantity).plain(),
                quantityUnit = fuel.quantityUnit.canonicalCode,
                originalQuantity = fuel.quantity.plain(),
                originalUnit = fuel.quantityUnit.name,
                unitPriceDecimal = fuel.unitPrice?.let { fuel.quantityUnit.pricePerCanonical(it) }?.plain(),
                paidDecimal = fuel.paid?.plain(),
                currency = currency,
                priceQuality = when {
                    fuel.priceConflict -> "IMPORTED_MISMATCH"
                    fuel.paid != null -> "EXACT"
                    else -> "UNKNOWN"
                },
                fillKind = fuel.fillKind.name,
                missedPrevious = if (fuel.missed) 1 else 0,
                excludedDistanceM = fuel.excludedM,
                stationId = fuel.stationRef?.let { target.stationIds[it] },
                stationLabel = fuel.stationName ?: fuel.city,
                city = fuel.city,
                latitude = fuel.latitude,
                longitude = fuel.longitude,
                weatherId = weatherId,
                notes = fuel.notes,
                createdMs = existing?.createdMs ?: now,
                updatedMs = now,
            )
        )
        count.fuels++
        fuel.paid?.let { count.fuelPaid += it }
        remember(target, slot, "FUEL", fuel.contentHash)
    }

    /** The vehicle's tank for this fuel, added when an import brings a fuel the vehicle had no tank for. */
    private suspend fun tankFor(target: Target, fuel: StagedFuel): TankEntity {
        val tanks = target.tanks
        val bySlot = tanks.firstOrNull { it.slot == fuel.tankSlot }
        if (scanned.source == ImportSource.FUELIO) return bySlot ?: tanks.first()

        val dimension = fuel.quantityUnit.dimension
        fun holds(tank: TankEntity): Boolean {
            val family = runCatching { FuelFamily.valueOf(tank.fuelFamily) }.getOrNull() ?: return false
            return family.dimension == dimension && VehicleStaging.tankKey(family) == VehicleStaging.tankKey(fuel.fuelFamily)
        }
        bySlot?.takeIf(::holds)?.let { return it }
        tanks.firstOrNull(::holds)?.let { return it }

        val slot = tanks.maxOf { it.slot } + 1
        return TankEntity(
            id = newId(),
            vehicleId = target.vehicle.id,
            slot = slot,
            name = "Tank $slot",
            fuelFamily = fuel.fuelFamily.name,
            dimension = dimension.name,
            canonicalUnit = fuel.quantityUnit.canonicalCode,
            displayUnit = fuel.quantityUnit.name,
            economyUnit = EconomyUnit.defaultFor(dimension).name,
            active = 1,
        ).also {
            db.vehicleDao().upsertTank(it)
            tanks += it
        }
    }

    private suspend fun importCost(target: Target, cost: StagedCost) {
        val slot = slotFor(target, cost.sourceKey) ?: return
        val categoryId = cost.categorySourceId?.let { target.costCategoryIds[it] } ?: "cat_other"
        if (cost.isTemplate) saveTemplate(target, slot, cost, categoryId) else saveActualCost(target, slot, cost, categoryId)
        if (cost.remindDate != null || cost.remindOdoRaw != null) saveReminder(target, slot, cost, categoryId)
        remember(target, slot, if (cost.isTemplate) "COST_TEMPLATE" else "COST", cost.contentHash)
    }

    private suspend fun saveTemplate(target: Target, slot: Slot, cost: StagedCost, categoryId: String) {
        val date = cost.localDateTime.toLocalDate().toString()
        db.costDao().upsertTemplate(
            CostTemplateEntity(
                id = slot.id,
                vehicleId = target.vehicle.id,
                categoryId = categoryId,
                title = cost.title,
                amountDecimal = cost.amount?.plain(),
                currency = currency,
                direction = cost.direction,
                anchorDate = date,
                intervalMonths = cost.repeatMonths,
                nextDate = date,
                // Nothing is posted until the owner has looked at it.
                autoPost = 0,
                status = "PAUSED",
                notes = cost.notes,
                createdMs = now,
                updatedMs = now,
            )
        )
        count.templates++
    }

    private suspend fun saveActualCost(target: Target, slot: Slot, cost: StagedCost, categoryId: String) {
        val odoId = cost.odoRaw?.takeIf { it.signum() > 0 }?.let {
            saveOdometer(target, newId(), it, cost.odoUnit ?: target.distanceUnit, cost.localDateTime, cost.precision, cost.recordNo)
        }
        db.costDao().upsert(
            CostEntryEntity(
                id = slot.id,
                vehicleId = target.vehicle.id,
                categoryId = categoryId,
                odoId = odoId,
                title = cost.title,
                eventMs = epochMs(cost.localDateTime),
                localDatetime = cost.localDateTime.iso(),
                zone = zone,
                timePrecision = cost.precision.name,
                sourceOrdinal = cost.recordNo,
                amountDecimal = cost.amount?.plain(),
                currency = currency,
                direction = cost.direction,
                status = "ACTUAL",
                notes = cost.notes,
                createdMs = now,
                updatedMs = now,
            )
        )
        count.costs++
        cost.amount?.let { if (cost.isIncome) count.income += it else count.expense += it }
    }

    private suspend fun saveReminder(target: Target, slot: Slot, cost: StagedCost, categoryId: String) {
        db.reminderDao().upsert(
            ReminderEntity(
                id = newId(),
                vehicleId = target.vehicle.id,
                categoryId = categoryId,
                sourceCostId = slot.id.takeUnless { cost.isTemplate },
                title = cost.title,
                note = cost.notes,
                dueDate = cost.remindDate?.toString(),
                dueOdoM = cost.remindOdoRaw?.let(target.distanceUnit::toMetres),
                repeatMonths = cost.repeatMonths,
                repeatDistanceM = cost.repeatOdoRaw?.let(target.distanceUnit::toMetres),
                // The owner confirms it before it can alert.
                status = "UNRESOLVED",
                createdMs = now,
                updatedMs = now,
            )
        )
        count.reminders++
    }

    private suspend fun saveOdometer(
        target: Target, id: String, reading: BigDecimal, unit: DistanceUnit, at: LocalDateTime, precision: TimePrecision, ordinal: Int,
    ): String {
        val metres = unit.toMetres(reading)
        db.odometerDao().upsertObservation(
            OdoObservationEntity(
                id = id,
                vehicleId = target.vehicle.id,
                segmentId = target.segment.id,
                eventMs = epochMs(at),
                localDatetime = at.iso(),
                zone = zone,
                timePrecision = precision.name,
                sourceOrdinal = ordinal,
                rawDecimal = reading.plain(),
                rawUnit = unit.name,
                rawM = metres,
                logicalM = metres + target.segment.offsetM,
                origin = "IMPORT",
                valid = 1,
            )
        )
        return id
    }

    /** Attaches a picture only when its file name and its record are both certain. */
    private suspend fun attachPicture(picture: StagedPicture) {
        val media = mediaByFilename[picture.filename.lowercase()]?.singleOrNull() ?: return
        val recordId = picture.targetSourceKey?.let { recordIds[it] } ?: return
        val fuelId = recordId.takeIf { picture.targetKind == "FUEL" }
        val costId = recordId.takeIf { picture.targetKind == "COST" }
        if (!attached.add(Triple(media.id, fuelId, costId))) return
        db.mediaDao().upsertAttachment(
            AttachmentEntity(id = newId(), mediaId = media.id, fuelId = fuelId, costId = costId, role = "IMPORTED_RECEIPT", caption = picture.note)
        )
        count.attachments++
    }

    // Trips

    /** Trips and their points are written together at the end of a file, because long histories hold very many points. */
    private suspend fun importTrips(target: Target) {
        val trips = mutableListOf<TripEntity>()
        val points = mutableListOf<TripPointEntity>()
        for (trip in target.file.trips) {
            val slot = slotFor(target, trip.sourceKey) ?: continue
            if (slot.replacesExisting) db.tripDao().deletePoints(slot.id)
            val route = routeOf(trip)
            val entity = tripEntity(target, slot, trip, route)
            trips += entity
            if (route.track != null && route.track.points.isNotEmpty()) {
                points += route.track.toEntities(slot.id, entity.startMs ?: now)
                count.linkedRoutes++
            }
            count.tripLogs++
            remember(target, slot, "TRIP", trip.contentHash)
        }
        if (trips.isNotEmpty()) db.tripDao().upsertAll(trips)
        points.chunked(POINTS_PER_INSERT).forEach { db.tripDao().insertPoints(it) }
    }

    private class Route(val track: GpxTrack?, val quality: String)

    /** The best route recorded for a trip: GPX, then telemetry, then a bare line. */
    private fun routeOf(trip: StagedTrip): Route {
        val id = trip.routeFileId ?: return Route(null, "SUMMARY_ONLY")
        gpxByRoute[id]?.let {
            linkedGpxPaths += it.archivePath
            return Route(it.track, it.track.timeQuality())
        }
        telemetryByRoute[id]?.let { return Route(it.track, it.track.timeQuality()) }
        polylineByRoute[id]?.let { return Route(it.track, "POLYLINE_ONLY") }
        return Route(null, "SUMMARY_ONLY")
    }

    private fun tripEntity(target: Target, slot: Slot, trip: StagedTrip, route: Route) = TripEntity(
        id = slot.id,
        vehicleId = target.vehicle.id,
        categoryId = trip.categorySourceId?.let { target.tripCategoryIds[it] },
        source = "IMPORT",
        status = "SAVED",
        startMs = epochMs(trip.startDateTime),
        endMs = trip.endDateTime?.let(::epochMs),
        startLocal = trip.startDateTime.iso(),
        endLocal = trip.endDateTime?.iso(),
        zone = zone,
        distanceM = trip.distanceM ?: route.track?.roundedDistanceM(),
        activeDurationMs = trip.durationMs ?: route.track?.durationMs,
        maxSpeedMps = trip.topSpeedMps,
        startLabel = trip.startLabel,
        endLabel = trip.endLabel,
        notes = listOfNotNull(trip.title, trip.notes).distinct().joinToString(" — ").ifBlank { null },
        rateDecimal = trip.tripCostPerKm?.plain(),
        rateUnit = trip.tripCostPerKm?.let { "PER_KM" },
        rateMethod = if (trip.tripCost != null || trip.tripCostPerKm != null) "IMPORT" else null,
        estimateDecimal = trip.tripCost?.plain(),
        currency = trip.tripCost?.let { currency },
        sourceRouteQuality = route.quality,
        createdMs = now,
        updatedMs = now,
    )

    /** GPX files that belong to no trip row become trips to review. They name no vehicle, so the first one gets them. */
    private suspend fun importUnlinkedGpxTrips() {
        val vehicle = vehicles.firstOrNull() ?: db.vehicleDao().getAll().firstOrNull() ?: return
        scanned.gpxCandidates.filter { it.archivePath !in linkedGpxPaths }.forEach { importGpxTrip(vehicle, it) }
    }

    private suspend fun importGpxTrip(vehicle: VehicleEntity, gpx: StagedGpxCandidate) {
        val key = "gpx:${gpx.archivePath}:${gpx.sha256}"
        if (db.importBackupDao().findIdentity(system, preview.sourceNamespace, "TRIP", key) != null) return
        val tripId = newId()
        val track = gpx.track
        db.tripDao().upsert(
            TripEntity(
                id = tripId,
                vehicleId = vehicle.id,
                source = "IMPORT",
                status = "REVIEW",
                startMs = track.startTime?.toEpochMilli(),
                endMs = track.endTime?.toEpochMilli(),
                startLocal = track.startTime?.toString() ?: gpx.archivePath,
                endLocal = track.endTime?.toString(),
                zone = zone,
                distanceM = track.roundedDistanceM(),
                activeDurationMs = track.durationMs,
                notes = "Imported GPX candidate from ${gpx.archivePath}",
                sourceRouteQuality = track.timeQuality(),
                createdMs = now,
                updatedMs = now,
            )
        )
        db.tripDao().insertPoints(track.toEntities(tripId, now))
        count.gpxTrips++
        identities += identity(preview.sourceNamespace, "TRIP", key, tripId, gpx.sha256)
    }

    private fun GpxTrack.roundedDistanceM() = round(distanceM).toLong()

    private fun GpxTrack.timeQuality() = if (hasMissingTimestamps) "MISSING_TIMESTAMPS" else "VALID"

    private fun GpxTrack.toEntities(tripId: String, fallbackMs: Long) = points.mapIndexed { index, point ->
        TripPointEntity(
            tripId = tripId,
            seq = index,
            segmentNo = point.segmentNo,
            capturedMs = point.time?.toEpochMilli() ?: fallbackMs,
            latitude = point.latitude,
            longitude = point.longitude,
            altitudeM = point.elevationM,
            accepted = 1,
        )
    }

    // Provenance: which source row became which record, so a later import recognises it.

    /** Null when the record is left as it is. Pictures may still belong to it then. */
    private fun slotFor(target: Target, sourceKey: String): Slot? {
        val outcome = outcomeOfRecord[target.file.member to sourceKey]
        val choice = plan.conflictResolutions[sourceKey]
        val write = when (outcome?.effectiveStatus) {
            RowStatus.READY -> true
            RowStatus.CONFLICT -> choice == ConflictChoice.USE_SOURCE || choice == ConflictChoice.CREATE_NEW
            else -> false
        }
        if (!write) {
            outcome?.existingTargetId?.let { recordIds[sourceKey] = it }
            return null
        }
        val replaced = outcome?.existingTargetId?.takeIf { choice == ConflictChoice.USE_SOURCE }
        return Slot(replaced ?: newId(), sourceKey, replacesExisting = replaced != null)
    }

    private fun remember(target: Target, slot: Slot, kind: String, contentHash: String) {
        recordIds[slot.sourceKey] = slot.id
        val isCopy = plan.conflictResolutions[slot.sourceKey] == ConflictChoice.CREATE_NEW
        val key = if (isCopy) "${slot.sourceKey}:dup:$now" else slot.sourceKey
        identities += identity(target.identityNamespace, kind, key, slot.id, contentHash)
    }

    private fun identity(namespace: String, kind: String, sourceKey: String, recordId: String, hash: String) = ImportIdentityEntity(
        id = newId(),
        sourceSystem = system,
        sourceNamespace = namespace,
        entityKind = kind,
        sourceKey = sourceKey,
        targetId = recordId,
        sourceHash = hash,
        sessionId = preview.sessionId,
        deletedLocal = 0,
    )

    private suspend fun saveProvenance() {
        val dao = db.importBackupDao()
        // Keep the row of a record imported before, so it points at the new target instead of a deleted one.
        dao.upsertIdentities(
            identities.map { new ->
                dao.findIdentity(new.sourceSystem, new.sourceNamespace, new.entityKind, new.sourceKey)?.let { new.copy(id = it.id) } ?: new
            }
        )
        dao.insertRows(rows)
    }

    private fun importRow(classified: ClassifiedOutcome): ImportRowEntity {
        val outcome = classified.outcome
        val status = when (classified.effectiveStatus) {
            RowStatus.READY -> "IMPORTED"
            RowStatus.CONFLICT -> when (plan.conflictResolutions[outcome.sourceKey]) {
                ConflictChoice.USE_SOURCE, ConflictChoice.CREATE_NEW -> "IMPORTED"
                ConflictChoice.SKIP -> "SKIPPED_APPROVED"
                else -> "CONFLICT"
            }
            else -> classified.effectiveStatus.name
        }
        return ImportRowEntity(
            id = newId(),
            sessionId = preview.sessionId,
            memberPath = outcome.member,
            section = outcome.section,
            rowNo = outcome.recordNo,
            rawJson = json.encodeToString(outcome.raw),
            status = status,
            reason = classified.conflictReason ?: outcome.reason,
            targetKind = outcome.targetKind,
            targetId = outcome.sourceKey?.let { recordIds[it] } ?: classified.existingTargetId,
        )
    }

    private fun report(): ReconciliationReport {
        val unresolved = rows.filter { it.status == "INVALID" || it.status == "CONFLICT" }
            .map { "${it.memberPath} #${it.rowNo}: ${it.reason ?: it.status}" }
        fun sourceTotal(amount: (FuelioFile) -> BigDecimal) = scanned.csvFiles.fold(BigDecimal.ZERO) { sum, file -> sum.add(amount(file)) }.plain()
        return ReconciliationReport(
            sessionId = preview.sessionId,
            sourceName = preview.sourceName,
            sourceHash = scanned.sourceHash,
            adapterVersion = scanned.source.adapterVersion,
            mode = plan.mode.name,
            vehicleCount = count.vehicles,
            tankCount = count.tanks,
            fuelCount = count.fuels,
            costCategoryCount = count.categories,
            actualCostCount = count.costs,
            templateCount = count.templates,
            reminderCandidateCount = count.reminders,
            stationCount = count.stations,
            mediaCount = scanned.mediaAssets.size,
            attachmentCount = count.attachments,
            gpxTripCount = count.gpxTrips,
            unknownMemberCount = scanned.unknownMembers.size,
            outcomeCounts = rows.groupingBy { it.status }.eachCount(),
            sourceFuelPaid = sourceTotal { it.totals.fuelPaid },
            targetFuelPaid = count.fuelPaid.plain(),
            sourceExpense = sourceTotal { it.totals.expense },
            targetExpense = count.expense.plain(),
            sourceIncome = sourceTotal { it.totals.income },
            targetIncome = count.income.plain(),
            unresolvedReasons = unresolved,
            passed = unresolved.isEmpty() || plan.allowUnresolved,
            tripLogCount = count.tripLogs,
            linkedRouteCount = count.linkedRoutes,
            sourceApp = scanned.source.displayName,
        )
    }

    private val StagedCost.direction get() = if (isIncome) "INCOME" else "EXPENSE"

    private fun epochMs(at: LocalDateTime): Long? = runCatching { at.atZone(ZoneId.of(zone)).toInstant().toEpochMilli() }.getOrNull()

    private fun LocalDateTime.iso(): String = format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    private fun newId() = UUID.randomUUID().toString()

    private companion object {
        const val STATION_PROVIDER = "FUELIO_IMPORT"
        const val POINTS_PER_INSERT = 500
    }
}

/** Files without a vehicle name are told apart by the vehicle they go to. */
internal fun importIdentityNamespace(namespace: String, file: FuelioFile, vehicleId: String): String =
    if (file.vehicle?.named != false) namespace else "$namespace:$vehicleId"

/** What a vehicle is called in the source, to find it again at the next import. */
internal fun importVehicleKey(file: FuelioFile): String = file.vehicle?.sourceKey ?: "file:${file.member}"
