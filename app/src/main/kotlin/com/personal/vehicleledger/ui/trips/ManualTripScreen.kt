package com.personal.vehicleledger.ui.trips

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChipPicker
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DateTimeSelectorRow
import com.personal.vehicleledger.ui.components.FormSaveBar
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.personal.vehicleledger.ui.components.NumberField
import com.personal.vehicleledger.ui.logs.distanceUnitOrKm
import com.pvl.domain.DistanceUnit
import com.pvl.domain.toDecimalOrNull
import java.io.Serializable
import java.time.LocalDateTime
import java.time.ZoneId

enum class TripField { DISTANCE, MINUTES, RATE }

/** What is typed in the manual trip form right now. [Serializable] so it survives rotation and process death. */
data class ManualTripInput(
    val dateTime: LocalDateTime,
    val categoryId: String?,
    val distance: String = "",
    val minutes: String = "",
    val from: String = "",
    val to: String = "",
    val rate: String = "",
    val notes: String = "",
) : Serializable {

    /** One message per field that needs fixing. Empty when the form can be saved. */
    fun errors(): Map<TripField, String> = buildMap {
        val typedDistance = distance.toDecimalOrNull()
        when {
            distance.isBlank() -> put(TripField.DISTANCE, "Enter the distance")
            typedDistance == null || typedDistance.signum() <= 0 -> put(TripField.DISTANCE, "Enter a number above 0")
        }
        if (minutes.isNotBlank() && minutes.trim().toLongOrNull().let { it == null || it < 0 }) {
            put(TripField.MINUTES, "Enter whole minutes")
        }
        if (rate.isNotBlank() && rate.toDecimalOrNull().let { it == null || it.signum() < 0 }) {
            put(TripField.RATE, "Enter a number")
        }
    }

    /** Null while the distance can't be read. */
    fun distanceMetres(unit: DistanceUnit): Long? = distance.toDecimalOrNull()?.let(unit::toMetres)

    /** Null when left blank: the duration is then unknown, not zero. */
    fun durationMs(): Long? = minutes.trim().toLongOrNull()?.let { it * 60_000L }
}

@Composable
fun ManualTripScreen(vm: MainViewModel, state: MainUiState, onAddVehicle: () -> Unit, onDone: () -> Unit) {
    if (state.isLoading) return
    val vehicle = state.activeVehicle
    if (vehicle == null) {
        Scaffold(topBar = { LedgerTopBar(title = "Add trip", onBack = onDone) }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { NoVehicleState(onAddVehicle) }
        }
        return
    }
    val initial by rememberSaveable {
        mutableStateOf(ManualTripInput(LocalDateTime.now(ZoneId.of(vehicle.timezone)), state.tripCategories.firstOrNull()?.id))
    }
    var input by rememberSaveable { mutableStateOf(initial) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    val unit = vehicle.distanceUnitOrKm()
    val errors = if (showErrors) input.errors() else emptyMap()
    val leave = { if (input != initial) confirmDiscard = true else onDone() }
    BackHandler(enabled = input != initial) { confirmDiscard = true }

    fun save() {
        showErrors = true
        val distanceM = input.distanceMetres(unit)
        if (saved || input.errors().isNotEmpty() || distanceM == null) return
        saved = true
        vm.saveManualTrip(
            vehicle.id, input.dateTime, distanceM, input.durationMs(), input.from, input.to,
            input.categoryId, input.rate.toDecimalOrNull(), input.notes,
        )
        onDone()
    }

    Scaffold(
        topBar = { LedgerTopBar(title = "Add trip", onBack = leave) },
        bottomBar = { FormSaveBar("Save trip", saved, errors.values.firstOrNull(), ::save) },
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NumberField(
                value = input.distance,
                onValueChange = { input = input.copy(distance = it) },
                label = "Distance (${unit.label})",
                error = errors[TripField.DISTANCE],
                modifier = Modifier.fillMaxWidth(),
            )
            DateTimeSelectorRow(dateTime = input.dateTime, onDateTimeChange = { input = input.copy(dateTime = it) })
            NumberField(
                value = input.minutes,
                onValueChange = { input = input.copy(minutes = it) },
                label = "Minutes (optional)",
                error = errors[TripField.MINUTES],
                modifier = Modifier.fillMaxWidth(),
            )
            TripTextField("From (optional)", input.from) { input = input.copy(from = it) }
            TripTextField("To (optional)", input.to) { input = input.copy(to = it) }
            if (state.tripCategories.isNotEmpty()) {
                ChipPicker(
                    title = "Category",
                    options = state.tripCategories,
                    selected = state.tripCategories.firstOrNull { it.id == input.categoryId },
                    label = { it.name },
                    onSelect = { input = input.copy(categoryId = it.id) },
                )
            }
            NumberField(
                value = input.rate,
                onValueChange = { input = input.copy(rate = it) },
                label = "Cost per ${unit.label} (${vehicle.currency}, optional)",
                error = errors[TripField.RATE],
                modifier = Modifier.fillMaxWidth(),
            )
            TripTextField("Notes (optional)", input.notes, singleLine = false) { input = input.copy(notes = it) }
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            body = "This trip has not been saved.",
            confirmText = "Discard",
            destructive = true,
            onConfirm = { confirmDiscard = false; onDone() },
            onDismiss = { confirmDiscard = false },
        )
    }
}

@Composable
private fun TripTextField(label: String, value: String, singleLine: Boolean = true, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(),
    )
}
