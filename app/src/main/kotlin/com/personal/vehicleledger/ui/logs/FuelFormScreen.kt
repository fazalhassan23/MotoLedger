package com.personal.vehicleledger.ui.logs

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.data.db.WeatherObservationEntity
import com.personal.vehicleledger.data.displayQuantityUnit
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.personal.vehicleledger.data.fuelFamilyOrPetrol
import com.personal.vehicleledger.providers.OcrScanResult
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.CameraScannerDialog
import com.personal.vehicleledger.ui.components.ChipPicker
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DateTimeSelectorRow
import com.personal.vehicleledger.ui.components.FormSaveBar
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.MoreDetailsToggle
import com.personal.vehicleledger.ui.components.NumberField
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.ScanMode
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.SwitchRow
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.components.formatNumber
import com.personal.vehicleledger.ui.components.humanizeFillKind
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainResult
import com.pvl.domain.FillKind
import com.pvl.domain.FuelFamily
import com.pvl.domain.GeoPoint
import com.pvl.domain.PriceMath
import com.pvl.domain.QuantityUnit
import com.pvl.domain.describe
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

private val DETAIL_FIELDS = setOf(FuelField.DISCOUNT, FuelField.EXCLUDED)

private const val MAX_QUICK_STATIONS = 5

@Composable
fun FuelFormScreen(
    vm: MainViewModel,
    state: MainUiState,
    editFuelId: String?,
    onAddVehicle: () -> Unit = {},
    onDone: () -> Unit,
) {
    val title = if (editFuelId == null) "Add fuel" else "Edit fuel"
    val vehicle = state.activeVehicle
    val existing = remember(editFuelId, state.fuels) { state.fuels.firstOrNull { it.id == editFuelId } }
    if (vehicle == null || (editFuelId != null && existing == null)) {
        FormUnavailable(state, title, onAddVehicle, onDone)
        return
    }
    FuelForm(vm, state, vehicle, existing, title, onDone)
}

