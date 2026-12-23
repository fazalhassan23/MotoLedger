package com.personal.vehicleledger.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.personal.vehicleledger.data.db.*
import com.pvl.domain.*
import com.pvl.domain.archive.SafeZip
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

data class SaveFuelCommand(
    val id: String? = null,
    val vehicleId: String,
    val tankId: String,
    val localDateTime: LocalDateTime,
    val zone: String,
    val precision: String = "MINUTE",
    val odoRaw: BigDecimal,
    val odoUnit: DistanceUnit,
    val fuelType: FuelFamily,
    val quantity: BigDecimal,
    val quantityUnit: QuantityUnit,
    val unitPrice: BigDecimal?,
    val paid: BigDecimal?,
    val gross: BigDecimal? = null,
    val discount: BigDecimal? = null,
    val discountKind: String? = null,
    val discountInput: BigDecimal? = null,
    val currency: String,
    val priceQuality: String = "EXACT",
    val fillKind: FillKind,
    val missedPrevious: Boolean = false,
    val excludedDistanceM: Long = 0,
    val beforeLevel: BigDecimal? = null,
    val afterLevel: BigDecimal? = null,
    val stationId: String? = null,
    val stationLabel: String? = null,
    val city: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val weatherId: String? = null,
    val notes: String? = null,
    val approveOdometerReset: Boolean = false,
    val resetReason: String? = null,
    val approveLargeOdometerJump: Boolean = false,
)

data class SaveCostCommand(
    val id: String? = null,
    val vehicleId: String,
    val categoryId: String,
    val title: String,
    val localDateTime: LocalDateTime,
    val zone: String,
    val precision: String = "MINUTE",
    val odoRaw: BigDecimal? = null,
    val odoUnit: DistanceUnit = DistanceUnit.KM,
    val amount: BigDecimal?,
    val currency: String,
    val direction: Direction = Direction.EXPENSE,
    val status: String = "ACTUAL",
    val vendor: String? = null,
    val place: String? = null,
    val notes: String? = null,
    val templateId: String? = null,
    val occurrenceDate: String? = null,
    val approveOdometerReset: Boolean = false,
    val resetReason: String? = null,
    val approveLargeOdometerJump: Boolean = false,
)

data class DeletePreview(
    val fuelCount: Int,
    val costCount: Int,
    val reminderCount: Int,
    val tripCount: Int,
)

/**
 * Transactional repository boundary enforcing odometer chronology, consumption interval
 * rebuilds, provenance tombstones, reminder completions, and safe media garbage collection.
 */
