package com.personal.vehicleledger.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationServices
import com.personal.vehicleledger.VehicleLedgerApp
import com.personal.vehicleledger.data.AppPreferences
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.RegionDefaults
import com.personal.vehicleledger.data.SaveCostCommand
import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.data.db.*
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.ImportPreview
import com.personal.vehicleledger.importexport.ReconciliationReport
import com.personal.vehicleledger.providers.CapabilityEntry
import com.personal.vehicleledger.providers.OcrScanResult
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.providers.ProviderHttp
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.providers.RouteAlternative
import com.personal.vehicleledger.providers.RouteOptions
import com.personal.vehicleledger.ui.vehicle.VehicleDraft
import com.personal.vehicleledger.widgets.DashboardWidget
import com.personal.vehicleledger.widgets.QuickTripWidget
import com.pvl.domain.*
import com.pvl.domain.fuelio.MappingOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class MainUiState(
    /** True until the first read from disk, so screens don't claim there are no vehicles yet. */
    val isLoading: Boolean = false,
    val prefs: AppPreferences = AppPreferences(),
    val vehicles: List<VehicleEntity> = emptyList(),
    val activeVehicle: VehicleEntity? = null,
    val tanks: List<TankEntity> = emptyList(),
    val fuels: List<FuelEntryEntity> = emptyList(),
    val segments: List<ConsumptionSegmentEntity> = emptyList(),
    val costs: List<CostEntryEntity> = emptyList(),
    val costCategories: List<CostCategoryEntity> = emptyList(),
    val templates: List<CostTemplateEntity> = emptyList(),
    val reminders: List<ReminderEntity> = emptyList(),
    val trips: List<TripEntity> = emptyList(),
    val tripCategories: List<TripCategoryEntity> = emptyList(),
    val activeSession: TrackingSessionEntity? = null,
    val stations: List<StationEntity> = emptyList(),
    val favorites: List<FavoriteStationEntity> = emptyList(),
    val stationPrices: List<StationPriceEntity> = emptyList(),
    val bluetoothBindings: List<BluetoothBindingEntity> = emptyList(),
    val odoObservations: List<OdoObservationEntity> = emptyList(),
    val latestOdoM: Long? = null,
    val activeHeroPhotoPath: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val container = (app as VehicleLedgerApp).container
    val appLock = AppLock()
    private val repo = container.repo
    private val db = container.db

    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _message.asSharedFlow()

    val prefsFlow: StateFlow<AppPreferences> = container.prefs.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    val workSchedulesFlow: StateFlow<List<WorkScheduleEntity>> = db.tripDao().observeWorkSchedules()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val vehiclesFlow: StateFlow<List<VehicleEntity>> = repo.observeVehicles()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activeVehicleFlow: StateFlow<VehicleEntity?> = combine(vehiclesFlow, prefsFlow, ::resolveActiveVehicle)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What doesn't depend on which vehicle is selected. */
    private data class Header(
        val prefs: AppPreferences,
        val vehicles: List<VehicleEntity>,
        val active: VehicleEntity?,
        val costCategories: List<CostCategoryEntity>,
        val tripCategories: List<TripCategoryEntity>,
    )

    /** The records of one vehicle, or none when [vehicleId] is null. */
    private data class VehicleRecords(val vehicleId: String?, val state: MainUiState)

    private val header: SharedFlow<Header> = combine(
        container.prefs.preferences,
        repo.observeVehicles(),
        repo.observeCostCategories(),
        repo.observeTripCategories(),
    ) { prefs, vehicles, costCats, tripCats ->
        Header(prefs, vehicles, resolveActiveVehicle(vehicles, prefs), costCats, tripCats)
    }.distinctUntilChanged().shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    // Only a different vehicle reloads the records. A changed setting reuses the ones already read.
    // Built away from the main thread, so a long history doesn't hold up scrolling or typing.
    val uiState: StateFlow<MainUiState> = combine(
        header,
        header.map { it.active?.id }.distinctUntilChanged().flatMapLatest(::observeRecords),
    ) { h, records ->
        // While switching vehicles, the records still belong to the previous one for a moment.
        if (records.vehicleId != h.active?.id) return@combine null
        records.state.copy(
            prefs = h.prefs,
            vehicles = h.vehicles,
            activeVehicle = h.active,
            costCategories = h.costCategories,
            tripCategories = h.tripCategories,
        )
    }.filterNotNull()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, MainUiState(isLoading = true))

    /**
     * Room reads a whole table again after any write to it. [distinctUntilChanged] keeps the previous list
     * when nothing in it changed, so screens don't work out their totals again.
     */
    private fun observeRecords(vehicleId: String?): Flow<VehicleRecords> {
        val shared = combine(
            repo.observeStations().distinctUntilChanged(),
            repo.observeStationPrices().distinctUntilChanged(),
            repo.observeActiveSession(),
        ) { stations, prices, session -> MainUiState(stations = stations, stationPrices = prices, activeSession = session) }
        if (vehicleId == null) return shared.map { VehicleRecords(null, it) }

        val entries = combine(
            repo.observeTanks(vehicleId).distinctUntilChanged(),
            repo.observeFuels(vehicleId).distinctUntilChanged(),
            repo.observeConsumption(vehicleId).distinctUntilChanged(),
            repo.observeCosts(vehicleId).distinctUntilChanged(),
            repo.observeTemplates(vehicleId).distinctUntilChanged(),
        ) { tanks, fuels, segs, costs, tmpls -> Tuple5(tanks, fuels, segs, costs, tmpls) }

        val odometer = db.odometerDao().observeObservations(vehicleId).distinctUntilChanged().map { observations ->
            val valid = observations.filter { it.valid == 1 }.map { OdoPoint(it.id, it.localDatetime, it.sourceOrdinal, it.logicalM) }
            observations to Odometer.latest(valid)?.logicalM
        }

        val heroPhoto: Flow<String?> = db.mediaDao().observeForVehicle(vehicleId).map { atts ->
            val heroAtt = atts.lastOrNull { it.role == LedgerRepository.ROLE_HERO_PHOTO } ?: return@map null
            val media = db.mediaDao().getMediaByIds(listOf(heroAtt.mediaId)).firstOrNull() ?: return@map null
            container.mediaStore.resolveFile(media.relativePath).takeIf { it.exists() }?.absolutePath
        }

        val extras = combine(
            repo.observeReminders(vehicleId).distinctUntilChanged(),
            repo.observeTrips(vehicleId).distinctUntilChanged(),
            repo.observeFavorites(vehicleId).distinctUntilChanged(),
            repo.observeBluetoothBindings(vehicleId).distinctUntilChanged(),
            heroPhoto,
        ) { rems, trips, favs, bt, heroPath -> Tuple5(rems, trips, favs, bt, heroPath) }

        return combine(shared, entries, extras, odometer) { base, en, ex, (observations, latestOdoM) ->
            VehicleRecords(
                vehicleId,
                base.copy(
                    tanks = en.first,
                    fuels = en.second,
                    segments = en.third,
                    costs = en.fourth,
                    templates = en.fifth,
                    reminders = ex.first,
                    trips = ex.second,
                    favorites = ex.third,
                    bluetoothBindings = ex.fourth,
                    activeHeroPhotoPath = ex.fifth,
                    odoObservations = observations,
                    latestOdoM = latestOdoM,
                ),
            )
        }
    }

    private fun resolveActiveVehicle(vehicles: List<VehicleEntity>, prefs: AppPreferences): VehicleEntity? {
        val current = vehicles.filter { it.archived == 0 }
        return current.firstOrNull { it.id == prefs.activeVehicleId } ?: current.firstOrNull()
    }

    fun notify(msg: String) {
        _message.tryEmit(msg)
    }

    fun selectVehicle(id: String) = viewModelScope.launch {
        container.prefs.setActiveVehicle(id)
        refreshWidgets()
    }

    fun refreshWidgets() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                DashboardWidget().updateAll(app)
                QuickTripWidget().updateAll(app)
            }
        }
    }

    /** Saves [draft] over [existing], or as a new vehicle that becomes the active one. */
    suspend fun saveVehicle(existing: VehicleEntity?, draft: VehicleDraft): DomainResult<String> {
        if (existing != null) {
            db.vehicleDao().upsert(
                existing.copy(
                    name = draft.name,
                    kind = draft.kind,
                    make = draft.make,
                    model = draft.model,
                    modelYear = draft.year,
                    vin = draft.vin,
                    plate = draft.plate,
                    insuranceRef = draft.insuranceRef,
                    purchasePriceDecimal = draft.purchasePrice?.plain(),
                    purchaseDate = draft.purchaseDate,
                    resaleValueDecimal = draft.resaleValue?.plain(),
                    updatedMs = System.currentTimeMillis(),
                )
            )
            refreshWidgets()
            return DomainResult.Ok(existing.id)
        }
        val prefs = container.prefs.current()
        val volumeUnit = runCatching { QuantityUnit.valueOf(prefs.defaultQuantityUnit) }.getOrNull()
            ?.takeIf { it.dimension == Dimension.VOLUME } ?: QuantityUnit.L
        val created = repo.createVehicleWithDefaultTank(
            name = draft.name, kind = draft.kind, make = draft.make, model = draft.model, modelYear = draft.year,
            vin = draft.vin, plate = draft.plate, insuranceRef = draft.insuranceRef,
            currency = draft.currency, distanceUnit = draft.distanceUnit, timezone = prefs.defaultTimezone,
            fuelFamily = draft.fuelFamily, tankCapacity = draft.capacity, tankReserve = draft.reserve,
            initialOdoRaw = draft.odometer, purchasePrice = draft.purchasePrice,
            purchaseDate = draft.purchaseDate, resaleValue = draft.resaleValue,
            volumeUnit = volumeUnit,
            volumeEconomyUnit = RegionDefaults.from().economyUnitFor(volumeUnit, draft.distanceUnit),
        )
        if (created is DomainResult.Ok) {
            container.prefs.setActiveVehicle(created.value)
            refreshWidgets()
        }
        return created
    }

    fun updateTank(
        existing: TankEntity,
        name: String,
        displayUnit: QuantityUnit,
        economyUnit: EconomyUnit,
        capacity: BigDecimal?,
        reserve: BigDecimal?,
    ) = viewModelScope.launch {
        if (name.isBlank()) {
            notify("Tank name is required")
            return@launch
        }
        if (displayUnit.dimension.name != existing.dimension || economyUnit.dimension.name != existing.dimension) {
            notify("That unit doesn't fit this fuel")
            return@launch
        }
        repo.updateTank(existing, name, displayUnit, economyUnit, capacity, reserve)
        refreshWidgets()
        notify("Tank updated")
    }

    fun archiveVehicle(v: VehicleEntity, archived: Boolean) = viewModelScope.launch {
        db.vehicleDao().upsert(v.copy(archived = if (archived) 1 else 0, updatedMs = System.currentTimeMillis()))
        notify(if (archived) "Vehicle archived" else "Vehicle restored")
    }

    fun deleteVehicle(vehicleId: String) = viewModelScope.launch {
        repo.deleteVehicleAndCleanupMedia(vehicleId)
        notify("Vehicle deleted")
    }

    fun snoozeBackupReminder(days: Long) = viewModelScope.launch {
        container.prefs.update { it.copy(backupReminderSnoozedUntil = LocalDate.now().plusDays(days).toString()) }
    }

    fun addSecondTank(vehicleId: String, name: String, fuelFamily: FuelFamily, capacity: BigDecimal?, reserve: BigDecimal?) = viewModelScope.launch {
        val existing = db.vehicleDao().getTanks(vehicleId)
        val nextSlot = (existing.maxOfOrNull { it.slot } ?: 1) + 1
        val qUnit = when (fuelFamily.dimension) {
            Dimension.VOLUME -> QuantityUnit.L
            Dimension.MASS -> QuantityUnit.KG
            Dimension.GAS_VOLUME -> QuantityUnit.M3
            Dimension.ENERGY -> QuantityUnit.KWH
        }
        db.vehicleDao().upsertTank(
            TankEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                slot = nextSlot,
                name = name.ifBlank { "Tank $nextSlot" },
                fuelFamily = fuelFamily.name,
                dimension = fuelFamily.dimension.name,
                canonicalUnit = qUnit.canonicalCode,
                displayUnit = qUnit.name,
                economyUnit = EconomyUnit.defaultFor(fuelFamily.dimension).name,
                capacityDecimal = capacity?.plain(),
                reserveDecimal = reserve?.plain(),
            )
        )
        notify("Tank added")
    }

    suspend fun saveFuel(cmd: SaveFuelCommand, attachUri: Uri?): DomainResult<String> {
        val res = repo.saveFuelEntry(cmd)
        if (res is DomainResult.Ok && attachUri != null) {
            val fuelId = res.value
            val media = container.mediaStore.importFromUri(attachUri, "Fuel receipt")
            if (media != null) {
                db.mediaDao().upsertMedia(media)
                db.mediaDao().upsertAttachment(
                    AttachmentEntity(UUID.randomUUID().toString(), media.id, fuelId = fuelId, role = "RECEIPT")
                )
            }
        }
        if (res is DomainResult.Ok) refreshWidgets()
        return res
    }

    fun deleteFuel(fuelId: String) = viewModelScope.launch {
        repo.deleteFuelEntry(fuelId)
        refreshWidgets()
        notify("Fuel entry deleted")
    }

    suspend fun saveCost(cmd: SaveCostCommand, attachUri: Uri?): DomainResult<String> {
        val res = repo.saveCostEntry(cmd)
        if (res is DomainResult.Ok && attachUri != null) {
            val media = container.mediaStore.importFromUri(attachUri, "Cost receipt")
            if (media != null) {
                db.mediaDao().upsertMedia(media)
                db.mediaDao().upsertAttachment(
                    AttachmentEntity(UUID.randomUUID().toString(), media.id, costId = res.value, role = "RECEIPT")
                )
            }
        }
        return res
    }

    fun deleteCost(costId: String) = viewModelScope.launch {
        repo.deleteCostEntry(costId)
        notify("Cost deleted")
    }

    /** Returns the id of the category called [name], creating it when there is none yet. */
    suspend fun addCostCategory(name: String): String {
        val wanted = name.trim()
        val categories = db.costDao().getCategories()
        categories.firstOrNull { it.archived == 0 && it.name.equals(wanted, ignoreCase = true) }?.let { return it.id }
        val category = CostCategoryEntity(
            UUID.randomUUID().toString(), wanted, sortOrder = categories.size + 1, createdMs = System.currentTimeMillis(),
        )
        db.costDao().upsertCategory(category)
        return category.id
    }

    fun saveReminder(
        vehicleId: String,
        title: String,
        dueDate: LocalDate?,
        dueOdoM: Long?,
        repeatMonths: Int?,
        repeatDistanceM: Long?,
        warningDays: Int,
        warningDistM: Long,
        note: String?,
    ) = viewModelScope.launch {
        if (title.isBlank() || (dueDate == null && dueOdoM == null)) {
            notify("Enter a title and a due date or odometer")
            return@launch
        }
        val now = System.currentTimeMillis()
        db.reminderDao().upsert(
            ReminderEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                title = title.trim(),
                note = note?.ifBlank { null },
                anchorDate = LocalDate.now().toString(),
                anchorOdoM = uiState.value.latestOdoM,
                dueDate = dueDate?.toString(),
                dueOdoM = dueOdoM,
                warningDays = warningDays,
                warningDistanceM = warningDistM,
                repeatMonths = repeatMonths,
                repeatDistanceM = repeatDistanceM,
                status = "ACTIVE",
                createdMs = now,
                updatedMs = now,
            )
        )
        notify("Reminder saved")
    }

    fun updateReminder(
        existing: ReminderEntity,
        title: String,
        dueDate: LocalDate?,
        dueOdoM: Long?,
        repeatMonths: Int?,
        repeatDistanceM: Long?,
        note: String?,
    ) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        db.reminderDao().upsert(
            existing.copy(
                title = title.trim(),
                dueDate = dueDate?.toString(),
                dueOdoM = dueOdoM,
                repeatMonths = repeatMonths,
                repeatDistanceM = repeatDistanceM,
                note = note?.trim()?.ifEmpty { null },
                updatedMs = System.currentTimeMillis(),
            )
        )
        notify("Reminder updated")
    }

    fun deleteReminder(reminderId: String) = viewModelScope.launch {
        db.reminderDao().deleteById(reminderId)
        notify("Reminder deleted")
    }

    fun updateRecurringTemplate(
        existing: CostTemplateEntity,
        categoryId: String,
        title: String,
        amount: BigDecimal?,
        direction: Direction,
        anchorDate: LocalDate,
        intervalMonths: Int?,
        intervalDays: Int?,
        autoPost: Boolean,
        postPastOccurrences: Boolean = false,
    ) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        val today = LocalDate.now()
        val anchorChanged = existing.anchorDate != anchorDate.toString()
        val intervalChanged = existing.intervalMonths != intervalMonths || existing.intervalDays != intervalDays
        val nextDateStr = when {
            anchorChanged && postPastOccurrences -> anchorDate.toString()
            anchorChanged -> (Recurrence.nextOnOrAfter(anchorDate, intervalMonths, intervalDays, today) ?: anchorDate).toString()
            intervalChanged -> (Recurrence.nextAfter(anchorDate, intervalMonths, intervalDays, today) ?: anchorDate).toString()
            else -> existing.nextDate ?: (Recurrence.nextOnOrAfter(anchorDate, intervalMonths, intervalDays, today) ?: anchorDate).toString()
        }
        db.costDao().upsertTemplate(
            existing.copy(
                categoryId = categoryId,
                title = title.trim(),
                amountDecimal = amount?.plain(),
                direction = direction.name,
                anchorDate = anchorDate.toString(),
                intervalMonths = intervalMonths,
                intervalDays = intervalDays,
                nextDate = nextDateStr,
                autoPost = if (autoPost) 1 else 0,
                updatedMs = System.currentTimeMillis(),
            )
        )
        notify("Recurring cost updated")
    }

    fun toggleRecurringTemplateStatus(existing: CostTemplateEntity) = viewModelScope.launch {
        val nextStatus = if (existing.status == "ACTIVE") "PAUSED" else "ACTIVE"
        val updatedNextDate = if (nextStatus == "ACTIVE") {
            val today = LocalDate.now()
            val anchor = runCatching { LocalDate.parse(existing.anchorDate) }.getOrDefault(today)
            (Recurrence.nextOnOrAfter(anchor, existing.intervalMonths, existing.intervalDays, today) ?: today).toString()
        } else {
            existing.nextDate
        }
        db.costDao().upsertTemplate(
            existing.copy(
                status = nextStatus,
                nextDate = updatedNextDate,
                updatedMs = System.currentTimeMillis(),
            )
        )
        notify(if (nextStatus == "PAUSED") "Recurring cost paused" else "Recurring cost resumed")
    }

    fun deleteRecurringTemplate(templateId: String) = viewModelScope.launch {
        db.costDao().deleteTemplateById(templateId)
        notify("Recurring cost deleted. Past entries are kept.")
    }

    fun completeReminder(
        id: String,
        createCostDraft: Boolean,
        completedDate: LocalDate = LocalDate.now(),
        completedOdoM: Long? = uiState.value.latestOdoM,
    ) = viewModelScope.launch {
        val rem = db.reminderDao().getById(id)
        val res = repo.completeReminder(id, completedDate, completedOdoM, createCostDraft)
        when (res) {
            is DomainResult.Ok -> {
                val needsOdo = rem?.repeatDistanceM != null && completedOdoM == null
                notify(
                    when {
                        needsOdo -> "Completed. Enter an odometer reading to set the next distance target."
                        createCostDraft -> "Completed & cost draft created"
                        else -> "Reminder completed"
                    }
                )
            }
            is DomainResult.Err -> notify(res.error.describe())
        }
    }

    fun completeReminderWithCost(
        reminder: ReminderEntity,
        completedDate: LocalDate,
        odoRaw: BigDecimal?,
        odoUnit: DistanceUnit,
        amount: BigDecimal?,
        vendor: String?,
        notes: String?,
    ) = viewModelScope.launch {
        val odoM = odoRaw?.let { odoUnit.toMetres(it) }
        val vehicle = db.vehicleDao().getById(reminder.vehicleId) ?: return@launch
        val actualCost = if (odoRaw != null || amount != null || !vendor.isNullOrBlank() || !notes.isNullOrBlank()) {
            SaveCostCommand(
                vehicleId = reminder.vehicleId,
                categoryId = reminder.categoryId ?: "cat_service",
                title = reminder.title,
                localDateTime = completedDate.atTime(9, 0),
                zone = vehicle.timezone,
                odoRaw = odoRaw,
                odoUnit = odoUnit,
                amount = amount,
                currency = vehicle.currency,
                vendor = vendor,
                notes = notes,
            )
        } else null
        val res = repo.completeReminder(reminder.id, completedDate, odoM, actualCost = actualCost)
        if (res is DomainResult.Err) {
            notify(res.error.describe())
            return@launch
        }
        refreshWidgets()
        if (reminder.repeatDistanceM != null && odoM == null) {
            notify("Service logged. Enter an odometer reading to set the next distance target.")
        } else {
            notify("Service logged")
        }
    }

    suspend fun getLastReminderLinkedCostId(reminderId: String): String? =
        repo.lastReminderCompletion(reminderId)?.linkedCostId

    fun undoReminder(reminderId: String, deleteLinkedCost: Boolean = false) = viewModelScope.launch {
        val ok = repo.undoLastReminderCompletion(reminderId, deleteLinkedCost)
        notify(
            when {
                !ok -> "Nothing to undo"
                deleteLinkedCost -> "Last completion and linked cost undone"
                else -> "Last completion undone"
            }
        )
    }

    fun snoozeReminder(r: ReminderEntity, days: Long = 3) = viewModelScope.launch {
        db.reminderDao().upsert(r.copy(snoozeUntilMs = System.currentTimeMillis() + days * 86_400_000L, updatedMs = System.currentTimeMillis()))
        notify("Snoozed for $days days")
    }

    fun saveRecurringTemplate(
        vehicleId: String,
        categoryId: String,
        title: String,
        amount: BigDecimal?,
        currency: String,
        direction: Direction,
        anchorDate: LocalDate,
        intervalMonths: Int?,
        intervalDays: Int?,
        autoPost: Boolean,
    ) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        val now = System.currentTimeMillis()
        db.costDao().upsertTemplate(
            CostTemplateEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                categoryId = categoryId,
                title = title.trim(),
                amountDecimal = amount?.plain(),
                currency = currency,
                direction = direction.name,
                anchorDate = anchorDate.toString(),
                intervalMonths = intervalMonths,
                intervalDays = intervalDays,
                nextDate = anchorDate.toString(),
                autoPost = if (autoPost) 1 else 0,
                status = "ACTIVE",
                createdMs = now,
                updatedMs = now,
            )
        )
        notify("Recurring cost saved")
    }

    fun postTemplateNow(t: CostTemplateEntity) = viewModelScope.launch {
        val next = t.nextDate?.let(LocalDate::parse) ?: LocalDate.parse(t.anchorDate)
        val id = repo.postTemplateOccurrence(t, next, asDraft = false)
        notify(if (id != null) "Posted occurrence for $next" else "Occurrence already posted")
    }

    fun saveManualTrip(
        vehicleId: String,
        startLocal: LocalDateTime,
        distanceM: Long,
        durationMs: Long?,
        startLabel: String?,
        endLabel: String?,
        categoryId: String?,
        ratePerKm: BigDecimal?,
        notes: String?,
    ) = viewModelScope.launch {
        val v = db.vehicleDao().getById(vehicleId) ?: return@launch
        val distUnit = runCatching { DistanceUnit.valueOf(v.distanceUnit) }.getOrDefault(DistanceUnit.KM)
        val now = System.currentTimeMillis()
        val est = ratePerKm?.let { computeTripRateEstimate(distanceM, it, distUnit) }
        db.tripDao().upsert(
            TripEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                categoryId = categoryId,
                source = "MANUAL",
                status = "SAVED",
                startLocal = startLocal.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                zone = v.timezone,
                distanceM = distanceM,
                activeDurationMs = durationMs,
                startLabel = startLabel?.ifBlank { null },
                endLabel = endLabel?.ifBlank { null },
                notes = notes?.ifBlank { null },
                rateDecimal = ratePerKm?.plain(),
                rateUnit = if (distUnit == DistanceUnit.MI) "PER_MI" else "PER_KM",
                rateMethod = "MANUAL",
                estimateDecimal = est?.plain(),
                currency = v.currency,
                createdMs = now,
                updatedMs = now,
            )
        )
        refreshWidgets()
        notify("Manual trip saved")
    }

    fun updateTrip(
        existing: TripEntity,
        startLocal: LocalDateTime,
        distanceM: Long?,
        durationMs: Long?,
        startLabel: String?,
        endLabel: String?,
        categoryId: String?,
        ratePerKm: BigDecimal?,
        notes: String?,
    ) = viewModelScope.launch {
        val v = db.vehicleDao().getById(existing.vehicleId)
        val distUnit = v?.let { runCatching { DistanceUnit.valueOf(it.distanceUnit) }.getOrNull() } ?: DistanceUnit.KM
        val est = if (ratePerKm != null && distanceM != null) {
            computeTripRateEstimate(distanceM, ratePerKm, distUnit)
        } else null
        db.tripDao().upsert(
            existing.copy(
                startLocal = startLocal.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                distanceM = distanceM,
                activeDurationMs = durationMs,
                startLabel = startLabel?.trim()?.ifEmpty { null },
                endLabel = endLabel?.trim()?.ifEmpty { null },
                categoryId = categoryId,
                rateDecimal = ratePerKm?.plain(),
                rateUnit = if (ratePerKm != null) (if (distUnit == DistanceUnit.MI) "PER_MI" else "PER_KM") else existing.rateUnit,
                rateMethod = if (ratePerKm != null) "MANUAL" else existing.rateMethod,
                estimateDecimal = est?.plain(),
                notes = notes?.trim()?.ifEmpty { null },
                updatedMs = System.currentTimeMillis(),
            )
        )
        notify("Trip updated")
    }

    fun approveTripOdo(tripId: String) = viewModelScope.launch {
        when (val res = repo.approveTripOdometerProposal(tripId)) {
            is DomainResult.Ok -> notify("Odometer updated")
            is DomainResult.Err -> notify(res.error.describe())
        }
    }

    fun deleteTrip(tripId: String) = viewModelScope.launch {
        repo.deleteTrip(tripId)
        notify("Trip deleted")
    }

    fun observeRoutePlans(vehicleId: String): Flow<List<RoutePlanEntity>> =
        db.routeDao().observeByVehicle(vehicleId)

    @SuppressLint("MissingPermission")
    suspend fun resolveReferenceLocation(): GeoPoint? {
        val ctx = getApplication<Application>()
        val hasFine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            val live = withTimeoutOrNull(1500L) {
                suspendCancellableCoroutine<GeoPoint?> { cont ->
                    runCatching {
                        LocationServices.getFusedLocationProviderClient(ctx).lastLocation
                            .addOnSuccessListener { loc ->
                                if (cont.isActive) cont.resume(loc?.let { GeoPoint(it.latitude, it.longitude) })
                            }
                            .addOnFailureListener {
                                if (cont.isActive) cont.resume(null)
                            }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (live != null) return live
        }
        val stationPt = withContext(Dispatchers.IO) {
            db.stationDao().getAll().firstOrNull { it.latitude != null && it.longitude != null }
                ?.let { GeoPoint(it.latitude!!, it.longitude!!) }
        }
        return stationPt
    }

    fun saveBluetoothBinding(
        vehicleId: String,
        associationKey: String,
        label: String?,
        disconnectPolicy: String,
        graceSeconds: Int = 120,
    ) = viewModelScope.launch {
        val key = associationKey.trim()
        if (key.isEmpty()) {
            notify("Device address is required")
            return@launch
        }
        val prev = db.vehicleDao().getAllBluetoothBindings()
            .firstOrNull { it.associationKey.equals(key, ignoreCase = true) }
        db.vehicleDao().upsertBluetoothBinding(
            BluetoothBindingEntity(
                id = prev?.id ?: UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                associationKey = prev?.associationKey ?: key,
                label = label?.trim()?.ifEmpty { null } ?: key,
                enabled = 1,
                disconnectPolicy = if (disconnectPolicy == "PAUSE") "PAUSE" else "STOP",
                graceSeconds = graceSeconds.coerceIn(0, 600),
            )
        )
        notify("Bluetooth trigger saved")
    }

    fun toggleBluetoothBinding(binding: BluetoothBindingEntity, enabled: Boolean) = viewModelScope.launch {
        db.vehicleDao().upsertBluetoothBinding(binding.copy(enabled = if (enabled) 1 else 0))
    }

    fun deleteBluetoothBinding(id: String) = viewModelScope.launch {
        db.vehicleDao().deleteBluetoothBinding(id)
        notify("Bluetooth trigger removed")
    }

    fun saveWorkSchedule(
        vehicleId: String?,
        categoryId: String,
        dayMask: Int,
        startMinute: Int,
        endMinute: Int,
    ) = viewModelScope.launch {
        if (!isValidWorkWindow(dayMask, startMinute, endMinute)) {
            notify("Choose at least one day and a time range")
            return@launch
        }
        val zone = activeVehicleFlow.value?.timezone ?: prefsFlow.value.defaultTimezone
        db.tripDao().upsertWorkSchedule(
            WorkScheduleEntity(
                id = UUID.randomUUID().toString(),
                vehicleId = vehicleId,
                categoryId = categoryId,
                dayMask = dayMask,
                startMinute = startMinute,
                endMinute = endMinute,
                zone = zone,
                active = 1,
            )
        )
        notify("Work schedule saved")
    }

    fun toggleWorkSchedule(schedule: WorkScheduleEntity, active: Boolean) = viewModelScope.launch {
        db.tripDao().upsertWorkSchedule(schedule.copy(active = if (active) 1 else 0))
    }

    fun deleteWorkSchedule(id: String) = viewModelScope.launch {
        db.tripDao().deleteWorkSchedule(id)
        notify("Work schedule removed")
    }

    fun saveRoutePlan(
        vehicleId: String,
        tankId: String,
        title: String,
        oLat: Double?,
        oLon: Double?,
        dLat: Double?,
        dLon: Double?,
        km: Double,
        fuelNeeded: BigDecimal,
        estCost: BigDecimal?,
        stops: List<StopPlanner.PlannedStop>,
        provider: String?,
        etaSeconds: Long?,
    ) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val planId = UUID.randomUUID().toString()
        val originJson = if (oLat != null && oLon != null) Json.encodeToString(mapOf("lat" to oLat, "lon" to oLon)) else "{}"
        val destinationJson = if (dLat != null && dLon != null) Json.encodeToString(mapOf("lat" to dLat, "lon" to dLon)) else "{}"
        val plan = RoutePlanEntity(
            id = planId,
            vehicleId = vehicleId,
            tankId = tankId,
            title = title.trim().ifEmpty { "Planned Route (${"%.1f".format(km)} km)" },
            originJson = originJson,
            destinationJson = destinationJson,
            optionsJson = Json.encodeToString(mapOf("km" to km.toString())),
            provider = provider ?: "OFFLINE",
            distanceM = (km * 1000.0).toLong(),
            etaSeconds = etaSeconds,
            estimatesJson = Json.encodeToString(
                mapOf(
                    "fuelNeeded" to fuelNeeded.plain(),
                    "estimatedCost" to (estCost?.plain() ?: ""),
                )
            ),
            sourceMs = now,
            createdMs = now,
        )
        db.routeDao().upsertPlan(plan)
        if (stops.isNotEmpty()) {
            db.routeDao().upsertStops(
                stops.mapIndexed { idx, s ->
                    RouteStopEntity(
                        id = UUID.randomUUID().toString(),
                        planId = planId,
                        seq = idx,
                        stationId = s.candidate.stationId.takeIf { id -> stationsExist(id) },
                        projectedDistanceM = s.candidate.alongM.toLong(),
                        assumptionsJson = Json.encodeToString(mapOf("name" to s.candidate.name)),
                    )
                }
            )
        }
        notify("Route plan saved")
    }

    private suspend fun stationsExist(id: String): Boolean = db.stationDao().getById(id) != null

    fun deleteRoutePlan(id: String) = viewModelScope.launch {
        db.routeDao().deletePlan(id)
        notify("Route plan deleted")
    }

    fun addLocalStation(
        name: String,
        brand: String?,
        address: String?,
        lat: Double?,
        lon: Double?,
        fuel: FuelFamily?,
        price: BigDecimal?,
        currency: String,
    ) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val now = System.currentTimeMillis()
        val stId = UUID.randomUUID().toString()
        db.stationDao().upsert(
            StationEntity(
                id = stId,
                provider = "LOCAL",
                providerStationId = stId,
                name = name.trim(),
                brand = brand?.ifBlank { null },
                address = address?.ifBlank { null },
                latitude = lat,
                longitude = lon,
                observedMs = now,
            )
        )
        if (fuel != null && price != null) {
            val u = when (fuel.dimension) {
                Dimension.VOLUME -> QuantityUnit.L
                Dimension.MASS -> QuantityUnit.KG
                Dimension.GAS_VOLUME -> QuantityUnit.M3
                Dimension.ENERGY -> QuantityUnit.KWH
            }
            db.stationDao().upsertPrice(
                StationPriceEntity(
                    id = UUID.randomUUID().toString(),
                    stationId = stId,
                    fuelType = fuel.name,
                    dimension = fuel.dimension.name,
                    unit = u.name,
                    priceDecimal = price.plain(),
                    currency = currency,
                    observedMs = now,
                    source = "MANUAL_USER",
                    quality = "CONFIRMED",
                    recordedMs = now,
                )
            )
        }
        notify("Station saved")
    }

    fun toggleFavoriteStation(vehicleId: String, stationId: String, currentlyFav: Boolean) = viewModelScope.launch {
        if (currentlyFav) db.stationDao().deleteFavorite(vehicleId, stationId)
        else db.stationDao().upsertFavorite(FavoriteStationEntity(UUID.randomUUID().toString(), vehicleId, stationId, System.currentTimeMillis()))
    }

    fun capabilityMatrix(): List<CapabilityEntry> {
        val prefs = prefsFlow.value
        return listOf(
            CapabilityEntry("Receipt OCR (Latin)", "ML Kit Bundled Offline", ProviderCapability.READY, "Offline camera/photo recognition; Bengali requires manual edit."),
            CapabilityEntry("Weather Enrichment", "Open-Meteo", container.weatherProvider.capability(prefs.weatherOptIn), "Opt-in current & historical archive."),
            CapabilityEntry("Station POIs", "Overpass / OSM", container.stationProviders.poiCapability(prefs.stationOverpassOptIn), "Local stations always offline; OSM POIs opt-in."),
            CapabilityEntry("Live Fuel Prices (BD)", "Configurable Feed", container.stationProviders.livePriceFeedCapability(prefs.customPriceFeedUrl), "No default live Bangladesh price dataset; local ledger active."),
            CapabilityEntry("Route Planner", "OpenRouteService", container.routingProvider.capability(), "Requires user ORS API key; manual distance always available."),
            CapabilityEntry("Trip Map", "OpenFreeMap", ProviderHttp.mapCapability(getApplication(), prefs.openFreeMapOptIn), "Opt-in streets behind trips; the offline trail always works."),
            CapabilityEntry("Traffic Layer", "Route Provider", ProviderCapability.UNSUPPORTED, "Live traffic unavailable without commercial traffic tier."),
            CapabilityEntry("Cloud Backup", prefs.cloudProvider, container.cloudBackup.capability(prefs.cloudProvider), "SAF Drive/Dropbox works without OAuth config; direct OAuth requires client ID + PKCE."),
        )
    }

    suspend fun scanReceipt(uri: Uri): OcrScanResult? = container.ocrEngine.scanUri(uri)

    suspend fun scanOdometer(uri: Uri): Pair<String, BigDecimal?> = container.ocrEngine.scanOdometerUri(uri)

    fun deleteAttachment(attachmentId: String) = viewModelScope.launch(Dispatchers.IO) {
        repo.deleteAttachmentAndCleanupMedia(attachmentId)
        notify("Attachment removed")
    }

    fun setVehicleHeroPhoto(vehicleId: String, uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            notify("Could not read selected photo")
            return@launch
        }
        val decoded = runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            opts.outWidth > 0 && opts.outHeight > 0
        }.getOrDefault(false)
        if (!decoded) {
            notify("Selected file is not a valid image")
            return@launch
        }
        val mime = resolver.getType(uri) ?: "image/jpeg"
        val name = uri.lastPathSegment?.substringAfterLast('/')
        repo.replaceVehicleHeroPhoto(vehicleId, bytes, mime, name)
        notify("Vehicle photo updated")
    }

    fun removeVehicleHeroPhoto(vehicleId: String) = viewModelScope.launch(Dispatchers.IO) {
        repo.removeVehicleHeroPhoto(vehicleId)
        notify("Vehicle photo removed")
    }

    fun addVehicleDocument(
        vehicleId: String,
        uri: Uri,
        role: String,
        caption: String?,
        expiryDate: LocalDate?,
    ) = viewModelScope.launch(Dispatchers.IO) {
        val att = repo.attachMediaToVehicle(getApplication(), vehicleId, uri, role, caption)
        if (att == null) {
            notify("Could not read document image")
            return@launch
        }
        if (expiryDate != null) {
            val now = System.currentTimeMillis()
            val cleanRole = role.replace('_', ' ')
            val detail = caption?.trim()?.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""
            db.reminderDao().upsert(
                ReminderEntity(
                    id = UUID.randomUUID().toString(),
                    vehicleId = vehicleId,
                    title = "$cleanRole Renewal$detail",
                    note = "Linked to Glovebox document ${att.caption ?: att.role}",
                    anchorDate = LocalDate.now().toString(),
                    anchorOdoM = uiState.value.latestOdoM,
                    dueDate = expiryDate.toString(),
                    warningDays = 30,
                    warningDistanceM = 1_000_000L,
                    repeatMonths = 12,
                    status = "ACTIVE",
                    createdMs = now,
                    updatedMs = now,
                )
            )
        }
        notify(if (expiryDate != null) "Saved to Glovebox with expiry reminder" else "Saved to Glovebox")
    }

    suspend fun computeRoute(points: List<GeoPoint>, options: RouteOptions): ProviderResult<List<RouteAlternative>> =
        container.routingProvider.computeRoute(points, options)

    fun handleOAuthRedirect(uriString: String) = viewModelScope.launch {
        val parsed = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@launch
        val error = parsed.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            notify("Cloud sign-in declined: $error")
            return@launch
        }
        val code = parsed.getQueryParameter("code") ?: return@launch
        when (val res = container.cloudBackup.exchangeAuthorizationCode(code)) {
            is ProviderResult.Ok -> {
                container.prefs.update { it.copy(cloudProvider = res.value) }
                notify("Connected ${res.value} cloud backup")
            }
            is ProviderResult.Err -> notify("Cloud auth failed: ${res.error.describe()}")
        }
    }

    suspend fun inspectImportUri(uri: Uri, options: MappingOptions): DomainResult<ImportPreview> = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext DomainResult.Err(DomainError.PermissionDenied)
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        val name = displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "import.zip"
        container.importEngine.inspectBytes(name, bytes, "fuelio-default", options)
    }

    /** Reads the same file again after the owner answers a question or picks a vehicle. */
    suspend fun reinspectImport(preview: ImportPreview, options: MappingOptions, vehicleTargets: Map<String, String?>): DomainResult<ImportPreview> =
        withContext(Dispatchers.IO) {
            container.importEngine.inspectBytes(preview.sourceName, preview.sourceBytes, "fuelio-default", options, vehicleTargets)
        }

    suspend fun commitImport(plan: ApprovedImportPlan): DomainResult<ReconciliationReport> = withContext(Dispatchers.IO) {
        container.importEngine.commit(plan, container.backupEngine).also {
            if (it is DomainResult.Ok) refreshWidgets()
        }
    }

    fun updateLocalStation(
        existing: StationEntity,
        name: String,
        brand: String?,
        address: String?,
        lat: Double?,
        lon: Double?,
    ) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        db.stationDao().upsert(
            existing.copy(
                name = name.trim(),
                brand = brand?.trim()?.ifEmpty { null },
                address = address?.trim()?.ifEmpty { null },
                latitude = lat,
                longitude = lon,
                observedMs = System.currentTimeMillis(),
            )
        )
        notify("Station updated")
    }

    fun updateStationPrice(
        stationId: String,
        fuelFamily: FuelFamily,
        unit: QuantityUnit,
        price: BigDecimal,
        currency: String,
    ) = viewModelScope.launch {
        if (price.signum() < 0) {
            notify("Price cannot be negative")
            return@launch
        }
        val now = System.currentTimeMillis()
        db.stationDao().upsertPrice(
            StationPriceEntity(
                id = UUID.randomUUID().toString(),
                stationId = stationId,
                fuelType = fuelFamily.name,
                dimension = fuelFamily.dimension.name,
                unit = unit.name,
                priceDecimal = price.plain(),
                currency = currency,
                observedMs = now,
                source = "USER",
                quality = "EXACT",
                recordedMs = now,
            )
        )
        notify("Station price updated")
    }

    fun deleteStation(stationId: String) = viewModelScope.launch {
        repo.deleteStation(stationId)
        notify("Station deleted (past fills kept their station name)")
    }

    fun updatePrefs(transform: (AppPreferences) -> AppPreferences) = viewModelScope.launch {
        container.prefs.update(transform)
    }

    fun wipeAllData() = viewModelScope.launch {
        repo.wipeAllData()
        container.backupEngine.deleteRecoveryCopy()
        container.creds.clearAll()
        container.prefs.resetToDefaults()
        refreshWidgets()
        notify("All data deleted")
    }

    private data class Tuple5<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)
}

internal fun isValidWorkWindow(dayMask: Int, startMinute: Int, endMinute: Int): Boolean =
    dayMask != 0 && startMinute in 0..1439 && endMinute in 0..1439 && startMinute != endMinute

internal fun computeTripRateEstimate(distanceM: Long, ratePerDistanceUnit: BigDecimal, distUnit: DistanceUnit): BigDecimal =
    ratePerDistanceUnit.multiply(distUnit.fromMetres(distanceM), MC)
