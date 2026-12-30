package com.personal.vehicleledger.ui.vehicle

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChipPicker
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DatePickerField
import com.personal.vehicleledger.ui.components.FormSaveBar
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.MoreDetailsToggle
import com.personal.vehicleledger.ui.components.NumberField
import com.personal.vehicleledger.ui.components.humanizeCode
import com.pvl.domain.Dimension
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainResult
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import com.pvl.domain.describe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val VEHICLE_KINDS = listOf("CAR", "MOTORCYCLE", "SCOOTER")
private val COMMON_FUELS = listOf(
    FuelFamily.PETROL, FuelFamily.OCTANE, FuelFamily.DIESEL, FuelFamily.CNG, FuelFamily.LPG, FuelFamily.ELECTRIC,
)
private val DETAIL_FIELDS = setOf(
    VehicleField.CAPACITY, VehicleField.RESERVE, VehicleField.YEAR,
    VehicleField.PURCHASE_PRICE, VehicleField.PURCHASE_DATE, VehicleField.RESALE,
)

/** Adds a vehicle, or edits [vehicleId]. Only what the first fill-up needs is shown up front. */
@Composable
fun VehicleFormScreen(
    vm: MainViewModel,
    state: MainUiState,
    vehicleId: String?,
    onDone: () -> Unit,
) {
    if (state.isLoading) return
    val existing = remember(vehicleId, state.vehicles) { state.vehicles.firstOrNull { it.id == vehicleId } }
    val initial = remember(vehicleId) {
        existing?.let(VehicleFormInput::forExisting) ?: VehicleFormInput.forNew(state.prefs)
    }
    var input by rememberSaveable(vehicleId) { mutableStateOf(initial) }
    var showDetails by rememberSaveable(vehicleId) { mutableStateOf(existing != null) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var saveError by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val errors = if (showErrors) input.errors() else emptyMap()
    val leave = { if (input != initial) confirmDiscard = true else onDone() }
    BackHandler(enabled = input != initial) { confirmDiscard = true }

    fun edit(next: VehicleFormInput) {
        input = next
        saveError = null
    }

    fun save() {
        val found = input.errors()
        showErrors = true
        if (found.isNotEmpty()) {
            if (found.keys.any { it in DETAIL_FIELDS }) showDetails = true
            saveError = "Check the fields marked in red."
            return
        }
        if (saving) return
        saving = true
        // Main explicitly: leaving the form touches navigation, and tests swap the scope's dispatcher.
        scope.launch(Dispatchers.Main) {
            when (val result = vm.saveVehicle(existing, input.toDraft())) {
                is DomainResult.Ok -> {
                    vm.notify(if (existing == null) "Vehicle added" else "Vehicle updated")
                    onDone()
                }
                is DomainResult.Err -> {
                    saveError = result.error.describe()
                    saving = false
                }
            }
        }
    }

    Scaffold(
        topBar = { LedgerTopBar(title = if (existing == null) "Add vehicle" else "Edit vehicle", onBack = leave) },
        bottomBar = { FormSaveBar(if (existing == null) "Add vehicle" else "Save changes", saving, saveError, ::save) },
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = input.name,
                onValueChange = { edit(input.copy(name = it)) },
                label = { Text("Vehicle name") },
                isError = VehicleField.NAME in errors,
                supportingText = { Text(errors[VehicleField.NAME] ?: "Anything you like, such as My car") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            ChipPicker("Type", VEHICLE_KINDS, input.kind, ::humanizeCode, { edit(input.copy(kind = it)) })
            if (existing == null) {
                ChipPicker("Fuel", COMMON_FUELS, input.fuelFamily, FuelFamily::label, { edit(input.copy(fuelFamily = it)) })
                UnitsAndOdometer(input, errors, ::edit)
            }
            MoreDetailsToggle(showDetails, "More details (all optional)") { showDetails = !showDetails }
            if (showDetails) {
                if (existing == null) TankFields(input, state.prefs.defaultQuantityUnit, errors, ::edit)
                IdentityFields(input, errors, ::edit)
                OwnershipFields(input, errors, ::edit)
            }
            if (existing != null) {
                Text(
                    "Tank size and units are changed from the fuel chip on the Garage card.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            body = "This vehicle has not been saved.",
            confirmText = "Discard",
            destructive = true,
            onConfirm = { confirmDiscard = false; onDone() },
            onDismiss = { confirmDiscard = false },
        )
    }
}

@Composable
private fun UnitsAndOdometer(
    input: VehicleFormInput,
    errors: Map<VehicleField, String>,
    onEdit: (VehicleFormInput) -> Unit,
) {
    NumberField(
        value = input.odometer,
        onValueChange = { onEdit(input.copy(odometer = it)) },
        label = "Odometer now (${input.distanceUnit.label})",
        hint = "Optional. Your first entry can set it too.",
        error = errors[VehicleField.ODOMETER],
        modifier = Modifier.fillMaxWidth(),
    )
    ChipPicker(
        title = "Distance",
        options = DistanceUnit.entries,
        selected = input.distanceUnit,
        label = { if (it == DistanceUnit.MI) "Miles" else "Kilometres" },
        onSelect = { onEdit(input.copy(distanceUnit = it)) },
    )
    OutlinedTextField(
        value = input.currency,
        onValueChange = { onEdit(input.copy(currency = it.uppercase().take(3))) },
        label = { Text("Currency") },
        isError = VehicleField.CURRENCY in errors,
        supportingText = { Text(errors[VehicleField.CURRENCY] ?: "Can't be changed later") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TankFields(
    input: VehicleFormInput,
    defaultVolumeUnit: String,
    errors: Map<VehicleField, String>,
    onEdit: (VehicleFormInput) -> Unit,
) {
    val unit = when (input.fuelFamily.dimension) {
        Dimension.VOLUME -> runCatching { QuantityUnit.valueOf(defaultVolumeUnit) }.getOrDefault(QuantityUnit.L)
        Dimension.MASS -> QuantityUnit.KG
        Dimension.GAS_VOLUME -> QuantityUnit.M3
        Dimension.ENERGY -> QuantityUnit.KWH
    }.label
    val container = if (input.fuelFamily == FuelFamily.ELECTRIC) "Battery" else "Tank"
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(
            value = input.capacity,
            onValueChange = { onEdit(input.copy(capacity = it)) },
            label = "$container size ($unit)",
            error = errors[VehicleField.CAPACITY],
            modifier = Modifier.weight(1f),
        )
        NumberField(
            value = input.reserve,
            onValueChange = { onEdit(input.copy(reserve = it)) },
            label = "Reserve ($unit)",
            error = errors[VehicleField.RESERVE],
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun IdentityFields(
    input: VehicleFormInput,
    errors: Map<VehicleField, String>,
    onEdit: (VehicleFormInput) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextInput(input.make, "Make", Modifier.weight(1f)) { onEdit(input.copy(make = it)) }
        TextInput(input.model, "Model", Modifier.weight(1f)) { onEdit(input.copy(model = it)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = input.year,
            onValueChange = { onEdit(input.copy(year = it)) },
            label = { Text("Year") },
            isError = VehicleField.YEAR in errors,
            supportingText = errors[VehicleField.YEAR]?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        TextInput(input.plate, "Number plate", Modifier.weight(1f)) { onEdit(input.copy(plate = it)) }
    }
    TextInput(input.vin, "VIN or chassis number", Modifier.fillMaxWidth()) { onEdit(input.copy(vin = it)) }
    TextInput(input.insuranceRef, "Insurance policy number", Modifier.fillMaxWidth()) { onEdit(input.copy(insuranceRef = it)) }
}

@Composable
private fun OwnershipFields(
    input: VehicleFormInput,
    errors: Map<VehicleField, String>,
    onEdit: (VehicleFormInput) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(
            value = input.purchasePrice,
            onValueChange = { onEdit(input.copy(purchasePrice = it)) },
            label = "Price paid",
            error = errors[VehicleField.PURCHASE_PRICE],
            modifier = Modifier.weight(1f),
        )
        NumberField(
            value = input.resaleValue,
            onValueChange = { onEdit(input.copy(resaleValue = it)) },
            label = "Worth now",
            error = errors[VehicleField.RESALE],
            modifier = Modifier.weight(1f),
        )
    }
    DatePickerField(
        label = "Date bought",
        value = input.purchaseDate,
        onValueChange = { onEdit(input.copy(purchaseDate = it)) },
        optional = true,
    )
}

@Composable
private fun TextInput(value: String, label: String, modifier: Modifier, onValueChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onValueChange, label = { Text(label) }, singleLine = true, modifier = modifier)
}