class LedgerRepository(
    val db: VehicleLedgerDatabase,
    private val mediaStore: MediaStoreManager,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val vehicleDao = db.vehicleDao()
    private val odoDao = db.odometerDao()
    private val fuelDao = db.fuelDao()
    private val costDao = db.costDao()
    private val reminderDao = db.reminderDao()
    private val tripDao = db.tripDao()
    private val stationDao = db.stationDao()
    private val mediaDao = db.mediaDao()
    private val importDao = db.importBackupDao()

    fun observeVehicles(): Flow<List<VehicleEntity>> = vehicleDao.observeAll()
    fun observeTanks(vehicleId: String): Flow<List<TankEntity>> = vehicleDao.observeTanks(vehicleId)
    fun observeFuels(vehicleId: String): Flow<List<FuelEntryEntity>> = fuelDao.observeByVehicle(vehicleId)
    fun observeConsumption(vehicleId: String): Flow<List<ConsumptionSegmentEntity>> = fuelDao.observeSegments(vehicleId)
    fun observeCostCategories(): Flow<List<CostCategoryEntity>> = costDao.observeCategories()
    fun observeCosts(vehicleId: String): Flow<List<CostEntryEntity>> = costDao.observeByVehicle(vehicleId)
    fun observeTemplates(vehicleId: String): Flow<List<CostTemplateEntity>> = costDao.observeTemplates(vehicleId)
    fun observeReminders(vehicleId: String): Flow<List<ReminderEntity>> = reminderDao.observeByVehicle(vehicleId)
    fun observeTrips(vehicleId: String): Flow<List<TripEntity>> = tripDao.observeByVehicle(vehicleId)
    fun observeTripCategories(): Flow<List<TripCategoryEntity>> = tripDao.observeCategories()
    fun observeActiveSession(): Flow<TrackingSessionEntity?> = tripDao.observeActiveSession()
    fun observeStations(): Flow<List<StationEntity>> = stationDao.observeStations()
    fun observeFavorites(vehicleId: String): Flow<List<FavoriteStationEntity>> = stationDao.observeFavorites(vehicleId)
    fun observeStationPrices(): Flow<List<StationPriceEntity>> = stationDao.observePrices()
    fun observeBluetoothBindings(vehicleId: String): Flow<List<BluetoothBindingEntity>> = vehicleDao.observeBluetoothBindings(vehicleId)

    suspend fun createVehicleWithDefaultTank(
        name: String,
        kind: String = "CAR",
        make: String? = null,
        model: String? = null,
        modelYear: Int? = null,
        vin: String? = null,
        plate: String? = null,
        insuranceRef: String? = null,
        description: String? = null,
        currency: String = "BDT",
        distanceUnit: DistanceUnit = DistanceUnit.KM,
        timezone: String = "Asia/Dhaka",
        fuelFamily: FuelFamily = FuelFamily.PETROL,
        tankCapacity: BigDecimal? = null,
        tankReserve: BigDecimal? = null,
        initialOdoRaw: BigDecimal? = null,
        purchasePrice: BigDecimal? = null,
        purchaseDate: String? = null,
        resaleValue: BigDecimal? = null,
        volumeUnit: QuantityUnit = QuantityUnit.L,
        volumeEconomyUnit: EconomyUnit = EconomyUnit.KM_PER_L,
    ): DomainResult<String> {
        if (name.isBlank()) return DomainResult.Err(DomainError.Validation("name", "REQUIRED", "Vehicle name is required"))
        if (currency.length != 3) return DomainResult.Err(DomainError.Validation("currency", "INVALID_ISO", "3-letter currency code required"))
        val now = clockMillis()
        val vehicleId = UUID.randomUUID().toString()
        val tankId = UUID.randomUUID().toString()
        val segId = UUID.randomUUID().toString()
        val qUnit = when (fuelFamily.dimension) {
            Dimension.VOLUME -> volumeUnit
            Dimension.MASS -> QuantityUnit.KG
            Dimension.GAS_VOLUME -> QuantityUnit.M3
            Dimension.ENERGY -> QuantityUnit.KWH
        }
        val econUnit = if (fuelFamily.dimension == Dimension.VOLUME) volumeEconomyUnit else EconomyUnit.defaultFor(fuelFamily.dimension)

        db.withTransaction {
            val order = vehicleDao.getAll().size
            vehicleDao.upsert(
                VehicleEntity(
                    id = vehicleId,
                    name = name.trim(),
                    kind = kind,
                    make = make?.trim()?.ifEmpty { null },
                    model = model?.trim()?.ifEmpty { null },
                    modelYear = modelYear,
                    vin = vin?.trim()?.ifEmpty { null },
                    plate = plate?.trim()?.ifEmpty { null },
                    insuranceRef = insuranceRef?.trim()?.ifEmpty { null },
                    description = description?.trim()?.ifEmpty { null },
                    currency = currency.uppercase(),
                    distanceUnit = distanceUnit.name,
                    timezone = timezone,
                    sortOrder = order,
                    purchasePriceDecimal = purchasePrice?.plain(),
                    purchaseDate = purchaseDate?.trim()?.ifEmpty { null },
                    resaleValueDecimal = resaleValue?.plain(),
                    createdMs = now,
                    updatedMs = now,
                )
            )
            vehicleDao.upsertTank(
                TankEntity(
                    id = tankId,
                    vehicleId = vehicleId,
                    slot = 1,
                    name = "Main Tank",
                    fuelFamily = fuelFamily.name,
                    dimension = fuelFamily.dimension.name,
                    canonicalUnit = qUnit.canonicalCode,
                    displayUnit = qUnit.name,
                    economyUnit = econUnit.name,
                    capacityDecimal = tankCapacity?.plain(),
                    reserveDecimal = tankReserve?.plain(),
                    active = 1,
                )
            )
            odoDao.upsertSegment(
                OdoSegmentEntity(
                    id = segId,
                    vehicleId = vehicleId,
                    startMs = now,
                    rawStartM = 0L,
                    offsetM = 0L,
                    reason = "INITIAL",
                    createdMs = now,
                )
            )
            if (initialOdoRaw != null && initialOdoRaw.signum() >= 0) {
                val rawM = distanceUnit.toMetres(initialOdoRaw)
                val localIso = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.of(timezone))
                    .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                odoDao.upsertObservation(
                    OdoObservationEntity(
                        id = UUID.randomUUID().toString(),
                        vehicleId = vehicleId,
                        segmentId = segId,
                        eventMs = now,
                        localDatetime = localIso,
                        zone = timezone,
                        timePrecision = "SECOND",
                        sourceOrdinal = 0,
                        rawDecimal = initialOdoRaw.plain(),
                        rawUnit = distanceUnit.name,
                        rawM = rawM,
                        logicalM = rawM,
                        origin = "MANUAL",
                        valid = 1,
                        note = "Initial odometer",
                    )
                )
            }
        }
        return DomainResult.Ok(vehicleId)
    }

    suspend fun previewDeleteVehicle(vehicleId: String): DeletePreview = DeletePreview(
        fuelCount = fuelDao.getByVehicle(vehicleId).size,
        costCount = costDao.getByVehicle(vehicleId).size,
        reminderCount = reminderDao.getAll().count { it.vehicleId == vehicleId },
        tripCount = tripDao.getByVehicle(vehicleId).size,
    )

    suspend fun deleteVehicleAndCleanupMedia(vehicleId: String) {
        val orphans = db.withTransaction {
            vehicleDao.deleteById(vehicleId)
            val dead = mediaDao.findUnreferencedMedia()
            dead.forEach { mediaDao.deleteMediaById(it.id) }
            dead
        }
        orphans.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
    }

    private suspend fun resolveAndUpsertOdometerInTx(
        vehicleId: String,
        existingOdoId: String?,
        localIso: String,
        eventMs: Long?,
        zone: String,
        precision: String,
        sourceOrdinal: Int,
        odoRaw: BigDecimal,
        odoUnit: DistanceUnit,
        origin: String,
        approveReset: Boolean,
        resetReason: String?,
        approveLargeJump: Boolean,
        now: Long,
    ): DomainResult<String> {
        if (odoRaw.signum() < 0) {
            return DomainResult.Err(DomainError.Validation("odometer", "NEGATIVE", "Odometer cannot be negative"))
        }
        val rawM = odoUnit.toMetres(odoRaw)
        val segments = odoDao.getSegments(vehicleId)
        val baseSeg = segments.firstOrNull() ?: OdoSegmentEntity(
            id = UUID.randomUUID().toString(),
            vehicleId = vehicleId,
            startMs = eventMs ?: now,
            rawStartM = 0L,
            offsetM = 0L,
            reason = "INITIAL",
            createdMs = now,
        ).also { odoDao.upsertSegment(it) }

        val effectiveSegments = if (segments.isEmpty()) listOf(baseSeg) else segments
        val segDefs = effectiveSegments.map {
            val startLocal = it.startMs?.let { ms ->
                runCatching { LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.of(zone)).toString() }.getOrNull()
            } ?: ""
            OdoSegmentDef(it.id, startLocal, it.offsetM)
        }
        val matchedSeg = segDefs.filter { it.startLocal <= localIso }.maxByOrNull { it.startLocal }
        var chosenSegId = matchedSeg?.id ?: baseSeg.id
        var logicalM = rawM + (matchedSeg?.offsetM ?: 0L)

        val obsStream = odoDao.getValidObservations(vehicleId).map {
            OdoPoint(it.id, it.localDatetime, it.sourceOrdinal, it.logicalM)
        }
        val check = Odometer.check(obsStream, localIso, sourceOrdinal, logicalM, excludeId = existingOdoId)
        if (check is Odometer.Check.LowerThanPrevious) {
            if (!approveReset) {
                return DomainResult.Err(
                    DomainError.Validation(
                        "odometer",
                        "LOWER_THAN_PREVIOUS",
                        "This is lower than your last reading of ${wholeUnits(check.previous.logicalM, odoUnit)}. Go back and correct it, or continue if the odometer was replaced or reset."
                    )
                )
            }
            val newOffset = check.previous.logicalM - rawM
            val resetSeg = OdoSegmentEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                startMs = eventMs ?: now,
                rawStartM = rawM,
                offsetM = newOffset,
                reason = resetReason?.ifBlank { null } ?: "OWNER_RESET",
                createdMs = now,
            )
            odoDao.upsertSegment(resetSeg)
            chosenSegId = resetSeg.id
            logicalM = rawM + newOffset
        } else if (check is Odometer.Check.HigherThanNext) {
            return DomainResult.Err(
                DomainError.Validation(
                    "odometer",
                    "HIGHER_THAN_NEXT",
                    "A later entry already has ${wholeUnits(check.next.logicalM, odoUnit)}. Check the reading and the date."
                )
            )
        }

        if (!approveLargeJump) {
            val jump = Odometer.checkJump(obsStream, localIso, sourceOrdinal, logicalM, excludeId = existingOdoId)
            if (jump != null) {
                return DomainResult.Err(
                    DomainError.Validation(
                        "odometer",
                        "IMPLAUSIBLE_JUMP",
                        "That is ${wholeUnits(jump.deltaM, odoUnit)} more than your reading on ${jump.previous.localDateTime.take(10)} (${wholeUnits(jump.previous.logicalM, odoUnit)}). Is it right?"
                    )
                )
            }
        }

        val odoId = existingOdoId ?: UUID.randomUUID().toString()
        odoDao.upsertObservation(
            OdoObservationEntity(
                id = odoId,
                vehicleId = vehicleId,
                segmentId = chosenSegId,
                eventMs = eventMs,
                localDatetime = localIso,
                zone = zone,
                timePrecision = precision,
                sourceOrdinal = sourceOrdinal,
                rawDecimal = odoRaw.plain(),
                rawUnit = odoUnit.name,
                rawM = rawM,
                logicalM = logicalM,
                origin = origin,
                valid = 1,
            )
        )
        schedulePendingDistanceRemindersInTx(vehicleId, logicalM, now)
        return DomainResult.Ok(odoId)
    }

    private suspend fun schedulePendingDistanceRemindersInTx(vehicleId: String, logicalOdoM: Long, now: Long) {
        val pending = reminderDao.getActiveReminders().filter {
            it.vehicleId == vehicleId && it.repeatDistanceM != null && it.dueOdoM == null
        }
        for (r in pending) {
            reminderDao.upsert(
                r.copy(
                    anchorOdoM = logicalOdoM,
                    dueOdoM = logicalOdoM + r.repeatDistanceM!!,
                    updatedMs = now,
                )
            )
        }
    }

    suspend fun saveFuelEntry(cmd: SaveFuelCommand): DomainResult<String> {
        if (cmd.odoRaw.signum() < 0) return DomainResult.Err(DomainError.Validation("odometer", "NEGATIVE", "Odometer cannot be negative"))
        if (cmd.quantity.signum() <= 0) return DomainResult.Err(DomainError.Validation("quantity", "MUST_BE_POSITIVE", "Fuel quantity must be positive"))
        if (cmd.unitPrice != null && cmd.unitPrice.signum() < 0) return DomainResult.Err(DomainError.Validation("unitPrice", "NEGATIVE", "Unit price cannot be negative"))
        if (cmd.paid != null && cmd.paid.signum() < 0) return DomainResult.Err(DomainError.Validation("paid", "NEGATIVE", "Paid amount cannot be negative"))
        if (cmd.gross != null && cmd.gross.signum() < 0) return DomainResult.Err(DomainError.Validation("gross", "NEGATIVE", "Gross amount cannot be negative"))
        if (cmd.discount != null && cmd.discount.signum() < 0) return DomainResult.Err(DomainError.Validation("discount", "NEGATIVE", "Discount cannot be negative"))
        if (cmd.discountInput != null && cmd.discountInput.signum() < 0) return DomainResult.Err(DomainError.Validation("discount", "NEGATIVE", "Discount cannot be negative"))
        if (cmd.beforeLevel != null && cmd.beforeLevel.signum() < 0) return DomainResult.Err(DomainError.Validation("beforeLevel", "NEGATIVE", "Tank level cannot be negative"))
        if (cmd.afterLevel != null && cmd.afterLevel.signum() < 0) return DomainResult.Err(DomainError.Validation("afterLevel", "NEGATIVE", "Tank level cannot be negative"))
        if (cmd.excludedDistanceM < 0) return DomainResult.Err(DomainError.Validation("excluded", "NEGATIVE"))
        if ((cmd.latitude == null) != (cmd.longitude == null)) return DomainResult.Err(DomainError.Validation("location", "INCOMPLETE_COORDS"))
        if (cmd.latitude != null && (cmd.latitude !in -90.0..90.0 || cmd.longitude!! !in -180.0..180.0)) {
            return DomainResult.Err(DomainError.Validation("location", "OUT_OF_RANGE"))
        }

        val now = clockMillis()
        val localIso = cmd.localDateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        val eventMs = runCatching { cmd.localDateTime.atZone(ZoneId.of(cmd.zone)).toInstant().toEpochMilli() }.getOrNull()

        return db.withTransaction {
            val tank = vehicleDao.getTanks(cmd.vehicleId).firstOrNull { it.id == cmd.tankId }
                ?: return@withTransaction DomainResult.Err(DomainError.Validation("tank", "NOT_FOUND"))
            val existing = cmd.id?.let { fuelDao.getById(it) }
            val odoId = when (
                val odoRes = resolveAndUpsertOdometerInTx(
                    vehicleId = cmd.vehicleId,
                    existingOdoId = existing?.odoId,
                    localIso = localIso,
                    eventMs = eventMs,
                    zone = cmd.zone,
                    precision = cmd.precision,
                    sourceOrdinal = existing?.sourceOrdinal ?: 0,
                    odoRaw = cmd.odoRaw,
                    odoUnit = cmd.odoUnit,
                    origin = "FUEL",
                    approveReset = cmd.approveOdometerReset,
                    resetReason = cmd.resetReason,
                    approveLargeJump = cmd.approveLargeOdometerJump,
                    now = now,
                )
            ) {
                is DomainResult.Err -> return@withTransaction odoRes
                is DomainResult.Ok -> odoRes.value
            }

            val canonicalQ = cmd.quantityUnit.canonical(cmd.quantity)
            val canonicalPricePerUnit = cmd.unitPrice?.let { cmd.quantityUnit.pricePerCanonical(it) }
            val entryId = existing?.id ?: UUID.randomUUID().toString()
            fuelDao.upsert(
                FuelEntryEntity(
                    id = entryId,
                    vehicleId = cmd.vehicleId,
                    tankId = cmd.tankId,
                    odoId = odoId,
                    eventMs = eventMs,
                    localDatetime = localIso,
                    zone = cmd.zone,
                    timePrecision = cmd.precision,
                    sourceOrdinal = existing?.sourceOrdinal ?: 0,
                    fuelType = cmd.fuelType.name,
                    quantityDecimal = canonicalQ.plain(),
                    quantityUnit = cmd.quantityUnit.canonicalCode,
                    originalQuantity = cmd.quantity.plain(),
                    originalUnit = cmd.quantityUnit.name,
                    unitPriceDecimal = canonicalPricePerUnit?.plain(),
                    paidDecimal = cmd.paid?.plain(),
                    grossDecimal = cmd.gross?.plain(),
                    discountDecimal = cmd.discount?.plain(),
                    discountKind = cmd.discountKind,
                    discountInputDecimal = cmd.discountInput?.plain(),
                    currency = cmd.currency,
                    priceQuality = cmd.priceQuality,
                    fillKind = cmd.fillKind.name,
                    missedPrevious = if (cmd.missedPrevious) 1 else 0,
                    excludedDistanceM = cmd.excludedDistanceM,
                    beforeLevelDecimal = cmd.beforeLevel?.let { cmd.quantityUnit.canonical(it).plain() },
                    afterLevelDecimal = cmd.afterLevel?.let { cmd.quantityUnit.canonical(it).plain() },
                    capacityAtEventDecimal = tank.capacityDecimal,
                    stationId = cmd.stationId,
                    stationLabel = cmd.stationLabel?.trim()?.ifEmpty { null },
                    city = cmd.city?.trim()?.ifEmpty { null },
                    latitude = cmd.latitude,
                    longitude = cmd.longitude,
                    weatherId = cmd.weatherId,
                    notes = cmd.notes?.ifBlank { null },
                    createdMs = existing?.createdMs ?: now,
                    updatedMs = now,
                )
            )
            rebuildConsumptionSegmentsInTx(cmd.vehicleId, tank)
            if (existing != null && existing.tankId != cmd.tankId) {
                vehicleDao.getTanks(cmd.vehicleId)
                    .firstOrNull { it.id == existing.tankId }
                    ?.let { oldTank -> rebuildConsumptionSegmentsInTx(cmd.vehicleId, oldTank) }
            }
            DomainResult.Ok(entryId)
        }
    }

    suspend fun deleteFuelEntry(fuelId: String) {
        val orphans = db.withTransaction {
            val entry = fuelDao.getById(fuelId) ?: return@withTransaction emptyList()
            val tank = vehicleDao.getTanks(entry.vehicleId).firstOrNull { it.id == entry.tankId }
            importDao.markTombstoneByTargetId(fuelId)
            fuelDao.deleteById(fuelId)
            odoDao.deleteObservation(entry.odoId)
            if (tank != null) rebuildConsumptionSegmentsInTx(entry.vehicleId, tank)
            val dead = mediaDao.findUnreferencedMedia()
            dead.forEach { mediaDao.deleteMediaById(it.id) }
            dead
        }
        orphans.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
    }

    suspend fun updateTank(
        existing: TankEntity,
        name: String,
        displayUnit: QuantityUnit,
        economyUnit: EconomyUnit,
        capacity: BigDecimal?,
        reserve: BigDecimal?,
    ) {
        db.withTransaction {
            val newCap = capacity?.plain()
            val updated = existing.copy(
                name = name.trim(),
                displayUnit = displayUnit.name,
                economyUnit = economyUnit.name,
                capacityDecimal = newCap,
                reserveDecimal = reserve?.plain(),
            )
            vehicleDao.upsertTank(updated)
            if (newCap != existing.capacityDecimal) {
                val fills = fuelDao.getByTankAsc(existing.vehicleId, existing.id)
                for (f in fills) {
                    if (f.capacityAtEventDecimal == existing.capacityDecimal || f.capacityAtEventDecimal == null) {
                        fuelDao.upsert(f.copy(capacityAtEventDecimal = newCap))
                    }
                }
            }
            rebuildConsumptionSegmentsInTx(existing.vehicleId, updated)
        }
    }

    suspend fun rebuildConsumptionSegments(vehicleId: String) {
        db.withTransaction {
            for (tank in vehicleDao.getTanks(vehicleId)) {
                rebuildConsumptionSegmentsInTx(vehicleId, tank)
            }
        }
    }

    private suspend fun rebuildConsumptionSegmentsInTx(vehicleId: String, tank: TankEntity) {
        val entries = fuelDao.getByTankAsc(vehicleId, tank.id)
        val odoMap = odoDao.getValidObservations(vehicleId).associateBy { it.id }
        val inputs = entries.mapNotNull { e ->
            val odo = odoMap[e.odoId] ?: return@mapNotNull null
            val qty = e.quantityDecimal.toDecimalOrNull() ?: return@mapNotNull null
            FillInput(
                id = e.id,
                localDateTime = e.localDatetime,
                ordinal = e.sourceOrdinal,
                logicalOdoM = odo.logicalM,
                quantity = qty,
                kind = runCatching { FillKind.valueOf(e.fillKind) }.getOrDefault(FillKind.UNKNOWN),
                missedPrevious = e.missedPrevious == 1,
                excludedDistanceM = e.excludedDistanceM,
                beforeLevel = e.beforeLevelDecimal?.toDecimalOrNull(),
                afterLevel = e.afterLevelDecimal?.toDecimalOrNull(),
                capacity = (e.capacityAtEventDecimal ?: tank.capacityDecimal)?.toDecimalOrNull(),
                paid = e.paidDecimal?.toDecimalOrNull(),
                currency = e.currency,
            )
        }
        val computed = ConsumptionEngine.calculate(inputs)
        val now = clockMillis()
        val rebuilt = computed.map { seg ->
            ConsumptionSegmentEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                tankId = tank.id,
                startFuelId = seg.startId,
                endFuelId = seg.endId,
                distanceM = seg.distanceM,
                consumedDecimal = seg.consumed?.plain(),
                canonicalUnit = tank.canonicalUnit,
                costEstimateDecimal = seg.costEstimate?.plain(),
                currency = seg.currency,
                quality = seg.quality.name,
                reason = seg.reason,
                priceModel = seg.priceModel,
                algorithmVersion = ConsumptionEngine.ALGORITHM_VERSION,
                generatedMs = now,
            )
        }
        // A new fill usually only adds one interval at the end. Everything after the first difference is
        // rewritten, so the rows stay in date order, which the latest economy figure relies on.
        val stored = fuelDao.getSegmentsForTank(vehicleId, tank.id)
        val unchanged = stored.zip(rebuilt).takeWhile { (old, new) -> old.copy(id = new.id, generatedMs = new.generatedMs) == new }.size
        fuelDao.deleteSegments(stored.drop(unchanged))
        fuelDao.insertSegments(rebuilt.drop(unchanged))
    }

    suspend fun saveCostEntry(cmd: SaveCostCommand): DomainResult<String> {
        if (cmd.title.isBlank()) return DomainResult.Err(DomainError.Validation("title", "REQUIRED"))
        if (cmd.amount != null && cmd.amount.signum() < 0) {
            return DomainResult.Err(DomainError.Validation("amount", "NEGATIVE", "Amount cannot be negative"))
        }
        if (cmd.odoRaw != null && cmd.odoRaw.signum() < 0) {
            return DomainResult.Err(DomainError.Validation("odometer", "NEGATIVE", "Odometer cannot be negative"))
        }
        val now = clockMillis()
        val localIso = cmd.localDateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        val eventMs = runCatching { cmd.localDateTime.atZone(ZoneId.of(cmd.zone)).toInstant().toEpochMilli() }.getOrNull()
        val entryId = cmd.id ?: UUID.randomUUID().toString()

        val err = db.withTransaction {
            val existing = cmd.id?.let { costDao.getById(it) }
            var odoId = existing?.odoId
            if (cmd.odoRaw != null) {
                when (
                    val odoRes = resolveAndUpsertOdometerInTx(
                        vehicleId = cmd.vehicleId,
                        existingOdoId = odoId,
                        localIso = localIso,
                        eventMs = eventMs,
                        zone = cmd.zone,
                        precision = cmd.precision,
                        sourceOrdinal = existing?.sourceOrdinal ?: 0,
                        odoRaw = cmd.odoRaw,
                        odoUnit = cmd.odoUnit,
                        origin = "COST",
                        approveReset = cmd.approveOdometerReset,
                        resetReason = cmd.resetReason,
                        approveLargeJump = cmd.approveLargeOdometerJump,
                        now = now,
                    )
                ) {
                    is DomainResult.Err -> return@withTransaction odoRes.error
                    is DomainResult.Ok -> odoId = odoRes.value
                }
            } else if (odoId != null) {
                odoDao.deleteObservation(odoId!!)
                odoId = null
            }

            costDao.upsert(
                CostEntryEntity(
                    id = entryId,
                    vehicleId = cmd.vehicleId,
                    categoryId = cmd.categoryId,
                    odoId = odoId,
                    title = cmd.title.trim(),
                    eventMs = eventMs,
                    localDatetime = localIso,
                    zone = cmd.zone,
                    timePrecision = cmd.precision,
                    sourceOrdinal = existing?.sourceOrdinal ?: 0,
                    amountDecimal = cmd.amount?.plain(),
                    currency = cmd.currency,
                    direction = cmd.direction.name,
                    status = cmd.status,
                    vendor = cmd.vendor?.trim()?.ifEmpty { null },
                    place = cmd.place?.trim()?.ifEmpty { null },
                    notes = cmd.notes?.ifBlank { null },
                    templateId = cmd.templateId ?: existing?.templateId,
                    occurrenceDate = cmd.occurrenceDate ?: existing?.occurrenceDate,
                    createdMs = existing?.createdMs ?: now,
                    updatedMs = now,
                )
            )
            null
        }
        return if (err != null) DomainResult.Err(err) else DomainResult.Ok(entryId)
    }

    suspend fun deleteCostEntry(costId: String) {
        val orphans = db.withTransaction {
            val c = costDao.getById(costId) ?: return@withTransaction emptyList()
            val tplId = c.templateId
            val occDateStr = c.occurrenceDate
            if (tplId != null && occDateStr != null) {
                val tpl = costDao.getTemplateById(tplId)
                val occDate = runCatching { LocalDate.parse(occDateStr) }.getOrNull()
                val anchor = tpl?.let { runCatching { LocalDate.parse(it.anchorDate) }.getOrNull() }
                if (tpl != null && occDate != null && anchor != null) {
                    val curNext = tpl.nextDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    if (curNext == null || !curNext.isAfter(occDate)) {
                        val next = Recurrence.nextAfter(anchor, tpl.intervalMonths, tpl.intervalDays, occDate)
                        costDao.upsertTemplate(tpl.copy(nextDate = next?.toString(), updatedMs = clockMillis()))
                    }
                }
            }
            importDao.markTombstoneByTargetId(costId)
            costDao.deleteById(costId)
            c.odoId?.let { odoDao.deleteObservation(it) }
            val dead = mediaDao.findUnreferencedMedia()
            dead.forEach { mediaDao.deleteMediaById(it.id) }
            dead
        }
        orphans.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
    }

    suspend fun postTemplateOccurrence(template: CostTemplateEntity, occurrenceDate: LocalDate, asDraft: Boolean = false): String? {
        val dateStr = occurrenceDate.toString()
        return db.withTransaction {
            val now = clockMillis()
            val anchor = runCatching { LocalDate.parse(template.anchorDate) }.getOrNull() ?: occurrenceDate
            val next = Recurrence.nextAfter(anchor, template.intervalMonths, template.intervalDays, occurrenceDate)
            if (costDao.countTemplateOccurrence(template.id, dateStr) > 0) {
                val currentNext = template.nextDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (next != null && (currentNext == null || next.isAfter(currentNext))) {
                    costDao.upsertTemplate(template.copy(nextDate = next.toString(), updatedMs = now))
                }
                return@withTransaction null
            }
            val v = vehicleDao.getById(template.vehicleId) ?: return@withTransaction null
            val id = UUID.randomUUID().toString()
            costDao.upsert(
                CostEntryEntity(
                    id = id,
                    vehicleId = template.vehicleId,
                    categoryId = template.categoryId,
                    title = template.title,
                    eventMs = now,
                    localDatetime = "${dateStr}T09:00:00",
                    zone = v.timezone,
                    timePrecision = "DATE",
                    amountDecimal = template.amountDecimal,
                    currency = template.currency,
                    direction = template.direction,
                    status = if (asDraft) "DRAFT" else "ACTUAL",
                    notes = template.notes,
                    templateId = template.id,
                    occurrenceDate = dateStr,
                    createdMs = now,
                    updatedMs = now,
                )
            )
            costDao.upsertTemplate(template.copy(nextDate = next?.toString(), updatedMs = now))
            id
        }
    }

    suspend fun postDueRecurringCosts(today: LocalDate, maxPerTemplate: Int = 24): Int {
        val templates = costDao.getAllTemplates().filter { it.status == "ACTIVE" }
        var postedCount = 0
        for (initial in templates) {
            val anchor = runCatching { LocalDate.parse(initial.anchorDate) }.getOrNull() ?: continue
            var current = initial
            var iterations = 0
            while (iterations < maxPerTemplate) {
                val next = current.nextDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: anchor
                if (next.isAfter(today)) break
                val postedId = postTemplateOccurrence(current, next, asDraft = (current.autoPost == 0))
                if (postedId != null) postedCount++
                iterations++
                val refreshed = costDao.getTemplateById(current.id) ?: break
                val refreshedNext = refreshed.nextDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (refreshedNext == null || !refreshedNext.isAfter(next)) break
                current = refreshed
            }
        }
        return postedCount
    }

    suspend fun completeReminder(
        reminderId: String,
        completedDate: LocalDate,
        completedOdoM: Long?,
        createCostDraft: Boolean = false,
        actualCost: SaveCostCommand? = null,
    ): DomainResult<String?> {
        val now = clockMillis()
        return db.withTransaction {
            val r = reminderDao.getById(reminderId) ?: return@withTransaction DomainResult.Err(DomainError.Validation("reminder", "NOT_FOUND"))
            val nextOcc = r.occurrence + 1
            if (reminderDao.getCompletion(r.id, nextOcc) != null) {
                return@withTransaction DomainResult.Err(DomainError.Conflict("completion", "Occurrence already completed"))
            }
            val spec = ReminderSpec(
                dueDate = r.dueDate?.let(LocalDate::parse),
                dueOdoM = r.dueOdoM,
                warningDays = r.warningDays,
                warningDistanceM = r.warningDistanceM,
                anchorDate = r.anchorDate?.let(LocalDate::parse),
                anchorOdoM = r.anchorOdoM,
                repeatMonths = r.repeatMonths,
                repeatDistanceM = r.repeatDistanceM,
            )
            val next = Reminders.next(spec, completedDate, completedOdoM)

            if (actualCost != null && (createCostDraft || actualCost.vehicleId != r.vehicleId)) {
                return@withTransaction DomainResult.Err(DomainError.Validation("cost", "INVALID_SERVICE_COST"))
            }
            var costId: String? = null
            if (actualCost != null) {
                when (val saved = saveCostEntry(actualCost.copy(id = null, status = "ACTUAL"))) {
                    is DomainResult.Err -> return@withTransaction saved
                    is DomainResult.Ok -> costId = saved.value
                }
            }
            if (createCostDraft) {
                val srcCost = r.sourceCostId?.let { costDao.getById(it) }
                val v = vehicleDao.getById(r.vehicleId)
                val catId = r.categoryId ?: srcCost?.categoryId ?: "cat_service"
                costId = UUID.randomUUID().toString()
                costDao.upsert(
                    CostEntryEntity(
                        id = costId!!,
                        vehicleId = r.vehicleId,
                        categoryId = catId,
                        title = srcCost?.title ?: r.title,
                        eventMs = now,
                        localDatetime = "${completedDate}T09:00:00",
                        zone = v?.timezone ?: "Asia/Dhaka",
                        timePrecision = "DATE",
                        amountDecimal = srcCost?.amountDecimal,
                        currency = srcCost?.currency ?: v?.currency ?: "BDT",
                        direction = srcCost?.direction ?: "EXPENSE",
                        status = "DRAFT",
                        notes = r.note,
                        createdMs = now,
                        updatedMs = now,
                    )
                )
            }

            val prevAnchorMeta = buildString {
                append("prevAnchorDate=").append(r.anchorDate.orEmpty())
                append("|prevAnchorOdoM=").append(r.anchorOdoM?.toString().orEmpty())
            }
            reminderDao.insertCompletion(
                ReminderCompletionEntity(
                    id = UUID.randomUUID().toString(),
                    reminderId = r.id,
                    occurrence = nextOcc,
                    completedDate = completedDate.toString(),
                    completedOdoM = completedOdoM,
                    previousDueDate = r.dueDate,
                    previousDueOdoM = r.dueOdoM,
                    nextDueDate = next?.dueDate?.toString(),
                    nextDueOdoM = next?.dueOdoM,
                    linkedCostId = costId,
                    notes = prevAnchorMeta,
                    createdMs = now,
                )
            )
            reminderDao.upsert(
                r.copy(
                    status = if (next != null) "ACTIVE" else "COMPLETED",
                    dueDate = if (next != null) next.dueDate?.toString() else r.dueDate,
                    dueOdoM = if (next != null) next.dueOdoM else r.dueOdoM,
                    anchorDate = next?.anchorDate?.toString() ?: r.anchorDate,
                    anchorOdoM = if (next != null) next.anchorOdoM else r.anchorOdoM,
                    occurrence = nextOcc,
                    updatedMs = now,
                )
            )
            DomainResult.Ok(costId)
        }
    }

    suspend fun lastReminderCompletion(reminderId: String): ReminderCompletionEntity? {
        val r = reminderDao.getById(reminderId) ?: return null
        return reminderDao.getCompletion(reminderId, r.occurrence)
    }

    suspend fun undoLastReminderCompletion(reminderId: String, deleteLinkedCost: Boolean = false): Boolean {
        val orphans = db.withTransaction {
            val r = reminderDao.getById(reminderId) ?: return@withTransaction null
            val comp = reminderDao.getCompletion(reminderId, r.occurrence) ?: return@withTransaction null
            val prevOcc = (r.occurrence - 1).coerceAtLeast(0)
            val prevComp = if (prevOcc > 0) reminderDao.getCompletion(reminderId, prevOcc) else null
            val restoredAnchor: Pair<String?, Long?> = comp.notes
                ?.takeIf { it.startsWith("prevAnchorDate=") }
                ?.let { raw ->
                    val parts = raw.split("|").associate { kv ->
                        val eq = kv.indexOf('=')
                        if (eq >= 0) kv.substring(0, eq) to kv.substring(eq + 1) else kv to ""
                    }
                    val d = parts["prevAnchorDate"]?.ifEmpty { null }
                    val o = parts["prevAnchorOdoM"]?.ifEmpty { null }?.toLongOrNull()
                    d to o
                }
                ?: (prevComp?.completedDate to prevComp?.completedOdoM)
            reminderDao.deleteCompletion(comp.id)
            var deadMedia: List<MediaEntity> = emptyList()
            if (deleteLinkedCost && comp.linkedCostId != null) {
                val linked = costDao.getById(comp.linkedCostId)
                if (linked != null) {
                    importDao.markTombstoneByTargetId(linked.id)
                    costDao.deleteById(linked.id)
                    linked.odoId?.let { odoDao.deleteObservation(it) }
                    deadMedia = mediaDao.findUnreferencedMedia()
                    deadMedia.forEach { mediaDao.deleteMediaById(it.id) }
                }
            }
            reminderDao.upsert(
                r.copy(
                    status = "ACTIVE",
                    dueDate = comp.previousDueDate,
                    dueOdoM = comp.previousDueOdoM,
                    anchorDate = restoredAnchor.first,
                    anchorOdoM = restoredAnchor.second,
                    occurrence = prevOcc,
                    updatedMs = clockMillis(),
                )
            )
            deadMedia
        } ?: return false
        orphans.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
        return true
    }

    suspend fun latestValidOdoM(vehicleId: String): Long? {
        val list = odoDao.getValidObservations(vehicleId).map {
            OdoPoint(it.id, it.localDatetime, it.sourceOrdinal, it.logicalM)
        }
        return Odometer.latest(list)?.logicalM
    }

    suspend fun approveTripOdometerProposal(tripId: String): DomainResult<Long> {
        return db.withTransaction {
            val trip = tripDao.getById(tripId) ?: return@withTransaction DomainResult.Err(DomainError.Validation("trip", "NOT_FOUND"))
            if (trip.odoId != null) return@withTransaction DomainResult.Err(DomainError.Conflict("trip", "Trip already updated odometer"))
            val dist = trip.distanceM ?: return@withTransaction DomainResult.Err(DomainError.Validation("distance", "UNKNOWN"))
            val v = vehicleDao.getById(trip.vehicleId) ?: return@withTransaction DomainResult.Err(DomainError.Validation("vehicle", "NOT_FOUND"))
            val tripTime = trip.endLocal ?: trip.startLocal
            val validObs = odoDao.getValidObservations(trip.vehicleId)
            val points = validObs.map { OdoPoint(it.id, it.localDatetime, it.sourceOrdinal, it.logicalM) }
            val prior = points.filter { it.localDateTime <= tripTime }
                .maxWithOrNull(compareBy({ it.localDateTime }, { it.ordinal }))
            val baseLogical = prior?.logicalM ?: 0L
            val newLogical = baseLogical + dist
            when (val check = Odometer.check(points, tripTime, 0, newLogical)) {
                is Odometer.Check.HigherThanNext -> {
                    val du = runCatching { DistanceUnit.valueOf(v.distanceUnit) }.getOrDefault(DistanceUnit.KM)
                    val propDisp = du.fromMetres(newLogical).setScale(1, java.math.RoundingMode.HALF_EVEN).plain()
                    val nextDisp = du.fromMetres(check.next.logicalM).setScale(1, java.math.RoundingMode.HALF_EVEN).plain()
                    return@withTransaction DomainResult.Err(
                        DomainError.Validation(
                            "odometer",
                            "HIGHER_THAN_NEXT",
                            "Applying this trip ($propDisp ${du.label}) exceeds a later reading ($nextDisp ${du.label} on ${check.next.localDateTime.take(10)})."
                        )
                    )
                }
                is Odometer.Check.LowerThanPrevious -> {
                    return@withTransaction DomainResult.Err(
                        DomainError.Validation("odometer", "LOWER_THAN_PREVIOUS", "Applying this trip conflicts with an earlier odometer reading.")
                    )
                }
                Odometer.Check.Ok -> Unit
            }
            val segments = odoDao.getSegments(trip.vehicleId)
            val baseSeg = segments.firstOrNull() ?: OdoSegmentEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = trip.vehicleId,
                startMs = trip.endMs ?: clockMillis(),
                rawStartM = 0L,
                offsetM = 0L,
                reason = "INITIAL",
                createdMs = clockMillis(),
            ).also { odoDao.upsertSegment(it) }
            val segDefs = (if (segments.isEmpty()) listOf(baseSeg) else segments).map {
                val startLocal = it.startMs?.let { ms ->
                    runCatching { LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.of(trip.zone)).toString() }.getOrNull()
                } ?: ""
                OdoSegmentDef(it.id, startLocal, it.offsetM)
            }
            val matchedSeg = segDefs.filter { it.startLocal <= tripTime }.maxByOrNull { it.startLocal }
            val chosenSegId = matchedSeg?.id ?: baseSeg.id
            val chosenOffset = matchedSeg?.offsetM ?: baseSeg.offsetM
            val odoId = UUID.randomUUID().toString()
            val du = runCatching { DistanceUnit.valueOf(v.distanceUnit) }.getOrDefault(DistanceUnit.KM)
            val rawM = (newLogical - chosenOffset).coerceAtLeast(0L)
            odoDao.upsertObservation(
                OdoObservationEntity(
                    id = odoId,
                    vehicleId = trip.vehicleId,
                    segmentId = chosenSegId,
                    eventMs = trip.endMs,
                    localDatetime = tripTime,
                    zone = trip.zone,
                    timePrecision = "SECOND",
                    sourceOrdinal = 0,
                    rawDecimal = du.fromMetres(rawM).plain(),
                    rawUnit = du.name,
                    rawM = rawM,
                    logicalM = newLogical,
                    origin = "TRIP",
                    valid = 1,
                    note = "Approved from trip ${trip.startLabel ?: trip.startLocal}",
                )
            )
            val now = clockMillis()
            tripDao.upsert(trip.copy(odoId = odoId, updatedMs = now))
            schedulePendingDistanceRemindersInTx(trip.vehicleId, newLogical, now)
            DomainResult.Ok(newLogical)
        }
    }

    suspend fun deleteTrip(tripId: String) {
        db.withTransaction {
            val trip = tripDao.getById(tripId) ?: return@withTransaction
            importDao.markTombstoneByTargetId(tripId)
            tripDao.deleteById(tripId)
            trip.odoId?.let { odoDao.deleteObservation(it) }
        }
    }

    suspend fun deleteStation(stationId: String) {
        db.withTransaction {
            val st = stationDao.getById(stationId) ?: return@withTransaction
            fuelDao.backfillStationLabel(stationId, st.name)
            stationDao.deleteById(stationId)
        }
    }

    suspend fun attachMediaBytesToVehicle(
        vehicleId: String,
        bytes: ByteArray,
        mimeType: String,
        originalFilename: String?,
        role: String,
        caption: String?,
    ): AttachmentEntity = db.withTransaction {
        val sha = SafeZip.sha256(bytes)
        val existing = mediaDao.findBySha256(sha)?.takeIf { mediaStore.resolveFile(it.relativePath).exists() }
        val media = existing ?: mediaStore.writeMediaBytes(
            bytes = bytes,
            mimeType = mimeType,
            originalFilename = originalFilename,
            note = caption ?: role,
            nowMs = clockMillis(),
        ).also { mediaDao.upsertMedia(it) }
        val att = AttachmentEntity(
            id = UUID.randomUUID().toString(),
            mediaId = media.id,
            vehicleId = vehicleId,
            role = role,
            caption = caption?.trim()?.ifEmpty { null },
        )
        mediaDao.upsertAttachment(att)
        att
    }

    suspend fun attachMediaToVehicle(
        context: Context,
        vehicleId: String,
        uri: Uri,
        role: String,
        caption: String?,
    ): AttachmentEntity? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val name = uri.lastPathSegment?.substringAfterLast('/')
        return attachMediaBytesToVehicle(vehicleId, bytes, mime, name, role, caption)
    }

    suspend fun deleteAttachmentAndCleanupMedia(attachmentId: String) {
        val orphans = db.withTransaction {
            mediaDao.deleteAttachment(attachmentId)
            val dead = mediaDao.findUnreferencedMedia()
            dead.forEach { mediaDao.deleteMediaById(it.id) }
            dead
        }
        orphans.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
    }

    suspend fun replaceVehicleHeroPhoto(
        vehicleId: String,
        bytes: ByteArray,
        mimeType: String,
        originalFilename: String?,
    ): AttachmentEntity {
        val sha = SafeZip.sha256(bytes)
        val (att, orphans) = db.withTransaction {
            val existing = mediaDao.findBySha256(sha)?.takeIf { mediaStore.resolveFile(it.relativePath).exists() }
            val media = existing ?: mediaStore.writeMediaBytes(
                bytes = bytes,
                mimeType = mimeType,
                originalFilename = originalFilename,
                note = ROLE_HERO_PHOTO,
                nowMs = clockMillis(),
            ).also { mediaDao.upsertMedia(it) }

            val oldHeroAtts = mediaDao.getForVehicle(vehicleId).filter { it.role == ROLE_HERO_PHOTO }
            oldHeroAtts.forEach { mediaDao.deleteAttachment(it.id) }

            val newAtt = AttachmentEntity(
                id = UUID.randomUUID().toString(),
                mediaId = media.id,
                vehicleId = vehicleId,
                role = ROLE_HERO_PHOTO,
                caption = "Vehicle photo",
            )
            mediaDao.upsertAttachment(newAtt)

            val dead = mediaDao.findUnreferencedMedia()
            dead.forEach { mediaDao.deleteMediaById(it.id) }
            newAtt to dead
        }
        orphans.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
        return att
    }

    suspend fun removeVehicleHeroPhoto(vehicleId: String) {
        val orphans = db.withTransaction {
            val oldHeroAtts = mediaDao.getForVehicle(vehicleId).filter { it.role == ROLE_HERO_PHOTO }
            oldHeroAtts.forEach { mediaDao.deleteAttachment(it.id) }
            val dead = mediaDao.findUnreferencedMedia()
            dead.forEach { mediaDao.deleteMediaById(it.id) }
            dead
        }
        orphans.forEach { mediaStore.deleteFileIfExists(it.relativePath) }
    }

    companion object {
        const val ROLE_HERO_PHOTO = "HERO_PHOTO"
    }

    private fun wholeUnits(metres: Long, unit: DistanceUnit): String =
        "${unit.fromMetres(metres).setScale(0, RoundingMode.HALF_EVEN).plain()} ${unit.label}"

    suspend fun wipeAllData() {
        db.withTransaction {
            db.clearAllTables()
            VehicleLedgerDatabase.ensurePartialIndexesAndSeeds(db.openHelper.writableDatabase)
        }
        mediaStore.mediaDir.listFiles()?.forEach { it.delete() }
        mediaStore.thumbDir.listFiles()?.forEach { it.delete() }
        mediaStore.stagingDir.listFiles()?.forEach { it.delete() }
    }
}
