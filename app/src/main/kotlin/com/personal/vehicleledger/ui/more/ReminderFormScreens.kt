package com.personal.vehicleledger.ui.more

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChipPicker
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DatePickerField
import com.personal.vehicleledger.ui.components.FormSaveBar
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NumberField
import com.personal.vehicleledger.ui.logs.FormUnavailable
import com.personal.vehicleledger.ui.logs.distanceUnitOrKm
import com.pvl.domain.Direction
import com.pvl.domain.DistanceUnit
import com.pvl.domain.toDecimalOrNull
import java.time.LocalDate

/** Adds a reminder, or edits the one with [reminderId]. */
@Composable
fun ReminderFormScreen(vm: MainViewModel, state: MainUiState, reminderId: String?, onAddVehicle: () -> Unit, onDone: () -> Unit) {
    val title = if (reminderId == null) "New reminder" else "Edit reminder"
    val vehicle = state.activeVehicle
    val existing = remember(reminderId, state.isLoading) { state.reminders.firstOrNull { it.id == reminderId } }
    if (vehicle == null || (reminderId != null && existing == null)) {
        FormUnavailable(state, title, onAddVehicle, onDone)
        return
    }
    val context = LocalContext.current
    val unit = vehicle.distanceUnitOrKm()
    val initial by rememberSaveable {
        mutableStateOf(existing?.let { ReminderInput.forExisting(it, unit) } ?: ReminderInput.forNew(LocalDate.now()))
    }
    var input by rememberSaveable { mutableStateOf(initial) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val errors = if (showErrors) input.errors() else emptyMap()

    // The form stays until the question is answered, or its answer would have nowhere to go.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.notify("Reminder saved. You won't get alerts until notifications are allowed.")
        onDone()
    }

    fun save() {
        showErrors = true
        if (saved || input.errors().isNotEmpty()) return
        saved = true
        // The form shows rounded distances, so an untouched one must not overwrite the exact value.
        val dueOdoM = if (existing != null && input.dueOdometer == initial.dueOdometer) existing.dueOdoM else input.dueOdometer.metres(unit)
        val repeatM = if (existing != null && input.repeatDistance == initial.repeatDistance) existing.repeatDistanceM else input.repeatDistance.metres(unit)
        if (existing == null) {
            vm.saveReminder(
                vehicle.id, input.title, input.dueDateOrNull, dueOdoM, input.repeatMonthsOrNull, repeatM,
                ALERT_DAYS_BEFORE, ALERT_METRES_BEFORE, input.note.ifBlank { null },
            )
        } else {
            vm.updateReminder(existing, input.title, input.dueDateOrNull, dueOdoM, input.repeatMonthsOrNull, repeatM, input.note)
        }
        if (existing == null && !context.canNotify()) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onDone()
        }
    }

    FormPage(title, "Save reminder", input != initial, saved, errors.values.firstOrNull(), ::save, onDone) {
        FormTextField("Title", input.title, error = errors[ReminderField.TITLE], hint = "For example, oil and filter") { input = input.copy(title = it) }
        DatePickerField(label = "Due date (optional)", value = input.dueDate, onValueChange = { input = input.copy(dueDate = it) }, optional = true)
        NumberField(
            value = input.dueOdometer,
            onValueChange = { input = input.copy(dueOdometer = it) },
            label = "Due at odometer (${unit.label}, optional)",
            error = errors[ReminderField.DUE_ODOMETER],
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Repeat every (optional)", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(
                value = input.repeatMonths,
                onValueChange = { input = input.copy(repeatMonths = it) },
                label = "Months",
                error = errors[ReminderField.REPEAT_MONTHS],
                modifier = Modifier.weight(1f),
            )
            NumberField(
                value = input.repeatDistance,
                onValueChange = { input = input.copy(repeatDistance = it) },
                label = unit.label,
                error = errors[ReminderField.REPEAT_DISTANCE],
                modifier = Modifier.weight(1f),
            )
        }
        FormTextField("Notes (optional)", input.note, singleLine = false) { input = input.copy(note = it) }
    }
}

