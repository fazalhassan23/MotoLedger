package com.personal.vehicleledger.ui.more

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.importexport.ApprovedImportPlan
import com.personal.vehicleledger.importexport.ClassifiedOutcome
import com.personal.vehicleledger.importexport.ConflictChoice
import com.personal.vehicleledger.importexport.ImportMode
import com.personal.vehicleledger.importexport.ImportPreview
import com.personal.vehicleledger.importexport.ReconciliationReport
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.importexport.VehicleBindingChoice
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.humanizeStatus
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.QuantityUnit
import com.pvl.domain.describe
import com.pvl.domain.fuelio.DateOrder
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.fuelio.PriceMeaning
import com.pvl.domain.fuelio.RowStatus
import com.pvl.domain.importer.ImportNotice
import com.pvl.domain.importer.ImportQuestion
import com.pvl.domain.importer.ImportSource
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val LISTED_CONFLICTS = 5
private const val LISTED_SKIPPED = 5
private const val LISTED_SESSIONS = 8

private val unsupportedReasons = setOf("SECTION_NOT_SUPPORTED", "RECORD_TYPE_NOT_SUPPORTED", "NOTE_WITHOUT_COST")

private val exportGuides = listOf(
    ImportSource.FUELIO to R.string.import_guide_fuelio,
    ImportSource.DRIVVO to R.string.import_guide_drivvo,
    ImportSource.FUELLY to R.string.import_guide_fuelly,
    ImportSource.ACAR to R.string.import_guide_acar,
    ImportSource.SIMPLY_AUTO to R.string.import_guide_simply_auto,
    ImportSource.SPRITMONITOR to R.string.import_guide_spritmonitor,
    ImportSource.ROAD_TRIP to R.string.import_guide_road_trip,
    ImportSource.GENERIC to R.string.import_guide_generic,
)