@Composable
private fun FuelForm(
    vm: MainViewModel,
    state: MainUiState,
    vehicle: VehicleEntity,
    existing: FuelEntryEntity?,
    title: String,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val initial by rememberSaveable(existing?.id) {
        val tank = state.tanks.firstOrNull { it.id == existing?.tankId } ?: state.tanks.firstOrNull()
        val odometer = state.odoObservations.firstOrNull { it.id == existing?.odoId }
        mutableStateOf(
            if (existing == null) FuelFormInput.forNew(vehicle, tank, state.fuels)
            else FuelFormInput.forExisting(existing, odometer, vehicle, tank)
        )
    }
    var input by rememberSaveable(existing?.id) { mutableStateOf(initial) }
    var showDetails by rememberSaveable(existing?.id) { mutableStateOf(initial.hasExtraDetails) }
    var attachUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var saveError by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<OdometerQuestion?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val scan = viewModel { ScanViewModel(vm) }
    var scanMode by rememberSaveable { mutableStateOf<ScanMode?>(null) }

    val tank = state.tanks.firstOrNull { it.id == input.tankId } ?: state.tanks.firstOrNull()
    val unit = tank.displayQuantityUnit()
    val distanceUnit = vehicle.distanceUnitOrKm()
    val price = input.resolvePrice(vehicle.currency)
    val errors = if (showErrors) input.errors(vehicle.currency) else emptyMap()
    val hasEdits = attachUri != null || input.hasEditsSince(initial, isNew = existing == null)

    fun edit(next: FuelFormInput) {
        input = next
        saveError = null
    }

    fun save(approval: OdometerApproval = OdometerApproval.NONE) {
        if (saving) return
        showErrors = true
        val found = input.errors(vehicle.currency)
        if (found.isNotEmpty()) {
            if (found.keys.any { it in DETAIL_FIELDS }) showDetails = true
            saveError = found.values.singleOrNull() ?: "Check the fields marked in red."
            return
        }
        saving = true
        // Main explicitly: leaving the form touches navigation, and tests swap the scope's dispatcher.
        scope.launch(Dispatchers.Main) {
            val command = input.toCommand(existing?.id, vehicle, tank, approval)
            when (val result = withContext(Dispatchers.IO) { vm.saveFuel(command, attachUri) }) {
                is DomainResult.Ok -> {
                    vm.notify("Fuel saved")
                    onDone()
                }
                is DomainResult.Err -> {
                    question = result.error.asOdometerQuestion()
                    if (question == null) saveError = result.error.describe()
                    saving = false
                }
            }
        }
    }

    val leave = { if (hasEdits) confirmDiscard = true else onDone() }
    BackHandler(enabled = hasEdits) { confirmDiscard = true }

    fun readReceipt(uri: Uri) {
        attachUri = uri
        scan.readReceipt(uri)
    }

    val receiptPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readReceipt(uri)
    }

    Scaffold(
        topBar = {
            LedgerTopBar(
                title = title,
                onBack = leave,
                actions = {
                    IconButton(onClick = { scanMode = ScanMode.RECEIPT_PUMP }) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = "Photograph receipt or pump")
                    }
                    IconButton(onClick = { receiptPicker.launch("image/*") }) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = "Read a receipt picture")
                    }
                },
            )
        },
        bottomBar = { FormSaveBar("Save fuel", saving, saveError) { save() } },
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.tanks.size > 1) {
                ChipPicker("Tank", state.tanks, tank, { it.name }, { picked ->
                    edit(
                        input.copy(
                            tankId = picked.id,
                            fuelFamily = picked.fuelFamilyOrPetrol(),
                            unitPrice = if (input.unitPriceTyped) input.unitPrice
                            else fuelUnitPricePrefill(null, state.fuels, picked.id, picked.displayQuantityUnit()),
                        )
                    )
                })
            }
            NumberField(
                value = input.odometer,
                onValueChange = { edit(input.copy(odometer = it)) },
                label = "Odometer (${distanceUnit.label})",
                hint = odometerHint(input.odometer, state.latestOdoM.takeIf { existing == null }, distanceUnit),
                error = errors[FuelField.ODOMETER],
                trailingIcon = {
                    IconButton(onClick = { scanMode = ScanMode.ODOMETER }) {
                        Icon(Icons.Default.Speed, contentDescription = "Scan odometer")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            AmountFields(input, price, unit, vehicle.currency, errors, ::edit)
            FillKindPicker(input, unit, errors, ::edit)
            DateTimeSelectorRow(dateTime = input.dateTime, onDateTimeChange = { edit(input.copy(dateTime = it)) })
            StationFields(state, vehicle.currency, unit, input, ::edit)
            OutlinedTextField(
                value = input.notes,
                onValueChange = { edit(input.copy(notes = it)) },
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
            MoreDetailsToggle(showDetails, "More details (discount, missed fill-up, weather)") { showDetails = !showDetails }
            if (showDetails) {
                NumberField(
                    value = input.discount,
                    onValueChange = { edit(input.copy(discount = it)) },
                    label = "Discount (${vehicle.currency})",
                    error = errors[FuelField.DISCOUNT],
                    modifier = Modifier.fillMaxWidth(),
                )
                SwitchRow(
                    title = "I forgot to log a fill-up before this one",
                    supportingText = "This stretch is left out of your fuel economy, so the average stays right.",
                    checked = input.missedPrevious,
                    onCheckedChange = { edit(input.copy(missedPrevious = it)) },
                )
                NumberField(
                    value = input.excluded,
                    onValueChange = { edit(input.copy(excluded = it)) },
                    label = "Distance to leave out (${distanceUnit.label})",
                    hint = "Such as time on a tow truck or ferry",
                    error = errors[FuelField.EXCLUDED],
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = input.city,
                    onValueChange = { edit(input.copy(city = it)) },
                    label = { Text("City") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                WeatherRow(vm, state, vehicle, existing, input.dateTime) { edit(input.copy(weatherId = it)) }
            }
            if (attachUri != null) {
                Text("Receipt picture attached", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (existing != null) {
                val attachments = remember(existing.id) { vm.container.db.mediaDao().observeForFuel(existing.id) }
                AttachedReceiptsStrip(vm = vm, attachmentsFlow = attachments)
            }
        }
    }

    question?.let {
        OdometerQuestionDialog(
            question = it,
            onConfirm = { question = null; save(it.approval) },
            onDismiss = { question = null },
        )
    }

    LaunchedEffect(scan.odometer) {
        val reading = (scan.odometer ?: return@LaunchedEffect).value
        scan.odometer = null
        if (reading != null) edit(input.copy(odometer = reading.plain()))
        vm.notify(if (reading != null) "Read ${reading.plain()}. Check it before saving." else "Couldn't read the odometer. Type it in instead.")
    }

    scan.receipt?.let { result ->
        ScannedReceiptDialog(
            result = result,
            onUse = {
                val found = result.candidates
                edit(
                    input.copy(
                        quantity = found.quantity?.plain() ?: input.quantity,
                        unitPrice = found.unitPrice?.plain() ?: input.unitPrice,
                        unitPriceTyped = input.unitPriceTyped || found.unitPrice != null,
                        paid = found.total?.plain() ?: input.paid,
                        station = input.station.ifBlank { found.stationLine.orEmpty() },
                        odometer = input.odometer.ifBlank { found.odometer?.plain().orEmpty() },
                    )
                )
                scan.receipt = null
            },
            onDismiss = { scan.receipt = null },
        )
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            body = "This fill-up has not been saved.",
            confirmText = "Discard",
            dismissText = "Keep editing",
            destructive = true,
            onConfirm = { confirmDiscard = false; onDone() },
            onDismiss = { confirmDiscard = false },
        )
    }

    scanMode?.let { mode ->
        CameraScannerDialog(
            mode = mode,
            stagingDir = vm.container.mediaStore.stagingDir,
            onCaptured = { uri ->
                scanMode = null
                if (mode == ScanMode.ODOMETER) {
                    scan.readOdometer(uri)
                } else {
                    readReceipt(uri)
                }
            },
            onDismiss = { scanMode = null },
        )
    }
}

/** "Last: 12,000 km", then "+350 km since last" as soon as the typed reading makes sense. */
internal fun odometerHint(typed: String, latestM: Long?, unit: DistanceUnit): String? {
    if (latestM == null) return null
    val sinceLastM = typed.toDecimalOrNull()?.takeIf { it.signum() >= 0 }
        ?.let { runCatching { unit.toMetres(it) - latestM }.getOrNull() }
    return if (sinceLastM != null && sinceLastM > 0) {
        "+${formatDistance(sinceLastM, unit)} since last"
    } else {
        "Last: ${formatDistance(latestM, unit)}"
    }
}

@Composable
private fun AmountFields(
    input: FuelFormInput,
    price: PriceMath.Resolution,
    unit: QuantityUnit,
    currency: String,
    errors: Map<FuelField, String>,
    onEdit: (FuelFormInput) -> Unit,
) {
    val quantityIsDerived = input.quantity.isBlank() && price.quantity != null
    val priceIsDerived = price.unitPriceSource == PriceMath.Source.DERIVED
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(
            value = input.quantity,
            onValueChange = { onEdit(input.copy(quantity = it)) },
            label = "Amount (${unit.label})",
            hint = if (quantityIsDerived) price.quantity?.let { "Calculated: ${formatNumber(it, maxDecimals = 3)}" } else null,
            error = errors[FuelField.QUANTITY],
            modifier = Modifier.weight(1f),
        )
        NumberField(
            value = input.unitPrice,
            onValueChange = { onEdit(input.copy(unitPrice = it, unitPriceTyped = true)) },
            label = "Price ($currency/${unit.label})",
            hint = when {
                priceIsDerived -> price.unitPrice?.let { "From total: ${formatNumber(it)}" }
                !input.unitPriceTyped && input.unitPrice.isNotBlank() -> "Same as last time"
                else -> null
            },
            error = errors[FuelField.UNIT_PRICE],
            isSuggestion = !input.unitPriceTyped,
            modifier = Modifier.weight(1f),
        )
    }
    NumberField(
        value = input.paid,
        onValueChange = { onEdit(input.copy(paid = it)) },
        label = "Total paid ($currency)",
        hint = when {
            price.conflict -> "Amount × price is ${price.conflictDelta?.abs()?.let { formatMoney(it, currency) }} different. Your numbers are kept as typed."
            input.paid.isBlank() && price.paid != null -> "Calculated: ${formatMoney(price.paid, currency)}"
            else -> null
        },
        error = errors[FuelField.PAID],
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun FillKindPicker(
    input: FuelFormInput,
    unit: QuantityUnit,
    errors: Map<FuelField, String>,
    onEdit: (FuelFormInput) -> Unit,
) {
    val electric = input.fuelFamily == FuelFamily.ELECTRIC
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChipPicker(
            title = if (electric) "Charged to full?" else "Filled to the top?",
            options = listOf(FillKind.FULL, FillKind.PARTIAL, FillKind.VIRTUAL),
            selected = input.fillKind,
            label = { humanizeFillKind(it.name) },
            onSelect = { onEdit(input.copy(fillKind = it)) },
        )
        Text(
            when (input.fillKind) {
                FillKind.FULL -> "Fuel economy is worked out from one full fill to the next."
                FillKind.PARTIAL -> "Counts towards the next full fill."
                else -> "Type the level before and after, if you know it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (input.fillKind == FillKind.VIRTUAL) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    value = input.beforeLevel,
                    onValueChange = { onEdit(input.copy(beforeLevel = it)) },
                    label = "Before (${unit.label})",
                    error = errors[FuelField.BEFORE_LEVEL],
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    value = input.afterLevel,
                    onValueChange = { onEdit(input.copy(afterLevel = it)) },
                    label = "After (${unit.label})",
                    error = errors[FuelField.AFTER_LEVEL],
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StationFields(
    state: MainUiState,
    currency: String,
    unit: QuantityUnit,
    input: FuelFormInput,
    onEdit: (FuelFormInput) -> Unit,
) {
    val quickStations = remember(state.favorites, state.stations, state.fuels) {
        val favourites = state.favorites.mapNotNull { fav -> state.stations.firstOrNull { it.id == fav.stationId }?.name }
        val recent = state.fuels.mapNotNull { it.stationLabel?.trim()?.takeIf(String::isNotEmpty) }
        (favourites + recent).distinct().take(MAX_QUICK_STATIONS)
    }

    fun pick(name: String) {
        val stationId = state.stations.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
        val knownPrice = state.stationPrices
            .firstOrNull { it.stationId == stationId && it.currency == currency }
            ?.priceDecimal?.toDecimalOrNull()
            ?.takeIf { input.unitPrice.isBlank() }
        onEdit(
            input.copy(
                station = name,
                unitPrice = knownPrice?.let { unit.priceFromCanonical(it).stripTrailingZeros().plain() } ?: input.unitPrice,
            )
        )
    }

    Column {
        OutlinedTextField(
            value = input.station,
            onValueChange = { onEdit(input.copy(station = it)) },
            label = { Text("Station (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (quickStations.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickStations.forEach { name ->
                    FilterChip(
                        selected = input.station.equals(name, ignoreCase = true),
                        onClick = { pick(name) },
                        label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeatherRow(
    vm: MainViewModel,
    state: MainUiState,
    vehicle: VehicleEntity,
    existing: FuelEntryEntity?,
    dateTime: LocalDateTime,
    onWeatherSaved: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var status by rememberSaveable { mutableStateOf<String?>(null) }

    suspend fun lookUp(): String {
        if (!state.prefs.weatherOptIn) return "Turn on weather in Settings first."
        val zone = ZoneId.of(vehicle.timezone)
        val location = when {
            existing?.latitude != null && existing.longitude != null -> GeoPoint(existing.latitude, existing.longitude)
            dateTime.toLocalDate() != LocalDate.now(zone) -> return "Weather can only be added on the day of the fill-up."
            else -> vm.resolveReferenceLocation() ?: return "Your location isn't available right now."
        }
        return when (val result = vm.container.weatherProvider.fetchAt(location, dateTime.atZone(zone).toInstant(), true)) {
            is ProviderResult.Ok -> {
                val weather = result.value
                val id = UUID.randomUUID().toString()
                vm.container.db.fuelDao().upsertWeather(
                    WeatherObservationEntity(id, weather.observedMs, weather.temperatureC, weather.condition, weather.humidityPercent, weather.source, "OK", weather.rawJson)
                )
                onWeatherSaved(id)
                "${weather.temperatureC}°C, ${weather.condition}"
            }
            is ProviderResult.Err -> result.error.describe()
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryButton(onClick = { scope.launch { status = lookUp() } }) { Text("Add weather") }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)) }
    }
}

@Composable
private fun ScannedReceiptDialog(result: OcrScanResult, onUse: () -> Unit, onDismiss: () -> Unit) {
    val found = result.candidates
    val lines = listOfNotNull(
        found.stationLine?.let { "Station: $it" },
        found.quantity?.let { "Amount: ${it.plain()}" },
        found.unitPrice?.let { "Price: ${it.plain()}" },
        found.total?.let { "Total: ${it.plain()}" },
        found.odometer?.let { "Odometer: ${it.plain()}" },
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (lines.isEmpty()) "Nothing readable found" else "Found on the receipt") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                lines.forEach { Text(it) }
                Text(
                    if (lines.isEmpty()) "The picture is attached. Type the numbers in instead." else "Check these against the receipt before saving.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            if (lines.isEmpty()) TextButton(onClick = onDismiss) { Text("OK") } else PrimaryButton(onClick = onUse) { Text("Use these") }
        },
        dismissButton = { if (lines.isNotEmpty()) TextButton(onClick = onDismiss) { Text("Ignore") } },
    )
}
