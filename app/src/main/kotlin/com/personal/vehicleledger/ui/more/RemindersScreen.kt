package com.personal.vehicleledger.ui.more

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.data.db.CostTemplateEntity
import com.personal.vehicleledger.data.db.ReminderEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.data.distanceUnitOrKm
import com.personal.vehicleledger.data.toLocalDateOrNull
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DatePickerField
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.InputDialog
import com.personal.vehicleledger.ui.components.LedgerTabRow
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.personal.vehicleledger.ui.components.OverflowAction
import com.personal.vehicleledger.ui.components.OverflowMenu
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.TopBarVehicleSwitcher
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatDay
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.components.humanizeStatus
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.*
import com.pvl.domain.MaintenancePreset
import com.pvl.domain.MaintenancePresets
import com.pvl.domain.ServicePrediction
import com.pvl.domain.VehiclePresetType
import com.pvl.domain.report.*
import kotlinx.coroutines.launch
import java.math.RoundingMode
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemindersScreen(
    vm: MainViewModel,
    state: MainUiState,
    onAddVehicle: () -> Unit = {},
    onEditReminder: (id: String?) -> Unit,
    onEditRecurring: (id: String?) -> Unit,
    onLogService: (reminderId: String) -> Unit,
    onBack: () -> Unit,
) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var completeOnlyReminder by remember { mutableStateOf<ReminderEntity?>(null) }
    var undoLinkedCostReminder by remember { mutableStateOf<ReminderEntity?>(null) }
    var deleteReminder by remember { mutableStateOf<ReminderEntity?>(null) }
    var deleteTemplate by remember { mutableStateOf<CostTemplateEntity?>(null) }
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()

    var notifGranted by remember { mutableStateOf(context.canNotify()) }
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
        if (!granted) {
            vm.notify("Notification permission denied — reminder alerts will not appear until enabled in Settings.")
        }
    }
    fun ensureNotifPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifGranted) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        topBar = {
            LedgerTopBar(
                title = "Reminders",
                onBack = onBack,
                actions = {
                    TopBarVehicleSwitcher(state.vehicles, active, vm::selectVehicle)
                    IconButton(onClick = { if (tab == 0) onEditReminder(null) else onEditRecurring(null) }) {
                        Icon(Icons.Default.Add, contentDescription = "Add")
                    }
                },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { NoVehicleState(onAddVehicle) }
            return@Scaffold
        }
        val distUnit = active.distanceUnitOrKm()

        Column(modifier = Modifier.padding(pad).fillMaxSize()) {
            LedgerTabRow(
                titles = listOf("Reminders (${state.reminders.size})", "Recurring (${state.templates.size})"),
                selectedIndex = tab,
                onSelect = { tab = it },
            )
            if (tab == 0) {
                val predictions = remember(state.reminders, state.odoObservations, today) {
                    servicePredictions(state.reminders, datedOdometer(state.odoObservations), today)
                }
                val existingTitles = remember(state.reminders) { state.reminders.map { it.title.trim().lowercase() }.toSet() }

                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!notifGranted) {
                        item(key = "notif_perm_warning") {
                            PremiumCard(containerColor = LedgerTheme.colors.fuel.container) {
                                Row(
                                    modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "Notifications are off, so you won't get reminder alerts.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { ensureNotifPermission() }) { Text("Enable") }
                                }
                            }
                        }
                    }
                    item(key = "quick_presets") {
                        CommonServicesCard(
                            vehicle = active,
                            existingTitles = existingTitles,
                            distUnit = distUnit,
                            onSchedule = { presets ->
                                presets.forEach { schedulePreset(vm, active.id, it, today, state.latestOdoM) }
                                vm.notify(if (presets.size == 1) "Scheduled: ${presets.single().title}" else "Scheduled ${presets.size} routine items")
                            },
                        )
                    }
                    items(state.reminders, key = { it.id }) { r ->
                        ReminderCard(
                            reminder = r,
                            today = today,
                            latestOdoM = state.latestOdoM,
                            distUnit = distUnit,
                            prediction = predictions[r.id],
                            onLogService = { onLogService(r.id) },
                            onMarkDone = { completeOnlyReminder = r },
                            onSnooze = { vm.snoozeReminder(r) },
                            onUndo = {
                                scope.launch {
                                    if (vm.getLastReminderLinkedCostId(r.id) != null) undoLinkedCostReminder = r else vm.undoReminder(r.id)
                                }
                            },
                            onEdit = { onEditReminder(r.id) },
                            onDelete = { deleteReminder = r },
                        )
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.templates.isEmpty()) {
                        item {
                            EmptyStateCard(
                                "No recurring costs",
                                "Add things you pay for regularly, such as insurance, parking or a loan.",
                                "Add recurring cost",
                                Icons.Default.Autorenew,
                                onAction = { onEditRecurring(null) },
                            )
                        }
                    }
                    items(state.templates, key = { it.id }) { t ->
                        RecurringCostCard(
                            template = t,
                            categoryName = state.costCategories.firstOrNull { it.id == t.categoryId }?.name ?: "Other",
                            hideMoney = state.prefs.privacyMode,
                            onPostNow = { vm.postTemplateNow(t) },
                            onToggle = { vm.toggleRecurringTemplateStatus(t) },
                            onEdit = { onEditRecurring(t.id) },
                            onDelete = { deleteTemplate = t },
                        )
                    }
                }
            }
        }
    }

    deleteTemplate?.let { tpl ->
        ConfirmDialog(
            title = "Delete Recurring Schedule?",
            body = "Delete '${tpl.title}'? Past posted cost entries will be kept.",
            confirmText = "Delete",
            destructive = true,
            onConfirm = {
                vm.deleteRecurringTemplate(tpl.id)
                deleteTemplate = null
            },
            onDismiss = { deleteTemplate = null },
        )
    }

    completeOnlyReminder?.let { rem ->
        CompleteReminderDialog(
            reminder = rem,
            distUnit = active?.distanceUnitOrKm() ?: DistanceUnit.KM,
            today = today,
            latestOdoM = state.latestOdoM,
            onComplete = { date, odoM ->
                vm.completeReminder(rem.id, createCostDraft = false, completedDate = date, completedOdoM = odoM)
                completeOnlyReminder = null
            },
            onDismiss = { completeOnlyReminder = null },
        )
    }

    undoLinkedCostReminder?.let { rem ->
        AlertDialog(
            onDismissRequest = { undoLinkedCostReminder = null },
            title = { Text("Undo Completion?") },
            text = { Text("This completion has a linked service cost. Do you want to remove the linked cost too?") },
            confirmButton = {
                PrimaryButton(onClick = {
                    vm.undoReminder(rem.id, deleteLinkedCost = true)
                    undoLinkedCostReminder = null
                }) { Text("Undo & Remove Cost") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        vm.undoReminder(rem.id, deleteLinkedCost = false)
                        undoLinkedCostReminder = null
                    }) { Text("Keep Cost") }
                    TextButton(onClick = { undoLinkedCostReminder = null }) { Text("Cancel") }
                }
            },
        )
    }

    deleteReminder?.let { rem ->
        ConfirmDialog(
            title = "Delete Reminder?",
            body = "Remove '${rem.title}'? Past service costs will be kept.",
            confirmText = "Delete",
            destructive = true,
            onConfirm = {
                vm.deleteReminder(rem.id)
                deleteReminder = null
            },
            onDismiss = { deleteReminder = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderCard(
    reminder: ReminderEntity,
    today: LocalDate,
    latestOdoM: Long?,
    distUnit: DistanceUnit,
    prediction: ServicePrediction?,
    onLogService: () -> Unit,
    onMarkDone: () -> Unit,
    onSnooze: () -> Unit,
    onUndo: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val spec = ReminderSpec(
        dueDate = reminder.dueDate?.let(LocalDate::parse),
        dueOdoM = reminder.dueOdoM,
        warningDays = reminder.warningDays,
        warningDistanceM = reminder.warningDistanceM,
        anchorDate = reminder.anchorDate?.let(LocalDate::parse),
        anchorOdoM = reminder.anchorOdoM,
        repeatMonths = reminder.repeatMonths,
        repeatDistanceM = reminder.repeatDistanceM,
    )
    val open = reminder.status == "ACTIVE" || reminder.status == "UNRESOLVED"
    val state = Reminders.evaluate(spec, today, latestOdoM)
    val (pillBg, pillFg) = when (state.severity) {
        ReminderSeverity.DUE -> LedgerTheme.colors.danger.container to LedgerTheme.colors.danger.content
        ReminderSeverity.URGENT, ReminderSeverity.UPCOMING -> LedgerTheme.colors.fuel.container to LedgerTheme.colors.fuel.content
        else -> LedgerTheme.colors.economy.container to LedgerTheme.colors.economy.content
    }
    PremiumCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconSquircle(Icons.Default.Build, LedgerTheme.colors.neutral.container, LedgerTheme.colors.neutral.content, size = 32.dp, iconSize = 16.dp)
                Spacer(Modifier.width(10.dp))
                Text(reminder.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                StatusPill(
                    // An open reminder is described by how close it is; "Active" adds nothing.
                    if (reminder.status == "ACTIVE") humanizeStatus(state.severity.name) else humanizeStatus(reminder.status),
                    pillBg,
                    pillFg,
                )
            }
            reminder.dueDate?.let { Text("Due date: ${formatDay(it, currentLocale())} (${state.daysRemaining ?: "-"} days)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            reminder.dueOdoM?.let { dueM ->
                val remStr = state.distanceRemainingM?.let { rem ->
                    if (rem < 0) "${formatDistance(-rem, distUnit)} overdue" else "${formatDistance(rem, distUnit)} left"
                } ?: "Odometer unknown"
                Text("Due at: ${formatDistance(dueM, distUnit)} ($remStr)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (prediction != null) {
                    val daily = formatDistance(prediction.avgDailyMetres.toLong(), distUnit)
                    Text(
                        "Likely around ${formatDay(prediction.estimatedDate.toString(), currentLocale())}, at your usual $daily a day",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            if (reminder.repeatDistanceM != null && reminder.dueOdoM == null && reminder.status == "ACTIVE") {
                Text(
                    "Log an odometer reading so the next service can be worked out.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            state.progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p.toFloat() },
                    color = pillFg,
                    drawStopIndicator = {},
                    trackColor = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (open) {
                        PrimaryButton(onClick = onLogService) { Text("Log service") }
                        SecondaryButton(onClick = onMarkDone) { Text("Mark done") }
                    }
                }
                OverflowMenu(
                    buildList {
                        if (open) {
                            add(OverflowAction("Snooze 3 days", onClick = onSnooze))
                        }
                        if (reminder.occurrence > 0) {
                            add(OverflowAction("Undo last completion", onClick = onUndo))
                        }
                        add(OverflowAction("Edit", onClick = onEdit))
                        add(OverflowAction("Delete", destructive = true, onClick = onDelete))
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecurringCostCard(
    template: CostTemplateEntity,
    categoryName: String,
    hideMoney: Boolean,
    onPostNow: () -> Unit,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val intervalLabel = when {
        template.intervalMonths != null -> if (template.intervalMonths == 1) "Every month" else "Every ${template.intervalMonths} months"
        template.intervalDays != null -> if (template.intervalDays == 1) "Every day" else "Every ${template.intervalDays} days"
        else -> "One-time"
    }
    PremiumCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${template.title} (${humanizeStatus(template.status)})", fontWeight = FontWeight.Bold)
            Text("$categoryName • ${humanizeCode(template.direction)} • $intervalLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Expected: ${formatMoney(template.amountDecimal, template.currency, hideMoney)} • Next: ${formatDay(template.nextDate ?: template.anchorDate, currentLocale())}", style = MaterialTheme.typography.bodySmall)
            Text("Counts as spending only once it is added to your log.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (template.status == "ACTIVE") {
                    PrimaryButton(
                        onClick = onPostNow,
                    ) { Text("Add to log now") }
                }
                SecondaryButton(onClick = onToggle) {
                    Text(if (template.status == "ACTIVE") "Pause" else "Resume")
                }
                TextButton(onClick = onEdit) { Text("Edit") }
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun CommonServicesCard(
    vehicle: VehicleEntity,
    existingTitles: Set<String>,
    distUnit: DistanceUnit,
    onSchedule: (List<MaintenancePreset>) -> Unit,
) {
    val usualType = when (vehicle.kind.uppercase()) {
        "MOTORCYCLE", "SCOOTER", "BIKE" -> VehiclePresetType.MOTORCYCLE
        else -> VehiclePresetType.CAR
    }
    var presetType by remember(vehicle.id, vehicle.kind) { mutableStateOf(usualType) }
    val missingPresets = remember(presetType, existingTitles) {
        MaintenancePresets.forType(presetType).filter { it.title.lowercase() !in existingTitles }
    }
    PremiumCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Common services", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (missingPresets.isNotEmpty()) {
                    TextButton(
                        onClick = { onSchedule(missingPresets) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("Add all") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VehiclePresetType.entries.forEach { vt ->
                    FilterChip(
                        selected = presetType == vt,
                        onClick = { presetType = vt },
                        label = { Text(vt.label) },
                    )
                }
            }
            if (missingPresets.isEmpty()) {
                Text("You already have all the common ${presetType.label.lowercase()} services.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    missingPresets.forEach { preset ->
                        val intervalHint = listOfNotNull(
                            preset.repeatDistanceKm?.let { formatDistance(it * 1_000L, distUnit) },
                            preset.repeatMonths?.let { "$it months" },
                        ).joinToString(" / ")
                        AssistChip(
                            onClick = { onSchedule(listOf(preset)) },
                            label = { Text("${preset.title} ($intervalHint)") },
                        )
                    }
                }
            }
        }
    }
}

private fun schedulePreset(vm: MainViewModel, vehicleId: String, preset: MaintenancePreset, today: LocalDate, odometerM: Long?) {
    val due = MaintenancePresets.computeNextDue(preset, today, odometerM)
    vm.saveReminder(
        vehicleId, preset.title, due.dueDate, due.dueOdoM, due.repeatMonths, due.repeatDistanceM,
        due.warningDays, due.warningDistanceM, preset.note,
    )
}

@Composable
private fun CompleteReminderDialog(
    reminder: ReminderEntity,
    distUnit: DistanceUnit,
    today: LocalDate,
    latestOdoM: Long?,
    onComplete: (date: LocalDate, odoM: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val initOdo = latestOdoM?.let { distUnit.fromMetres(it).setScale(1, RoundingMode.HALF_EVEN).plain() } ?: ""
    var dateText by remember(reminder) { mutableStateOf(today.toString()) }
    var odoText by remember(reminder) { mutableStateOf(initOdo) }
    var dialogErr by remember(reminder) { mutableStateOf<String?>(null) }

    InputDialog(
        title = "Complete: ${reminder.title}",
        onDismissRequest = onDismiss,
        confirmButton = {
            PrimaryButton(onClick = {
                val parsedDate = dateText.trim().toLocalDateOrNull()
                if (parsedDate == null) {
                    dialogErr = "Enter a valid date (YYYY-MM-DD)."
                    return@PrimaryButton
                }
                val odoVal = if (odoText.isBlank()) null else odoText.toDecimalOrNull()
                if (odoText.isNotBlank() && odoVal == null) {
                    dialogErr = "Enter a valid odometer number."
                    return@PrimaryButton
                }
                onComplete(parsedDate, odoVal?.let { distUnit.toMetres(it) })
            }) { Text("Complete") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        DatePickerField(label = "Completion Date", value = dateText, onValueChange = { dateText = it; dialogErr = null })
        OutlinedTextField(
            value = odoText,
            onValueChange = { odoText = it; dialogErr = null },
            label = { Text("Odometer (${distUnit.label}, optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (reminder.repeatDistanceM != null && odoText.isBlank()) {
            Text(
                "Without an odometer reading, this repeating reminder will stay active until a reading is entered.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Asked when a recurring cost is moved to start in the past. */
@Composable
internal fun MissedOccurrencesDialog(firstDate: String, onAnswer: (postMissed: Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add the missed ones too?") },
        text = { Text("The first due date is now $firstDate, which has passed. Add an entry for each time it was due since then, or start from today?") },
        confirmButton = { PrimaryButton(onClick = { onAnswer(true) }) { Text("Add missed ones") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Start from today") } },
    )
}