@Composable
internal fun ImportTab(vm: MainViewModel, state: MainUiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var options by remember { mutableStateOf(MappingOptions(currency = state.prefs.defaultCurrency, zone = state.prefs.defaultTimezone)) }
    var mode by remember { mutableStateOf(ImportMode.MERGE) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var report by remember { mutableStateOf<ReconciliationReport?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var vehicleTargets by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var newVehicleNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var conflictChoices by remember { mutableStateOf<Map<String, ConflictChoice>>(emptyMap()) }
    var showReplaceConfirm by remember { mutableStateOf(false) }
    val history by vm.container.db.importBackupDao().observeSessions().collectAsState(initial = emptyList())

    val readingMessage = stringResource(R.string.import_reading)
    val savingMessage = stringResource(R.string.import_saving)
    val doneMessage = stringResource(R.string.import_done)
    val cancelledMessage = stringResource(R.string.import_cancelled)
    val shareTitle = stringResource(R.string.import_share_report)

    fun run(message: String, block: suspend () -> Unit) {
        scope.launch {
            errorMsg = null
            busyMessage = message
            try { block() } finally { busyMessage = null }
        }
    }

    fun show(result: DomainResult<ImportPreview>) {
        when (result) {
            is DomainResult.Ok -> preview = result.value
            is DomainResult.Err -> errorMsg = readable(result.error)
        }
    }

    fun open(uri: Uri) = run(readingMessage) {
        report = null
        preview = null
        mode = ImportMode.MERGE
        vehicleTargets = emptyMap()
        newVehicleNames = emptyMap()
        conflictChoices = emptyMap()
        // Answers belong to one file: the next one may use other units.
        options = options.copy(distanceUnitOverride = null, quantityUnitOverride = null, dateOrder = null, priceMeaning = null)
        show(vm.inspectImportUri(uri, options))
    }

    fun update(pv: ImportPreview, newOptions: MappingOptions = options, targets: Map<String, String?> = vehicleTargets) {
        options = newOptions
        vehicleTargets = targets
        run(readingMessage) { show(vm.reinspectImport(pv, newOptions, targets)) }
    }

    fun commit(pv: ImportPreview) = run(savingMessage) {
        val plan = ApprovedImportPlan(
            pv, mode, conflictResolutions = conflictChoices, allowUnresolved = true, newVehicleNames = newVehicleNames,
        )
        when (val res = vm.commitImport(plan)) {
            is DomainResult.Ok -> { report = res.value; preview = null; vm.notify(doneMessage) }
            is DomainResult.Err -> errorMsg = readable(res.error)
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) open(uri) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.import_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.import_intro), style = MaterialTheme.typography.bodyMedium)

        ExportGuide()

        OutlinedTextField(
            value = options.currency,
            onValueChange = { options = options.copy(currency = it.uppercase().take(3)) },
            label = { Text(stringResource(R.string.import_currency)) },
            supportingText = { Text(stringResource(R.string.import_currency_hint)) },
            singleLine = true,
            enabled = preview == null,
            modifier = Modifier.fillMaxWidth(),
        )
        MoreFileOptions(options, enabled = preview == null) { options = it }

        PrimaryButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = busyMessage == null, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.UploadFile, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (preview == null) R.string.import_choose_file else R.string.import_choose_other_file))
        }

        busyMessage?.let { msg ->
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(msg, style = MaterialTheme.typography.bodySmall)
        }
        errorMsg?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(it, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }

        preview?.let { pv ->
            val vehicles = state.vehicles
            ImportPreviewCard(
                preview = pv,
                vehicles = vehicles,
                mode = mode,
                vehicleTargets = vehicleTargets,
                newVehicleNames = newVehicleNames,
                conflictChoices = conflictChoices,
                enabled = busyMessage == null,
                onOptions = { update(pv, newOptions = it) },
                onTarget = { member, id -> update(pv, targets = vehicleTargets + (member to id)) },
                onName = { member, name -> newVehicleNames = newVehicleNames + (member to name) },
                onConflict = { key, choice -> conflictChoices = conflictChoices + (key to choice) },
                onMode = { mode = it },
                onImport = { if (mode == ImportMode.REPLACE) showReplaceConfirm = true else commit(pv) },
                onCancel = { preview = null; vm.notify(cancelledMessage) },
            )
        }

        report?.let { r ->
            val text = vm.container.importEngine.formatReconciliationText(r)
            ImportReportCard(r, text) {
                val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "import_report.txt", "text/plain") { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                }
                context.startActivity(Intent.createChooser(intent, shareTitle))
            }
        }

        if (history.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.import_history), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            history.take(LISTED_SESSIONS).forEach { session -> HistoryCard(session.sourceName, session.createdMs, session.status) }
        }
    }

    if (showReplaceConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.import_replace_title),
            body = stringResource(R.string.import_replace_body),
            confirmText = stringResource(R.string.import_replace_confirm),
            destructive = true,
            onConfirm = { showReplaceConfirm = false; preview?.let(::commit) },
            onDismiss = { showReplaceConfirm = false },
        )
    }
}

private fun readable(error: DomainError): String = (error as? DomainError.Validation)?.detail ?: error.describe()

