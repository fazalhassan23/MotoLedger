package com.personal.vehicleledger.ui.more

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.data.DeletePreview
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.importexport.PdfReportRenderer
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.pvl.domain.*
import com.pvl.domain.report.*
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.WeekFields
import java.util.Locale

@Composable
fun MoreMenuScreen(
    onOpenGarage: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenCalculator: () -> Unit,
    onOpenBackupImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val items = listOf(
        Triple("Garage & Vehicles", Icons.Default.DirectionsCar, onOpenGarage),
        Triple("Reminders & Recurring Costs", Icons.Default.NotificationsActive, onOpenReminders),
        Triple("Analytics & Charts", Icons.Default.Analytics, onOpenAnalytics),
        Triple("Reports (PDF / CSV / Text)", Icons.Default.Description, onOpenReports),
        Triple("Fuel & Range Calculator", Icons.Default.Calculate, onOpenCalculator),
        Triple("Backup, Restore & Fuelio Import", Icons.Default.Backup, onOpenBackupImport),
        Triple("Settings, Providers & Help", Icons.Default.Settings, onOpenSettings),
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items) { (title, icon, action) ->
            OutlinedCard(modifier = Modifier.fillMaxWidth().clickable { action() }) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(14.dp))
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GarageScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<Pair<VehicleEntity, DeletePreview>?>(null) }
    var addTankForVehicle by remember { mutableStateOf<VehicleEntity?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Garage") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = { showAdd = true }) { Icon(Icons.Default.Add, contentDescription = "Add vehicle") } },
            )
        }
    ) { pad ->
        if (state.vehicles.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) {
                EmptyStateCard("No Vehicles", "Create your first vehicle to begin logging.", "Add Vehicle") { showAdd = true }
            }
        } else {
            LazyColumn(modifier = Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.vehicles, key = { it.id }) { v ->
                    val isActive = state.activeVehicle?.id == v.id
                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(v.name + if (v.archived == 1) " (Archived)" else "", fontWeight = FontWeight.Bold)
                                    Text("${v.kind} • ${v.currency} • ${v.distanceUnit} • ${v.timezone}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (isActive) AssistChip(onClick = {}, label = { Text("Active") })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!isActive && v.archived == 0) {
                                    TextButton(onClick = { vm.selectVehicle(v.id) }) { Text("Select") }
                                }
                                TextButton(onClick = { addTankForVehicle = v }) { Text("+ Tank") }
                                TextButton(onClick = { vm.archiveVehicle(v, v.archived == 0) }) { Text(if (v.archived == 0) "Archive" else "Restore") }
                                TextButton(
                                    onClick = {
                                        scope.launch { deleteCandidate = v to vm.container.repo.previewDeleteVehicle(v.id) }
                                    },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                ) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var make by remember { mutableStateOf("") }
        var model by remember { mutableStateOf("") }
        var currency by remember { mutableStateOf(state.prefs.defaultCurrency) }
        var distUnit by remember { mutableStateOf(DistanceUnit.valueOf(state.prefs.defaultDistanceUnit)) }
        var fuelFam by remember { mutableStateOf(FuelFamily.PETROL) }
        var capText by remember { mutableStateOf("45") }
        var resText by remember { mutableStateOf("5") }
        var initOdo by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Vehicle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Vehicle Name") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = make, onValueChange = { make = it }, label = { Text("Make (opt)") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model (opt)") }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = currency, onValueChange = { currency = it.uppercase().take(3) }, label = { Text("Currency") }, modifier = Modifier.weight(1f))
                        FilterChip(selected = distUnit == DistanceUnit.KM, onClick = { distUnit = if (distUnit == DistanceUnit.KM) DistanceUnit.MI else DistanceUnit.KM }, label = { Text(distUnit.label) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(FuelFamily.PETROL, FuelFamily.DIESEL, FuelFamily.CNG, FuelFamily.ELECTRIC).forEach { ff ->
                            FilterChip(selected = fuelFam == ff, onClick = { fuelFam = ff }, label = { Text(ff.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = capText, onValueChange = { capText = it }, label = { Text("Tank Capacity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = resText, onValueChange = { resText = it }, label = { Text("Reserve") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = initOdo, onValueChange = { initOdo = it }, label = { Text("Initial Odometer (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.addVehicle(name, "CAR", make, model, null, null, null, currency, distUnit, fuelFam, capText.toDecimalOrNull(), resText.toDecimalOrNull(), initOdo.toDecimalOrNull())
                    showAdd = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }

    addTankForVehicle?.let { v ->
        var tName by remember { mutableStateOf("Secondary Tank") }
        var ff by remember { mutableStateOf(FuelFamily.CNG) }
        var cap by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addTankForVehicle = null },
            title = { Text("Add Tank to ${v.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tName, onValueChange = { tName = it }, label = { Text("Tank Name") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(FuelFamily.CNG, FuelFamily.PETROL, FuelFamily.LPG, FuelFamily.ELECTRIC).forEach { f ->
                            FilterChip(selected = ff == f, onClick = { ff = f }, label = { Text(f.label) })
                        }
                    }
                    OutlinedTextField(value = cap, onValueChange = { cap = it }, label = { Text("Capacity (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(onClick = { vm.addSecondTank(v.id, tName, ff, cap.toDecimalOrNull(), null); addTankForVehicle = null }) { Text("Add Tank") }
            },
            dismissButton = { TextButton(onClick = { addTankForVehicle = null }) { Text("Cancel") } },
        )
    }

    deleteCandidate?.let { (v, prev) ->
        ConfirmDialog(
            title = "Delete ${v.name}?",
            body = "This will permanently delete ${prev.fuelCount} fuel entries, ${prev.costCount} costs, ${prev.reminderCount} reminders, and ${prev.tripCount} trips. Consider backing up first.",
            confirmText = "Delete Permanently",
            destructive = true,
            onConfirm = { vm.deleteVehicle(v.id); deleteCandidate = null },
            onDismiss = { deleteCandidate = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    val active = state.activeVehicle
    var tab by remember { mutableIntStateOf(0) }
    var showAddRem by remember { mutableStateOf(false) }
    var showAddTemplate by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reminders & Recurring") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { if (tab == 0) showAddRem = true else showAddTemplate = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add")
                    }
                },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { EmptyStateCard("No Active Vehicle", "Select a vehicle first.") }
            return@Scaffold
        }
        val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)

        Column(modifier = Modifier.padding(pad).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Reminders (${state.reminders.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Recurring (${state.templates.size})") })
            }
            if (tab == 0) {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.reminders, key = { it.id }) { r ->
                        val spec = ReminderSpec(r.dueDate?.let(LocalDate::parse), r.dueOdoM, r.warningDays, r.warningDistanceM, r.anchorDate?.let(LocalDate::parse), r.anchorOdoM, r.repeatMonths, r.repeatDistanceM)
                        val st = Reminders.evaluate(spec, today, state.latestOdoM)
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(r.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    AssistChip(onClick = {}, label = { Text("${r.status} • ${st.severity.name}") })
                                }
                                r.dueDate?.let { Text("Due date: $it (${st.daysRemaining ?: "-"} days)", style = MaterialTheme.typography.bodySmall) }
                                r.dueOdoM?.let {
                                    val remStr = st.distanceRemainingM?.let { rem -> formatDistance(rem, distUnit) } ?: "Odometer unknown"
                                    Text("Due odo: ${formatDistance(it, distUnit)} ($remStr)", style = MaterialTheme.typography.bodySmall)
                                }
                                st.progress?.let { p -> LinearProgressIndicator(progress = { p.toFloat() }, modifier = Modifier.fillMaxWidth()) }
                                if (r.status == "ACTIVE" || r.status == "UNRESOLVED") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { vm.completeReminder(r.id, createCostDraft = true) }) { Text("Complete + Draft") }
                                        OutlinedButton(onClick = { vm.completeReminder(r.id, createCostDraft = false) }) { Text("Complete") }
                                        TextButton(onClick = { vm.snoozeReminder(r) }) { Text("Snooze 3d") }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.templates, key = { it.id }) { t ->
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${t.title} (${t.status})", fontWeight = FontWeight.SemiBold)
                                Text("Expected: ${formatMoney(t.amountDecimal, t.currency, state.prefs.privacyMode)} • Next: ${t.nextDate ?: t.anchorDate}", style = MaterialTheme.typography.bodySmall)
                                Text("Forecast templates are excluded from actual spending until posted.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(onClick = { vm.postTemplateNow(t) }) { Text("Post Next Occurrence") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddRem && active != null) {
        var title by remember { mutableStateOf("") }
        var dueDateText by remember { mutableStateOf(today.plusMonths(3).toString()) }
        var dueOdoText by remember { mutableStateOf("") }
        var repMonths by remember { mutableStateOf("6") }
        var repKm by remember { mutableStateOf("") }
        val du = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)

        AlertDialog(
            onDismissRequest = { showAddRem = false },
            title = { Text("New Reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title (e.g. Oil & Filter)") })
                    OutlinedTextField(value = dueDateText, onValueChange = { dueDateText = it }, label = { Text("Due Date (YYYY-MM-DD, opt)") })
                    OutlinedTextField(value = dueOdoText, onValueChange = { dueOdoText = it }, label = { Text("Due Odometer (${du.label}, opt)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = repMonths, onValueChange = { repMonths = it }, label = { Text("Repeat months") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repKm, onValueChange = { repKm = it }, label = { Text("Repeat ${du.label}") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val d = dueDateText.trim().ifEmpty { null }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    val odo = dueOdoText.toDecimalOrNull()?.let { du.toMetres(it) }
                    val rDist = repKm.toDecimalOrNull()?.let { du.toMetres(it) }
                    vm.saveReminder(active.id, title, d, odo, repMonths.toIntOrNull(), rDist, 7, 500_000L, null)
                    showAddRem = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddRem = false }) { Text("Cancel") } },
        )
    }

    if (showAddTemplate && active != null) {
        var title by remember { mutableStateOf("") }
        var amt by remember { mutableStateOf("") }
        var months by remember { mutableStateOf("1") }
        var anchor by remember { mutableStateOf(today.toString()) }
        var autoPost by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAddTemplate = false },
            title = { Text("New Recurring Cost") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
                    OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Expected Amount (${active.currency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = anchor, onValueChange = { anchor = it }, label = { Text("Anchor Date (YYYY-MM-DD)") })
                    OutlinedTextField(value = months, onValueChange = { months = it }, label = { Text("Repeat Months") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = autoPost, onCheckedChange = { autoPost = it })
                        Text("Auto-post on due date (off = draft)")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cat = state.costCategories.firstOrNull()?.id ?: "cat_other"
                    val aDate = runCatching { LocalDate.parse(anchor) }.getOrDefault(today)
                    vm.saveRecurringTemplate(active.id, cat, title, amt.toDecimalOrNull(), active.currency, Direction.EXPENSE, aDate, months.toIntOrNull(), null, autoPost)
                    showAddTemplate = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddTemplate = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(state: MainUiState, onBack: () -> Unit) {
    val active = state.activeVehicle
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Analytics & Charts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { EmptyStateCard("No Active Vehicle", "Select a vehicle to view analytics.") }
            return@Scaffold
        }
        val tank = state.tanks.firstOrNull()
        val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
        val fuelRecs = state.fuels.mapNotNull { f ->
            val ym = runCatching { YearMonth.parse(f.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            FuelRecord(ym, f.currency, f.paidDecimal?.toDecimalOrNull(), f.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO, QuantityUnit.L, f.unitPriceDecimal?.toDecimalOrNull())
        }
        val costRecs = state.costs.filter { it.status == "ACTUAL" }.mapNotNull { c ->
            val ym = runCatching { YearMonth.parse(c.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            CostRecord(ym, c.currency, c.amountDecimal?.toDecimalOrNull(), Direction.valueOf(c.direction), c.categoryId)
        }
        val byMonth = Analytics.byCurrencyMonth(fuelRecs, costRecs)[active.currency].orEmpty()
        val totals = Analytics.totals(byMonth)
        val econPts = state.segments.filter { it.quality == SegmentQuality.MEASURED.name && it.consumedDecimal != null }.mapIndexedNotNull { i, s ->
            Economy.compute(s.distanceM, BigDecimal(s.consumedDecimal), econUnit)?.let { ChartPoint("#${i + 1}", it.toDouble()) }
        }
        val spendPts = byMonth.entries.map { (m, b) -> ChartPoint(m.toString(), b.gross.toDouble()) }
        val pricePts = state.fuels.reversed().mapNotNull { f ->
            f.unitPriceDecimal?.toDecimalOrNull()?.let { ChartPoint(f.localDatetime.take(10), it.toDouble()) }
        }

        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("All-Time Totals (${active.currency})", fontWeight = FontWeight.SemiBold)
                    Text("Fuel fills: ${state.fuels.size}")
                    Text("Fuel spend: ${formatMoney(totals.fuel.plain(), active.currency, state.prefs.privacyMode)}")
                    Text("Other expenses: ${formatMoney(totals.expense.plain(), active.currency, state.prefs.privacyMode)}")
                    Text("Income: ${formatMoney(totals.income.plain(), active.currency, state.prefs.privacyMode)}")
                    Text("Net spend: ${formatMoney(totals.net.plain(), active.currency, state.prefs.privacyMode)}", fontWeight = FontWeight.Bold)
                    if (totals.unknownCount > 0) Text("Rows with unknown amount: ${totals.unknownCount}", style = MaterialTheme.typography.bodySmall)
                }
            }
            ChartWithTableToggle("Fuel Economy History", econUnit.label, econPts)
            ChartWithTableToggle("Monthly Gross Spending", active.currency, spendPts, isBar = true)
            ChartWithTableToggle("Fuel Unit Price Trend", "${active.currency}/unit", pricePts)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(state: MainUiState, onBack: () -> Unit) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(ReportType.SELLER) }
    var sellerIncludeVin by remember { mutableStateOf(false) }
    var sellerIncludePrices by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reports") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { EmptyStateCard("No Active Vehicle", "Select a vehicle to generate reports.") }
            return@Scaffold
        }
        val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
        val econUnit = state.tanks.firstOrNull()?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
        val odoById = remember(state.odoObservations) { state.odoObservations.associateBy { it.id } }
        val catById = remember(state.costCategories) { state.costCategories.associateBy { it.id } }
        val tripCatById = remember(state.tripCategories) { state.tripCategories.associateBy { it.id } }
        val wf = WeekFields.of(Locale.getDefault())

        val dataset = remember(state, active) {
            ReportDataset(
                vehicleName = active.name,
                makeModelYear = listOfNotNull(active.make, active.model, active.modelYear?.toString()).joinToString(" ").ifEmpty { null },
                vin = active.vin,
                plate = active.plate,
                insuranceRef = active.insuranceRef,
                currency = active.currency,
                distanceUnit = distUnit,
                economyUnit = econUnit,
                dateRangeLabel = "All Recorded History",
                generatedOn = LocalDate.now(),
                fuels = state.fuels.map { f ->
                    ReportFuelItem(
                        date = f.localDatetime.take(10),
                        odoDisplay = odoById[f.odoId]?.let { formatDistance(it.logicalM, distUnit) } ?: "-",
                        quantity = f.originalQuantity.toDecimalOrNull() ?: BigDecimal.ZERO,
                        unit = runCatching { QuantityUnit.valueOf(f.originalUnit) }.getOrDefault(QuantityUnit.L),
                        paid = f.paidDecimal?.toDecimalOrNull(),
                        currency = f.currency,
                        fillKind = f.fillKind,
                        station = f.stationLabel,
                        notes = f.notes,
                    )
                },
                segments = state.segments.map { s ->
                    ConsumptionSegment(s.startFuelId, s.endFuelId, 0, s.distanceM, s.distanceM, s.consumedDecimal?.toDecimalOrNull(), SegmentQuality.valueOf(s.quality), s.reason, s.costEstimateDecimal?.toDecimalOrNull(), s.currency, s.priceModel)
                },
                costs = state.costs.filter { it.status == "ACTUAL" }.map { c ->
                    ReportCostItem(
                        date = c.localDatetime.take(10),
                        title = c.title,
                        category = catById[c.categoryId]?.name ?: "Other",
                        amount = c.amountDecimal?.toDecimalOrNull(),
                        currency = c.currency,
                        direction = Direction.valueOf(c.direction),
                        odoDisplay = c.odoId?.let { odoById[it] }?.let { formatDistance(it.logicalM, distUnit) },
                        notes = c.notes,
                    )
                },
                trips = state.trips.map { t ->
                    val d = runCatching { LocalDate.parse(t.startLocal.take(10)) }.getOrNull()
                    val wk = d?.let { "${it.get(wf.weekBasedYear())}-W${"%02d".format(it.get(wf.weekOfWeekBasedYear()))}" } ?: "Unknown"
                    ReportTripItem(
                        date = t.startLocal.take(10),
                        weekKey = wk,
                        category = t.categoryId?.let { tripCatById[it]?.name } ?: "Unclassified",
                        distanceM = t.distanceM,
                        activeDurationMs = t.activeDurationMs,
                        startLabel = t.startLabel,
                        endLabel = t.endLabel,
                        estimateAmount = t.estimateDecimal?.toDecimalOrNull(),
                        currency = t.currency,
                        notes = t.notes,
                    )
                },
                fuelRecordsForAnalytics = state.fuels.mapNotNull { f ->
                    val ym = runCatching { YearMonth.parse(f.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
                    FuelRecord(ym, f.currency, f.paidDecimal?.toDecimalOrNull(), f.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO, QuantityUnit.L, f.unitPriceDecimal?.toDecimalOrNull())
                },
                costRecordsForAnalytics = state.costs.filter { it.status == "ACTUAL" }.mapNotNull { c ->
                    val ym = runCatching { YearMonth.parse(c.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
                    CostRecord(ym, c.currency, c.amountDecimal?.toDecimalOrNull(), Direction.valueOf(c.direction), catById[c.categoryId]?.name ?: "Other")
                },
            )
        }

        val doc = remember(selectedType, dataset, sellerIncludeVin, sellerIncludePrices) {
            ReportBuilder.build(selectedType, dataset, CustomReportOptions(includeVinPlate = sellerIncludeVin, includePricesOnSeller = sellerIncludePrices))
        }
        val previewText = remember(doc) { ReportBuilder.toPlainText(doc) }

        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReportType.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { rt ->
                        FilterChip(selected = selectedType == rt, onClick = { selectedType = rt }, label = { Text(rt.title, maxLines = 1) }, modifier = Modifier.weight(1f))
                    }
                }
            }

            if (selectedType == ReportType.SELLER) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = sellerIncludeVin, onCheckedChange = { sellerIncludeVin = it })
                    Text("Include VIN/Plate", modifier = Modifier.weight(1f))
                    Checkbox(checked = sellerIncludePrices, onCheckedChange = { sellerIncludePrices = it })
                    Text("Include Prices")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = {
                    val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "${selectedType.name.lowercase()}.pdf", "application/pdf") { out ->
                        PdfReportRenderer.render(doc, out)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share PDF Report"))
                }, modifier = Modifier.weight(1f)) { Text("Share PDF") }

                OutlinedButton(onClick = {
                    val csv = ReportBuilder.toCsv(doc, spreadsheetSafe = true)
                    val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "${selectedType.name.lowercase()}.csv", "text/csv") { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                    context.startActivity(Intent.createChooser(intent, "Share CSV"))
                }, modifier = Modifier.weight(1f)) { Text("Share CSV") }
            }

            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Text(previewText, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorScreen(state: MainUiState, onBack: () -> Unit) {
    val active = state.activeVehicle
    val tank = state.tanks.firstOrNull()
    val currency = active?.currency ?: state.prefs.defaultCurrency
    val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L

    var mode by remember { mutableIntStateOf(0) } // 0=Trip Cost/Fuel, 1=Range, 2=Efficiency
    var distKm by remember { mutableStateOf("300") }
    var economy by remember { mutableStateOf("12.5") }
    var unitPrice by remember { mutableStateOf("125") }
    var qty by remember { mutableStateOf("24") }
    var level by remember { mutableStateOf(tank?.capacityDecimal ?: "40") }
    var reserve by remember { mutableStateOf(tank?.reserveDecimal ?: "5") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fuel Calculator") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Trip Fuel & Cost") })
                FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("Range") })
                FilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text("Efficiency") })
            }

            if (mode == 0) {
                OutlinedTextField(value = distKm, onValueChange = { distKm = it }, label = { Text("Distance (km)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = economy, onValueChange = { economy = it }, label = { Text("Economy (${econUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = unitPrice, onValueChange = { unitPrice = it }, label = { Text("Unit Price ($currency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                val d = distKm.toDecimalOrNull(); val e = economy.toDecimalOrNull(); val p = unitPrice.toDecimalOrNull()
                if (d != null && e != null) {
                    when (val res = TripCalculator.required(d, e, econUnit, p)) {
                        is DomainResult.Ok -> ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text("Required Fuel: ${res.value.quantity.setScale(2, RoundingMode.HALF_EVEN).plain()}", fontWeight = FontWeight.Bold)
                                res.value.cost?.let { Text("Estimated Cost: ${it.setScale(2, RoundingMode.HALF_EVEN).plain()} $currency") }
                            }
                        }
                        is DomainResult.Err -> Text(res.error.describe(), color = MaterialTheme.colorScheme.error)
                    }
                }
            } else if (mode == 1) {
                OutlinedTextField(value = level, onValueChange = { level = it }, label = { Text("Current Fuel Level") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = reserve, onValueChange = { reserve = it }, label = { Text("Usable Reserve") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = economy, onValueChange = { economy = it }, label = { Text("Economy (${econUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                val lv = level.toDecimalOrNull(); val rv = reserve.toDecimalOrNull(); val e = economy.toDecimalOrNull()
                if (lv != null && e != null) {
                    when (val res = TripCalculator.rangeKm(lv, rv, e, econUnit)) {
                        is DomainResult.Ok -> ElevatedCard(Modifier.fillMaxWidth()) {
                            Text("Usable Range: ${res.value.setScale(1, RoundingMode.HALF_EVEN).plain()} km", modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Bold)
                        }
                        is DomainResult.Err -> Text(res.error.describe(), color = MaterialTheme.colorScheme.error)
                    }
                }
            } else {
                OutlinedTextField(value = distKm, onValueChange = { distKm = it }, label = { Text("Distance (km)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Fuel Used") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                val d = distKm.toDecimalOrNull(); val q = qty.toDecimalOrNull()
                if (d != null && q != null) {
                    when (val res = TripCalculator.efficiency(d, q, econUnit)) {
                        is DomainResult.Ok -> ElevatedCard(Modifier.fillMaxWidth()) {
                            Text("Efficiency: ${res.value.setScale(2, RoundingMode.HALF_EVEN).plain()} ${econUnit.label}", modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Bold)
                        }
                        is DomainResult.Err -> Text(res.error.describe(), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
