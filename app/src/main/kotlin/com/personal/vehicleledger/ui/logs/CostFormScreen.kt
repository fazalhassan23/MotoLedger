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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.CostTemplateEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.CameraScannerDialog
import com.personal.vehicleledger.ui.components.ChipPicker
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DateTimeSelectorRow
import com.personal.vehicleledger.ui.components.FormSaveBar
import com.personal.vehicleledger.ui.components.InputDialog
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NumberField
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.ScanMode
import com.pvl.domain.Direction
import com.pvl.domain.DomainResult
import com.pvl.domain.describe
import com.pvl.domain.plain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CostFormScreen(
    vm: MainViewModel,
    state: MainUiState,
    editCostId: String?,
    onAddVehicle: () -> Unit = {},
    onDone: () -> Unit,
) {
    val title = if (editCostId == null) "Add cost" else "Edit cost"
    val vehicle = state.activeVehicle
    val existing = remember(editCostId, state.costs) { state.costs.firstOrNull { it.id == editCostId } }
    if (vehicle == null || (editCostId != null && existing == null)) {
        FormUnavailable(state, title, onAddVehicle, onDone)
        return
    }
    CostForm(vm, state, vehicle, existing, title, onDone)
}

@Composable
private fun CostForm(
    vm: MainViewModel,
    state: MainUiState,
    vehicle: VehicleEntity,
    existing: CostEntryEntity?,
    title: String,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val initial by rememberSaveable(existing?.id) {
        val odometer = existing?.odoId?.let { id -> state.odoObservations.firstOrNull { it.id == id } }
        mutableStateOf(
            if (existing == null) CostFormInput.forNew(vehicle) else CostFormInput.forExisting(existing, odometer, vehicle)
        )
    }
    var input by rememberSaveable(existing?.id) { mutableStateOf(initial) }
    var attachUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var saveError by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<OdometerQuestion?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val scan = viewModel { ScanViewModel(vm) }
    var showCamera by rememberSaveable { mutableStateOf(false) }
    var showNewCategory by rememberSaveable { mutableStateOf(false) }

    val distanceUnit = vehicle.distanceUnitOrKm()
    val errors = if (showErrors) input.errors() else emptyMap()
    val categoryName = state.costCategories.firstOrNull { it.id == input.categoryId }?.name
    val hasEdits = attachUri != null || input != initial

    fun edit(next: CostFormInput) {
        input = next
        saveError = null
    }

    fun save(approval: OdometerApproval = OdometerApproval.NONE) {
        if (saving) return
        showErrors = true
        val found = input.errors()
        if (found.isNotEmpty()) {
            saveError = found.values.singleOrNull() ?: "Enter an amount and choose a category."
            return
        }
        saving = true
        // Main explicitly: leaving the form touches navigation, and tests swap the scope's dispatcher.
        scope.launch(Dispatchers.Main) {
            val command = input.toCommand(existing?.id, vehicle, categoryName ?: "Cost", approval)
            when (val result = withContext(Dispatchers.IO) { vm.saveCost(command, attachUri) }) {
                is DomainResult.Ok -> {
                    vm.notify(if (input.direction == Direction.INCOME) "Income saved" else "Cost saved")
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

    LaunchedEffect(scan.receipt) {
        val found = (scan.receipt ?: return@LaunchedEffect).candidates
        scan.receipt = null
        edit(
            input.copy(
                amount = input.amount.ifBlank { found.total?.plain().orEmpty() },
                vendor = input.vendor.ifBlank { found.stationLine.orEmpty() },
            )
        )
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readReceipt(uri)
    }

    Scaffold(
        topBar = {
            LedgerTopBar(
                title = title,
                onBack = leave,
                actions = {
                    IconButton(onClick = { showCamera = true }) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = "Photograph receipt")
                    }
                    IconButton(onClick = { picker.launch("image/*") }) {
                        Icon(Icons.Default.AttachFile, contentDescription = "Attach a receipt picture")
                    }
                },
            )
        },
        bottomBar = { FormSaveBar(if (input.direction == Direction.INCOME) "Save income" else "Save cost", saving, saveError) { save() } },
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (existing == null) {
                RecurringShortcuts(state.templates.filter { it.status == "ACTIVE" }) { edit(input.withTemplate(it)) }
            }
            ChipPicker(
                title = "Money",
                options = listOf(Direction.EXPENSE, Direction.INCOME),
                selected = input.direction,
                label = { if (it == Direction.INCOME) "Received" else "Spent" },
                onSelect = { edit(input.copy(direction = it)) },
            )
            NumberField(
                value = input.amount,
                onValueChange = { edit(input.copy(amount = it)) },
                label = "Amount (${vehicle.currency})",
                error = errors[CostField.AMOUNT],
                modifier = Modifier.fillMaxWidth(),
            )
            Column {
                ChipPicker(
                    title = "Category",
                    options = state.costCategories.filter { it.archived == 0 || it.id == input.categoryId }.map { it.id },
                    selected = input.categoryId,
                    label = { id -> state.costCategories.firstOrNull { it.id == id }?.name.orEmpty() },
                    onSelect = { edit(input.copy(categoryId = it)) },
                    trailing = {
                        AssistChip(
                            onClick = { showNewCategory = true },
                            label = { Text("New") },
                            leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        )
                    },
                )
                errors[CostField.CATEGORY]?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            OutlinedTextField(
                value = input.title,
                onValueChange = { edit(input.copy(title = it)) },
                label = { Text("Title (optional)") },
                supportingText = categoryName?.takeIf { input.title.isBlank() }?.let { { Text("Saved as “$it” if left blank") } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            DateTimeSelectorRow(dateTime = input.dateTime, onDateTimeChange = { edit(input.copy(dateTime = it)) })
            NumberField(
                value = input.odometer,
                onValueChange = { edit(input.copy(odometer = it)) },
                label = "Odometer (${distanceUnit.label}, optional)",
                hint = odometerHint(input.odometer, state.latestOdoM.takeIf { existing == null }, distanceUnit),
                error = errors[CostField.ODOMETER],
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = input.vendor,
                onValueChange = { edit(input.copy(vendor = it)) },
                label = { Text("Shop or place (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = input.notes,
                onValueChange = { edit(input.copy(notes = it)) },
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (attachUri != null) {
                Text("Receipt picture attached", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (existing != null) {
                val attachments = remember(existing.id) { vm.container.db.mediaDao().observeForCost(existing.id) }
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

    if (showNewCategory) {
        NewCategoryDialog(
            onAdd = { name ->
                showNewCategory = false
                scope.launch { edit(input.copy(categoryId = vm.addCostCategory(name))) }
            },
            onDismiss = { showNewCategory = false },
        )
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            body = "This entry has not been saved.",
            confirmText = "Discard",
            dismissText = "Keep editing",
            destructive = true,
            onConfirm = { confirmDiscard = false; onDone() },
            onDismiss = { confirmDiscard = false },
        )
    }

    if (showCamera) {
        CameraScannerDialog(
            mode = ScanMode.RECEIPT_PUMP,
            stagingDir = vm.container.mediaStore.stagingDir,
            onCaptured = { uri -> showCamera = false; readReceipt(uri) },
            onDismiss = { showCamera = false },
        )
    }
}

/** One tap fills the form from a recurring cost the person already set up. */
@Composable
private fun RecurringShortcuts(templates: List<CostTemplateEntity>, onPick: (CostTemplateEntity) -> Unit) {
    if (templates.isEmpty()) return
    Column {
        Text("Fill in from a recurring cost", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            templates.forEach { template -> AssistChip(onClick = { onPick(template) }, label = { Text(template.title) }) }
        }
    }
}

@Composable
private fun NewCategoryDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    InputDialog(
        title = "New category",
        onDismissRequest = onDismiss,
        confirmButton = { PrimaryButton(onClick = { onAdd(name) }, enabled = name.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Category name") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