/** Adds a recurring cost, or edits the one with [templateId]. */
@Composable
fun RecurringCostFormScreen(vm: MainViewModel, state: MainUiState, templateId: String?, onAddVehicle: () -> Unit, onDone: () -> Unit) {
    val title = if (templateId == null) "New recurring cost" else "Edit recurring cost"
    val vehicle = state.activeVehicle
    val existing = remember(templateId, state.isLoading) { state.templates.firstOrNull { it.id == templateId } }
    if (vehicle == null || (templateId != null && existing == null)) {
        FormUnavailable(state, title, onAddVehicle, onDone)
        return
    }
    val today = LocalDate.now()
    val categories = state.costCategories.filter { it.archived == 0 }
    val initial by rememberSaveable {
        mutableStateOf(
            existing?.let(RecurringCostInput::forExisting)
                ?: RecurringCostInput(firstDate = today.toString(), categoryId = categories.firstOrNull()?.id ?: FALLBACK_CATEGORY)
        )
    }
    var input by rememberSaveable { mutableStateOf(initial) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var askAboutMissed by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val errors = if (showErrors) input.errors() else emptyMap()

    fun store(postMissed: Boolean) {
        val firstDate = input.firstDateOrNull ?: return
        if (saved) return
        saved = true
        if (existing == null) {
            vm.saveRecurringTemplate(
                vehicle.id, input.categoryId, input.title, input.amountOrNull, vehicle.currency, input.direction, firstDate,
                intervalMonths = input.intervalMonths, intervalDays = input.intervalDays, autoPost = input.autoPost,
            )
        } else {
            vm.updateRecurringTemplate(
                existing, input.categoryId, input.title, input.amountOrNull, input.direction, firstDate,
                intervalMonths = input.intervalMonths, intervalDays = input.intervalDays, autoPost = input.autoPost,
                postPastOccurrences = postMissed,
            )
        }
        onDone()
    }

    fun save() {
        showErrors = true
        if (input.errors().isNotEmpty()) return
        val movedToThePast = existing != null && input.firstDate != existing.anchorDate && input.firstDateOrNull?.isBefore(today) == true
        if (movedToThePast) askAboutMissed = true else store(postMissed = false)
    }

    FormPage(title, "Save recurring cost", input != initial, saved, errors.values.firstOrNull(), ::save, onDone) {
        FormTextField("Title", input.title, error = errors[RecurringCostField.TITLE]) { input = input.copy(title = it) }
        NumberField(
            value = input.amount,
            onValueChange = { input = input.copy(amount = it) },
            label = "Expected amount (${vehicle.currency}, optional)",
            error = errors[RecurringCostField.AMOUNT],
            modifier = Modifier.fillMaxWidth(),
        )
        ChipPicker("Money", Direction.entries, input.direction, { if (it == Direction.INCOME) "Received" else "Spent" }, { input = input.copy(direction = it) })
        ChipPicker("Category", categories, categories.firstOrNull { it.id == input.categoryId }, { it.name }, { input = input.copy(categoryId = it.id) })
        DatePickerField(label = "First due date", value = input.firstDate, onValueChange = { input = input.copy(firstDate = it) })
        ChipPicker("Repeat by", listOf(false, true), input.everyDays, { if (it) "Days" else "Months" }, { input = input.copy(everyDays = it) })
        NumberField(
            value = input.interval,
            onValueChange = { input = input.copy(interval = it) },
            label = if (input.everyDays) "Repeat every (days)" else "Repeat every (months)",
            error = errors[RecurringCostField.INTERVAL],
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(input.autoPost, role = Role.Checkbox) { input = input.copy(autoPost = it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = input.autoPost, onCheckedChange = null, modifier = Modifier.padding(12.dp))
            Text("Add to my log automatically when due")
        }
    }

    if (askAboutMissed) {
        MissedOccurrencesDialog(
            firstDate = input.firstDate,
            onAnswer = { postMissed -> askAboutMissed = false; store(postMissed) },
            onDismiss = { askAboutMissed = false },
        )
    }
}

/** Records that the service in a reminder was done, with what it cost. */
@Composable
fun ServiceFormScreen(vm: MainViewModel, state: MainUiState, reminderId: String, onAddVehicle: () -> Unit, onDone: () -> Unit) {
    val vehicle = state.activeVehicle
    val reminder = remember(reminderId, state.isLoading) { state.reminders.firstOrNull { it.id == reminderId } }
    if (vehicle == null || reminder == null) {
        FormUnavailable(state, "Log service", onAddVehicle, onDone)
        return
    }
    val unit = vehicle.distanceUnitOrKm()
    val initial by rememberSaveable { mutableStateOf(ServiceInput(LocalDate.now().toString(), odometer = state.latestOdoM.inUnit(unit))) }
    var input by rememberSaveable { mutableStateOf(initial) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val errors = if (showErrors) input.errors() else emptyMap()

    fun save() {
        showErrors = true
        val date = input.dateOrNull
        if (saved || date == null || input.errors().isNotEmpty()) return
        saved = true
        vm.completeReminderWithCost(
            reminder = reminder,
            completedDate = date,
            odoRaw = input.odometer.toDecimalOrNull(),
            odoUnit = unit,
            amount = input.amount.toDecimalOrNull(),
            vendor = input.vendor,
            notes = input.notes,
        )
        onDone()
    }

    FormPage("Log service: ${reminder.title}", "Save service", input != initial, saved, errors.values.firstOrNull(), ::save, onDone) {
        DatePickerField(label = "Done on", value = input.date, onValueChange = { input = input.copy(date = it) })
        NumberField(
            value = input.odometer,
            onValueChange = { input = input.copy(odometer = it) },
            label = "Odometer (${unit.label}, optional)",
            error = errors[ServiceField.ODOMETER],
            modifier = Modifier.fillMaxWidth(),
        )
        NumberField(
            value = input.amount,
            onValueChange = { input = input.copy(amount = it) },
            label = "Cost (${vehicle.currency}, optional)",
            error = errors[ServiceField.AMOUNT],
            modifier = Modifier.fillMaxWidth(),
        )
        FormTextField("Workshop (optional)", input.vendor) { input = input.copy(vendor = it) }
        FormTextField("Notes (optional)", input.notes, singleLine = false) { input = input.copy(notes = it) }
    }
}

/** Common frame of these forms: Save stays above the keyboard, and leaving with changes asks first. */
@Composable
private fun FormPage(
    title: String,
    saveLabel: String,
    hasEdits: Boolean,
    saving: Boolean,
    error: String?,
    onSave: () -> Unit,
    onDone: () -> Unit,
    fields: @Composable ColumnScope.() -> Unit,
) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = hasEdits) { confirmDiscard = true }
    Scaffold(
        topBar = { LedgerTopBar(title = title, onBack = { if (hasEdits) confirmDiscard = true else onDone() }) },
        bottomBar = { FormSaveBar(saveLabel, saving, error, onSave) },
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = fields,
        )
    }
    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            body = "What you typed has not been saved.",
            confirmText = "Discard",
            dismissText = "Keep editing",
            destructive = true,
            onConfirm = { confirmDiscard = false; onDone() },
            onDismiss = { confirmDiscard = false },
        )
    }
}

@Composable
private fun FormTextField(
    label: String,
    value: String,
    singleLine: Boolean = true,
    error: String? = null,
    hint: String? = null,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(),
    )
}

internal fun Context.canNotify(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun String.metres(unit: DistanceUnit): Long? = toDecimalOrNull()?.let(unit::toMetres)

private const val FALLBACK_CATEGORY = "cat_other"
private const val ALERT_DAYS_BEFORE = 7
private const val ALERT_METRES_BEFORE = 500_000L