@Composable
private fun Expandable(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = !expanded }) {
            Text(title)
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
        }
        if (expanded) Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun ExportGuide() = Expandable(stringResource(R.string.import_supported_apps)) {
    exportGuides.forEach { (source, guide) ->
        Column {
            Text(sourceName(source), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(guide), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun sourceName(source: ImportSource): String =
    if (source == ImportSource.GENERIC) stringResource(R.string.import_source_generic) else source.displayName

@Composable
private fun MoreFileOptions(options: MappingOptions, enabled: Boolean, onChange: (MappingOptions) -> Unit) =
    Expandable(stringResource(R.string.import_more_options)) {
        OutlinedTextField(
            value = options.zone,
            onValueChange = { onChange(options.copy(zone = it)) },
            label = { Text(stringResource(R.string.import_time_zone)) },
            singleLine = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
        FilterChip(
            selected = options.decimalComma,
            onClick = { onChange(options.copy(decimalComma = !options.decimalComma)) },
            enabled = enabled,
            label = { Text(stringResource(R.string.import_decimal_comma)) },
        )
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImportPreviewCard(
    preview: ImportPreview,
    vehicles: List<VehicleEntity>,
    mode: ImportMode,
    vehicleTargets: Map<String, String?>,
    newVehicleNames: Map<String, String>,
    conflictChoices: Map<String, ConflictChoice>,
    enabled: Boolean,
    onOptions: (MappingOptions) -> Unit,
    onTarget: (member: String, vehicleId: String?) -> Unit,
    onName: (member: String, name: String) -> Unit,
    onConflict: (sourceKey: String, choice: ConflictChoice) -> Unit,
    onMode: (ImportMode) -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit,
) {
    val replacing = mode == ImportMode.REPLACE
    val waitingForVehicle = !replacing && preview.vehicleChoices.any { it.needsChoice }
    PremiumCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(stringResource(R.string.import_found, sourceName(preview.scanned.source)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(preview.sourceName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            preview.scanned.currency?.let { Text(stringResource(R.string.import_file_currency, it), style = MaterialTheme.typography.bodySmall) }

            preview.scanned.questions.forEach { Question(it, preview.options, enabled, onOptions) }

            preview.vehicleChoices.forEach { choice ->
                VehicleSection(
                    preview, choice, vehicles, enabled, offerExisting = !replacing,
                    picked = choice.fileMember in vehicleTargets, name = newVehicleNames[choice.fileMember],
                    onTarget = { onTarget(choice.fileMember, it) }, onName = { onName(choice.fileMember, it) },
                )
            }

            Outcomes(preview, replacing)
            preview.scanned.notices.forEach { Text(stringResource(noticeText(it)), style = MaterialTheme.typography.bodySmall) }
            if (!replacing) Conflicts(preview.classifiedOutcomes, conflictChoices, onConflict)

            if (vehicles.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !replacing, onClick = { onMode(ImportMode.MERGE) }, enabled = enabled, label = { Text(stringResource(R.string.import_mode_add)) })
                    FilterChip(selected = replacing, onClick = { onMode(ImportMode.REPLACE) }, enabled = enabled, label = { Text(stringResource(R.string.import_mode_replace)) })
                }
            }

            val blocked = preview.openQuestions.isNotEmpty() || waitingForVehicle
            if (blocked) Text(stringResource(R.string.import_answer_first), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(onClick = onImport, enabled = enabled && !blocked, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.import_action)) }
                SecondaryButton(onClick = onCancel, enabled = enabled) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Question(question: ImportQuestion, options: MappingOptions, enabled: Boolean, onAnswer: (MappingOptions) -> Unit) {
    val (title, answers) = when (question) {
        ImportQuestion.DISTANCE_UNIT -> R.string.import_ask_distance to listOf(
            Triple(R.string.import_km, options.distanceUnitOverride == DistanceUnit.KM, options.copy(distanceUnitOverride = DistanceUnit.KM)),
            Triple(R.string.import_miles, options.distanceUnitOverride == DistanceUnit.MI, options.copy(distanceUnitOverride = DistanceUnit.MI)),
        )
        ImportQuestion.VOLUME_UNIT -> R.string.import_ask_volume to listOf(
            Triple(R.string.import_litres, options.quantityUnitOverride == QuantityUnit.L, options.copy(quantityUnitOverride = QuantityUnit.L)),
            Triple(R.string.import_us_gallons, options.quantityUnitOverride == QuantityUnit.US_GAL, options.copy(quantityUnitOverride = QuantityUnit.US_GAL)),
            Triple(R.string.import_uk_gallons, options.quantityUnitOverride == QuantityUnit.UK_GAL, options.copy(quantityUnitOverride = QuantityUnit.UK_GAL)),
        )
        ImportQuestion.DATE_ORDER -> R.string.import_ask_dates to listOf(
            Triple(R.string.import_day_first, options.dateOrder == DateOrder.DAY_FIRST, options.copy(dateOrder = DateOrder.DAY_FIRST)),
            Triple(R.string.import_month_first, options.dateOrder == DateOrder.MONTH_FIRST, options.copy(dateOrder = DateOrder.MONTH_FIRST)),
        )
        ImportQuestion.PRICE_MEANING -> R.string.import_ask_price to listOf(
            Triple(R.string.import_price_total, options.priceMeaning == PriceMeaning.TOTAL, options.copy(priceMeaning = PriceMeaning.TOTAL)),
            Triple(R.string.import_price_per_unit, options.priceMeaning == PriceMeaning.PER_UNIT, options.copy(priceMeaning = PriceMeaning.PER_UNIT)),
        )
    }
    Column {
        Text(stringResource(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            answers.forEach { (label, selected, answer) ->
                FilterChip(selected = selected, onClick = { onAnswer(answer) }, enabled = enabled, label = { Text(stringResource(label)) })
            }
        }
    }
}

/** What one source vehicle holds and where it goes. A vehicle imported before keeps its place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehicleSection(
    preview: ImportPreview,
    choice: VehicleBindingChoice,
    vehicles: List<VehicleEntity>,
    enabled: Boolean,
    offerExisting: Boolean,
    picked: Boolean,
    name: String?,
    onTarget: (String?) -> Unit,
    onName: (String) -> Unit,
) {
    val file = preview.scanned.csvFiles.first { it.member == choice.fileMember }
    val staged = choice.stagedVehicle
    val counts = listOf(
        R.plurals.import_fill_ups to file.fuels.size,
        R.plurals.import_costs to file.costs.size,
        R.plurals.import_trips to file.trips.size,
    ).filter { it.second > 0 }.map { (label, n) -> pluralStringResource(label, n, n) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text(
            if (staged?.named == false) stringResource(R.string.import_vehicle_unnamed) else staged?.name ?: choice.fileMember,
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
        )
        if (counts.isNotEmpty()) Text(counts.joinToString(", "), style = MaterialTheme.typography.bodySmall)
        val target = vehicles.firstOrNull { it.id == choice.matchedVehicleId }
        if (offerExisting && target != null && !picked) {
            Text(stringResource(R.string.import_goes_to, target.name), style = MaterialTheme.typography.bodySmall)
        } else {
            if (offerExisting && vehicles.isNotEmpty()) {
                Text(stringResource(R.string.import_ask_vehicle), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = target == null && !choice.needsChoice, onClick = { onTarget(null) }, enabled = enabled, label = { Text(stringResource(R.string.import_new_vehicle)) })
                    vehicles.forEach { v -> FilterChip(selected = v.id == target?.id, onClick = { onTarget(v.id) }, enabled = enabled, label = { Text(v.name) }) }
                }
            }
            if (staged?.named == false && (!offerExisting || target == null && !choice.needsChoice)) {
                OutlinedTextField(
                    value = name ?: staged.name, onValueChange = onName, singleLine = true, enabled = enabled,
                    label = { Text(stringResource(R.string.import_new_vehicle_name)) }, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun Outcomes(preview: ImportPreview, replacing: Boolean) {
    val records = preview.classifiedOutcomes.filter { it.outcome.targetKind in setOf("FUEL", "COST", "COST_TEMPLATE", "TRIP") }
    val counts = records.groupingBy { if (replacing && it.outcome.status == RowStatus.READY) RowStatus.READY else it.effectiveStatus }.eachCount()
    val unsupported = preview.classifiedOutcomes.count { it.outcome.status == RowStatus.ARCHIVED && it.outcome.reason in unsupportedReasons }
    val skipped = records.filter { it.effectiveStatus == RowStatus.INVALID }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text(stringResource(R.string.import_count_ready, counts[RowStatus.READY] ?: 0), style = MaterialTheme.typography.bodyMedium)
        counts[RowStatus.DUPLICATE]?.let { Text(stringResource(R.string.import_count_duplicate, it), style = MaterialTheme.typography.bodyMedium) }
        if (skipped.isNotEmpty()) {
            Text(stringResource(R.string.import_count_skipped, skipped.size), style = MaterialTheme.typography.bodyMedium)
            skipped.take(LISTED_SKIPPED).forEach { o ->
                Text(
                    stringResource(R.string.import_skipped_line, o.outcome.recordNo, stringResource(skipReason(o.outcome.reason))),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (unsupported > 0) Text(stringResource(R.string.import_count_unsupported, unsupported), style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Conflicts(outcomes: List<ClassifiedOutcome>, choices: Map<String, ConflictChoice>, onChoice: (String, ConflictChoice) -> Unit) {
    val conflicts = outcomes.filter { it.effectiveStatus == RowStatus.CONFLICT && it.outcome.sourceKey != null }
    if (conflicts.isEmpty()) return
    Column {
        Text(stringResource(R.string.import_conflicts, conflicts.size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        conflicts.take(LISTED_CONFLICTS).forEach { c ->
            val key = c.outcome.sourceKey!!
            val current = choices[key] ?: ConflictChoice.KEEP_LOCAL
            Text(
                stringResource(R.string.import_skipped_line, c.outcome.recordNo, stringResource(conflictReason(c.conflictReason))),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = current == ConflictChoice.KEEP_LOCAL, onClick = { onChoice(key, ConflictChoice.KEEP_LOCAL) }, label = { Text(stringResource(R.string.import_keep_mine)) })
                FilterChip(selected = current == ConflictChoice.USE_SOURCE, onClick = { onChoice(key, ConflictChoice.USE_SOURCE) }, label = { Text(stringResource(R.string.import_use_file)) })
            }
        }
    }
}

@Composable
private fun ImportReportCard(report: ReconciliationReport, details: String, onShare: () -> Unit) {
    PremiumCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.import_done), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val lines = listOf(
                R.plurals.import_vehicles to report.vehicleCount,
                R.plurals.import_fill_ups to report.fuelCount,
                R.plurals.import_costs to report.actualCostCount,
                R.plurals.import_trips to report.tripLogCount + report.gpxTripCount,
            ).filter { it.second > 0 }.map { (label, n) -> pluralStringResource(label, n, n) }
            Text(if (lines.isEmpty()) stringResource(R.string.import_nothing_new) else lines.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
            Expandable(stringResource(R.string.import_details)) { Text(details, style = MaterialTheme.typography.bodySmall) }
            SecondaryButton(onClick = onShare) { Text(stringResource(R.string.import_share_report)) }
        }
    }
}

@Composable
private fun HistoryCard(name: String, createdMs: Long, status: String) {
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(createdMs), ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm"))
    PremiumCard {
        Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(at, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val colors = if (status == "COMMITTED") LedgerTheme.colors.economy else LedgerTheme.colors.neutral
            StatusPill(humanizeStatus(status), colors.container, colors.content)
        }
    }
}

@StringRes
private fun noticeText(notice: ImportNotice): Int = when (notice) {
    ImportNotice.METRIC_ASSUMED -> R.string.import_notice_metric
    ImportNotice.MIXED_CURRENCY -> R.string.import_notice_mixed_currency
    ImportNotice.PURCHASE_PRICE_FOUND -> R.string.import_notice_purchase
}

@StringRes
internal fun skipReason(reason: String?): Int {
    val code = reason.orEmpty().lowercase()
    return when {
        "date:" in code -> R.string.import_skip_date
        code.startsWith("odo:") -> R.string.import_skip_odometer
        code.startsWith("fuel:") -> R.string.import_skip_quantity
        code.startsWith("currency:") -> R.string.import_skip_currency
        else -> R.string.import_skip_unreadable
    }
}

@StringRes
private fun conflictReason(reason: String?): Int = when (reason) {
    "TOMBSTONE_LOCALLY_DELETED" -> R.string.import_conflict_deleted
    "SOURCE_ROW_MODIFIED" -> R.string.import_conflict_changed
    else -> R.string.import_conflict_repeated
}
