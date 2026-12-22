package com.personal.vehicleledger.ui.more

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.DeletePreview
import com.personal.vehicleledger.data.db.AttachmentEntity
import com.personal.vehicleledger.data.db.MediaEntity
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.importexport.PdfReportRenderer
import com.personal.vehicleledger.importexport.SelectiveExporter
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.CameraScannerDialog
import com.personal.vehicleledger.ui.components.ChartPoint
import com.personal.vehicleledger.ui.components.ChartWithTableToggle
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.MediaLightboxDialog
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.ScanMode
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.VehicleSwitcherBar
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.components.vehicleIconForKind
import com.personal.vehicleledger.ui.components.TcoDonutChart
import com.personal.vehicleledger.ui.components.TcoStackedMonthlyBarChart
import com.personal.vehicleledger.ui.components.TcoUnitEconomicsCard
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.MaintenancePresets
import com.pvl.domain.VehiclePresetType
import com.pvl.domain.*
import com.pvl.domain.report.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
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
    val groups = listOf(
        "Fleet & Maintenance" to listOf(
            MoreMenuRow(stringResource(R.string.more_garage), "Vehicles, fuel tanks, archive", Icons.Default.DirectionsCar, PvlBrandColors.OdoBlueBg, PvlBrandColors.OdoBlueFg, onOpenGarage),
            MoreMenuRow(stringResource(R.string.more_reminders), "Service alerts and repeating costs", Icons.Default.NotificationsActive, PvlBrandColors.FuelPeachBg, PvlBrandColors.FuelPeachFg, onOpenReminders),
        ),
        "Insights & Exports" to listOf(
            MoreMenuRow(stringResource(R.string.more_analytics), "Economy trends, spend and price charts", Icons.Default.Analytics, PvlBrandColors.EconGreenBg, PvlBrandColors.EconGreenFg, onOpenAnalytics),
            MoreMenuRow(stringResource(R.string.more_reports), "Seller packet, tax logs and summaries", Icons.Default.Description, PvlBrandColors.ExpenseVioletBg, PvlBrandColors.ExpenseVioletFg, onOpenReports),
            MoreMenuRow(stringResource(R.string.more_calculator), "Trip budget, range and consumption math", Icons.Default.Calculate, PvlBrandColors.ServiceStoneBg, PvlBrandColors.ServiceStoneFg, onOpenCalculator),
        ),
        "Backup & Preferences" to listOf(
            MoreMenuRow(stringResource(R.string.more_backup), "Migrate archives and encrypted backups", Icons.Default.Backup, PvlBrandColors.OdoBlueBg, PvlBrandColors.OdoBlueFg, onOpenBackupImport),
            MoreMenuRow(stringResource(R.string.more_settings), "Appearance, language and API status", Icons.Default.Settings, PvlBrandColors.ServiceStoneBg, PvlBrandColors.ServiceStoneFg, onOpenSettings),
        ),
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.more_header_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.more_header_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(groups) { (groupTitle, rows) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(groupTitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PremiumCard {
                    rows.forEachIndexed { idx, row ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { row.onClick() }.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconSquircle(row.icon, row.bg, row.fg)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(row.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(row.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private data class MoreMenuRow(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val bg: Color,
    val fg: Color,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GarageScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var editVehicle by remember { mutableStateOf<VehicleEntity?>(null) }
    var editTank by remember { mutableStateOf<TankEntity?>(null) }
    var deleteCandidate by remember { mutableStateOf<Pair<VehicleEntity, DeletePreview>?>(null) }
    var addTankForVehicle by remember { mutableStateOf<VehicleEntity?>(null) }
    var gloveboxVehicle by remember { mutableStateOf<VehicleEntity?>(null) }
    val scope = rememberCoroutineScope()
    val allTanks by produceState<List<TankEntity>>(emptyList(), state.vehicles, state.tanks, vm) {
        value = state.vehicles.flatMap { vm.container.db.vehicleDao().getTanks(it.id) }
    }
    val tanksByVehicle = remember(allTanks) { allTanks.groupBy { it.vehicleId } }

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
            LazyColumn(modifier = Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.vehicles, key = { it.id }) { v ->
                    val isActive = state.activeVehicle?.id == v.id
                    PremiumCard(
                        borderColor = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                        onClick = if (!isActive && v.archived == 0) ({ vm.selectVehicle(v.id) }) else null,
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconSquircle(
                                    icon = vehicleIconForKind(v.kind),
                                    backgroundColor = if (isActive) PvlBrandColors.FuelPeachBg else PvlBrandColors.ServiceStoneBg,
                                    iconTint = if (isActive) PvlBrandColors.FuelPeachFg else PvlBrandColors.ServiceStoneFg,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(v.name + if (v.archived == 1) " (Archived)" else "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("${v.kind} • ${v.currency} • ${v.distanceUnit} • ${v.timezone}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    listOfNotNull(v.make, v.model, v.modelYear?.toString(), v.plate).takeIf { it.isNotEmpty() }?.let {
                                        Text(it.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (isActive) {
                                    StatusPill("Active", PvlBrandColors.EconGreenBg, PvlBrandColors.EconGreenFg)
                                }
                            }
                            val vTanks = tanksByVehicle[v.id].orEmpty()
                            if (vTanks.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    vTanks.forEach { t ->
                                        val econLbl = runCatching { EconomyUnit.valueOf(t.economyUnit).label }.getOrDefault(t.economyUnit)
                                        AssistChip(
                                            onClick = { editTank = t },
                                            label = { Text("${t.name}: ${t.fuelFamily} • $econLbl", style = MaterialTheme.typography.labelSmall) },
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (!isActive && v.archived == 0) {
                                    FilledTonalButton(
                                        onClick = { vm.selectVehicle(v.id) },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    ) { Text("Select") }
                                }
                                TextButton(onClick = { editVehicle = v }) { Text("Edit") }
                                TextButton(onClick = { addTankForVehicle = v }) { Text("+ Tank") }
                                TextButton(onClick = { gloveboxVehicle = v }) { Text("Glovebox") }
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
        var kind by remember { mutableStateOf("CAR") }
        var make by remember { mutableStateOf("") }
        var model by remember { mutableStateOf("") }
        var currency by remember { mutableStateOf(state.prefs.defaultCurrency) }
        var distUnit by remember { mutableStateOf(DistanceUnit.valueOf(state.prefs.defaultDistanceUnit)) }
        var fuelFam by remember { mutableStateOf(FuelFamily.PETROL) }
        var capText by remember { mutableStateOf("45") }
        var capEdited by remember { mutableStateOf(false) }
        var resText by remember { mutableStateOf("5") }
        var initOdo by remember { mutableStateOf("") }
        var purchasePriceText by remember { mutableStateOf("") }
        var purchaseDateText by remember { mutableStateOf("") }
        var resaleText by remember { mutableStateOf("") }
        var dialogErr by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Vehicle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    OutlinedTextField(value = name, onValueChange = { name = it; dialogErr = null }, label = { Text("Vehicle Name") })
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CAR", "MOTORCYCLE", "SCOOTER").forEach { k ->
                            FilterChip(
                                selected = kind == k,
                                onClick = {
                                    kind = k
                                    if (!capEdited) {
                                        capText = when (k) {
                                            "MOTORCYCLE" -> "12"
                                            "SCOOTER" -> "5.5"
                                            else -> "45"
                                        }
                                    }
                                },
                                label = { Text(k) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = make, onValueChange = { make = it }, label = { Text("Make (opt)") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model (opt)") }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = currency, onValueChange = { currency = it.uppercase().take(3) }, label = { Text("Currency") }, modifier = Modifier.weight(1f))
                        FilterChip(selected = distUnit == DistanceUnit.KM, onClick = { distUnit = if (distUnit == DistanceUnit.KM) DistanceUnit.MI else DistanceUnit.KM }, label = { Text(distUnit.label) })
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(FuelFamily.PETROL, FuelFamily.OCTANE, FuelFamily.DIESEL, FuelFamily.CNG, FuelFamily.LPG, FuelFamily.ELECTRIC).forEach { ff ->
                            FilterChip(selected = fuelFam == ff, onClick = { fuelFam = ff }, label = { Text(ff.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = capText, onValueChange = { capText = it; capEdited = true }, label = { Text("Tank Capacity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = resText, onValueChange = { resText = it }, label = { Text("Reserve") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = initOdo, onValueChange = { initOdo = it }, label = { Text("Initial Odometer (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = purchasePriceText, onValueChange = { purchasePriceText = it }, label = { Text("Purchase Price") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = resaleText, onValueChange = { resaleText = it }, label = { Text("Est. Resale") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    com.personal.vehicleledger.ui.components.DatePickerField(
                        label = "Purchase Date (opt)",
                        value = purchaseDateText,
                        onValueChange = { purchaseDateText = it; dialogErr = null },
                        optional = true,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsedDate = if (purchaseDateText.isBlank()) null else runCatching { LocalDate.parse(purchaseDateText.trim()) }.getOrNull()
                    if (purchaseDateText.isNotBlank() && parsedDate == null) {
                        dialogErr = "Invalid purchase date (use YYYY-MM-DD or tap calendar)."
                        return@Button
                    }
                    vm.addVehicle(
                        name, kind, make, model, null, null, null, currency, distUnit, fuelFam,
                        capText.toDecimalOrNull(), resText.toDecimalOrNull(), initOdo.toDecimalOrNull(),
                        purchasePriceText.toDecimalOrNull(), parsedDate?.toString(), resaleText.toDecimalOrNull(),
                    )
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

    editVehicle?.let { v ->
        var name by remember(v) { mutableStateOf(v.name) }
        var kind by remember(v) { mutableStateOf(v.kind) }
        var make by remember(v) { mutableStateOf(v.make ?: "") }
        var model by remember(v) { mutableStateOf(v.model ?: "") }
        var yearText by remember(v) { mutableStateOf(v.modelYear?.toString() ?: "") }
        var plate by remember(v) { mutableStateOf(v.plate ?: "") }
        var vin by remember(v) { mutableStateOf(v.vin ?: "") }
        var insurance by remember(v) { mutableStateOf(v.insuranceRef ?: "") }
        var purchasePriceText by remember(v) { mutableStateOf(v.purchasePriceDecimal ?: "") }
        var purchaseDateText by remember(v) { mutableStateOf(v.purchaseDate ?: "") }
        var resaleText by remember(v) { mutableStateOf(v.resaleValueDecimal ?: "") }
        var dialogErr by remember(v) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editVehicle = null },
            title = { Text("Edit Vehicle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    OutlinedTextField(value = name, onValueChange = { name = it; dialogErr = null }, label = { Text("Vehicle Name") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CAR", "SCOOTER", "MOTORCYCLE").forEach { k ->
                            FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = make, onValueChange = { make = it }, label = { Text("Make") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = yearText, onValueChange = { yearText = it }, label = { Text("Year") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = plate, onValueChange = { plate = it }, label = { Text("Plate") }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = vin, onValueChange = { vin = it }, label = { Text("VIN (optional)") })
                    OutlinedTextField(value = insurance, onValueChange = { insurance = it }, label = { Text("Insurance Ref (optional)") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = purchasePriceText, onValueChange = { purchasePriceText = it }, label = { Text("Purchase Price") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = resaleText, onValueChange = { resaleText = it }, label = { Text("Est. Resale") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    com.personal.vehicleledger.ui.components.DatePickerField(
                        label = "Purchase Date (opt)",
                        value = purchaseDateText,
                        onValueChange = { purchaseDateText = it; dialogErr = null },
                        optional = true,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsedDate = if (purchaseDateText.isBlank()) null else runCatching { LocalDate.parse(purchaseDateText.trim()) }.getOrNull()
                    if (purchaseDateText.isNotBlank() && parsedDate == null) {
                        dialogErr = "Invalid purchase date (use YYYY-MM-DD or tap calendar)."
                        return@Button
                    }
                    vm.updateVehicle(
                        v, name, kind, make, model, yearText.toIntOrNull(), vin, plate, insurance,
                        purchasePriceText.toDecimalOrNull(), parsedDate?.toString(), resaleText.toDecimalOrNull(),
                    )
                    editVehicle = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editVehicle = null }) { Text("Cancel") } },
        )
    }

    editTank?.let { t ->
        val dim = runCatching { Dimension.valueOf(t.dimension) }.getOrDefault(Dimension.VOLUME)
        val allowedQty = QuantityUnit.forDimension(dim)
        val allowedEcon = EconomyUnit.forDimension(dim)
        var tName by remember(t) { mutableStateOf(t.name) }
        var dispUnit by remember(t) { mutableStateOf(runCatching { QuantityUnit.valueOf(t.displayUnit) }.getOrDefault(allowedQty.first())) }
        var econUnit by remember(t) { mutableStateOf(runCatching { EconomyUnit.valueOf(t.economyUnit) }.getOrDefault(EconomyUnit.defaultFor(dim))) }
        var cap by remember(t) { mutableStateOf(t.capacityDecimal ?: "") }
        var res by remember(t) { mutableStateOf(t.reserveDecimal ?: "") }
        AlertDialog(
            onDismissRequest = { editTank = null },
            title = { Text("Edit Tank (${t.fuelFamily})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(value = tName, onValueChange = { tName = it }, label = { Text("Tank Name") })
                    Text("Quantity Unit", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        allowedQty.forEach { u ->
                            FilterChip(selected = dispUnit == u, onClick = { dispUnit = u }, label = { Text(u.label) })
                        }
                    }
                    Text("Economy Unit", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        allowedEcon.forEach { eu ->
                            FilterChip(selected = econUnit == eu, onClick = { econUnit = eu }, label = { Text(eu.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = cap, onValueChange = { cap = it }, label = { Text("Capacity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = res, onValueChange = { res = it }, label = { Text("Reserve") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.updateTank(t, tName, dispUnit, econUnit, cap.toDecimalOrNull(), res.toDecimalOrNull())
                    editTank = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editTank = null }) { Text("Cancel") } },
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

    gloveboxVehicle?.let { v ->
        VehicleGloveboxDialog(vm = vm, vehicle = v, onDismiss = { gloveboxVehicle = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VehicleGloveboxDialog(
    vm: MainViewModel,
    vehicle: VehicleEntity,
    onDismiss: () -> Unit,
) {
    val attachments by remember(vehicle.id) {
        vm.container.db.mediaDao().observeForVehicle(vehicle.id)
    }.collectAsState(initial = emptyList())

    var loadedDocs by remember { mutableStateOf<List<Triple<AttachmentEntity, MediaEntity, Bitmap?>>>(emptyList()) }
    LaunchedEffect(attachments) {
        if (attachments.isEmpty()) {
            loadedDocs = emptyList()
            return@LaunchedEffect
        }
        loadedDocs = withContext(Dispatchers.IO) {
            val mediaMap = vm.container.db.mediaDao().getMediaByIds(attachments.map { it.mediaId }.distinct()).associateBy { it.id }
            attachments.mapNotNull { att ->
                val m = mediaMap[att.mediaId] ?: return@mapNotNull null
                val bmp = vm.container.mediaStore.loadBoundedThumbnail(m.relativePath, maxDimPx = 512)
                Triple(att, m, bmp)
            }
        }
    }

    val roles = remember { listOf("REGISTRATION", "TAX_TOKEN", "FITNESS", "INSURANCE", "PERMIT", "WARRANTY", "OTHER") }
    var selectedRole by remember { mutableStateOf("REGISTRATION") }
    var caption by remember { mutableStateOf("") }
    var trackExpiry by remember { mutableStateOf(false) }
    var expiryDate by remember { mutableStateOf(LocalDate.now().plusYears(1)) }
    var showExpiryPicker by remember { mutableStateOf(false) }
    var stagedUri by remember { mutableStateOf<Uri?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var activeLightbox by remember { mutableStateOf<Pair<AttachmentEntity, MediaEntity>?>(null) }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) stagedUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${vehicle.name} Glovebox") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Store vehicle papers offline (Registration, Tax Token, Fitness, Insurance) with optional renewal reminders.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    roles.forEach { role ->
                        FilterChip(
                            selected = selectedRole == role,
                            onClick = { selectedRole = role },
                            label = { Text(role.replace('_', ' '), style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    label = { Text("Document Ref / Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = trackExpiry, onCheckedChange = { trackExpiry = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Set expiry reminder", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    if (trackExpiry) {
                        TextButton(onClick = { showExpiryPicker = true }) {
                            Text(expiryDate.toString())
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showScanner = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Camera")
                    }
                    OutlinedButton(onClick = { galleryPicker.launch("image/*") }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Gallery")
                    }
                }
                if (stagedUri != null) {
                    Button(
                        onClick = {
                            val uri = stagedUri ?: return@Button
                            vm.addVehicleDocument(vehicle.id, uri, selectedRole, caption, if (trackExpiry) expiryDate else null)
                            stagedUri = null
                            caption = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save Document to Glovebox") }
                }

                if (loadedDocs.isEmpty()) {
                    Text("No documents saved yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    HorizontalDivider()
                    Text("Saved Papers (${loadedDocs.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    loadedDocs.forEach { (att, media, bmp) ->
                        OutlinedCard(
                            onClick = { activeLightbox = att to media },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = att.caption ?: att.role,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                                    )
                                } else {
                                    IconSquircle(Icons.Default.Description, PvlBrandColors.ServiceStoneBg, PvlBrandColors.ServiceStoneFg)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(att.caption ?: att.role.replace('_', ' '), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text("${att.role.replace('_', ' ')} • ${(media.byteLength / 1024).coerceAtLeast(1)} KB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ZoomIn, contentDescription = "Open document")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )

    if (showScanner) {
        CameraScannerDialog(
            mode = ScanMode.RECEIPT_PUMP,
            stagingDir = vm.container.mediaStore.stagingDir,
            onCaptured = { uri -> stagedUri = uri; showScanner = false },
            onDismiss = { showScanner = false },
        )
    }

    if (showExpiryPicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = expiryDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showExpiryPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        expiryDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showExpiryPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showExpiryPicker = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }

    activeLightbox?.let { (att, media) ->
        MediaLightboxDialog(vm = vm, attachment = att, media = media, onDismiss = { activeLightbox = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var showAddRem by remember { mutableStateOf(false) }
    var showAddTemplate by remember { mutableStateOf(false) }
    var logServiceReminder by remember { mutableStateOf<com.personal.vehicleledger.data.db.ReminderEntity?>(null) }
    var completeOnlyReminder by remember { mutableStateOf<com.personal.vehicleledger.data.db.ReminderEntity?>(null) }
    var undoLinkedCostReminder by remember { mutableStateOf<com.personal.vehicleledger.data.db.ReminderEntity?>(null) }
    var editReminder by remember { mutableStateOf<com.personal.vehicleledger.data.db.ReminderEntity?>(null) }
    var deleteReminder by remember { mutableStateOf<com.personal.vehicleledger.data.db.ReminderEntity?>(null) }
    var editTemplate by remember { mutableStateOf<com.personal.vehicleledger.data.db.CostTemplateEntity?>(null) }
    var deleteTemplate by remember { mutableStateOf<com.personal.vehicleledger.data.db.CostTemplateEntity?>(null) }
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()

    var notifGranted by remember {
        mutableStateOf(
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    val notifPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
        if (!granted) {
            vm.notify("Notification permission denied — reminder alerts will not appear until enabled in Settings.")
        }
    }
    fun ensureNotifPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && !notifGranted) {
            notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reminders & Recurring") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (state.vehicles.count { it.archived == 0 } > 1) {
                        VehicleSwitcherBar(
                            vehicles = state.vehicles,
                            activeVehicle = active,
                            onSelectVehicle = vm::selectVehicle,
                            compact = true,
                        )
                    }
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
            TabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.secondary,
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Reminders (${state.reminders.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Recurring (${state.templates.size})") })
            }
            if (tab == 0) {
                val defaultPresetType = when (active.kind.uppercase()) {
                    "MOTORCYCLE", "SCOOTER", "BIKE" -> VehiclePresetType.MOTORCYCLE
                    else -> VehiclePresetType.CAR
                }
                var presetType by remember(active.id, active.kind) { mutableStateOf(defaultPresetType) }
                val existingTitles = remember(state.reminders) { state.reminders.map { it.title.trim().lowercase() }.toSet() }
                val missingPresets = remember(presetType, existingTitles) {
                    MaintenancePresets.forType(presetType).filter { it.title.lowercase() !in existingTitles }
                }

                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!notifGranted) {
                        item(key = "notif_perm_warning") {
                            PremiumCard(containerColor = PvlBrandColors.FuelPeachBg.copy(alpha = 0.5f)) {
                                Row(
                                    modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "Notifications are off — reminder alerts won't appear.",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { ensureNotifPermission() }) { Text("Enable") }
                                }
                            }
                        }
                    }
                    item(key = "quick_presets") {
                        PremiumCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Quick Maintenance Presets", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    if (missingPresets.isNotEmpty()) {
                                        TextButton(
                                            onClick = {
                                                missingPresets.forEach { preset ->
                                                    val due = MaintenancePresets.computeNextDue(preset, today, state.latestOdoM)
                                                    vm.saveReminder(active.id, preset.title, due.dueDate, due.dueOdoM, due.repeatMonths, due.repeatDistanceM, due.warningDays, due.warningDistanceM, preset.note)
                                                }
                                                vm.notify("Scheduled ${missingPresets.size} routine items")
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        ) { Text("Add All Missing") }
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
                                    Text("All ${presetType.label.lowercase()} presets are already scheduled.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        missingPresets.forEach { preset ->
                                            val intervalHint = listOfNotNull(
                                                preset.repeatDistanceKm?.let { "${it}km" },
                                                preset.repeatMonths?.let { "${it}mo" },
                                            ).joinToString(" / ")
                                            AssistChip(
                                                onClick = {
                                                    val due = MaintenancePresets.computeNextDue(preset, today, state.latestOdoM)
                                                    vm.saveReminder(active.id, preset.title, due.dueDate, due.dueOdoM, due.repeatMonths, due.repeatDistanceM, due.warningDays, due.warningDistanceM, preset.note)
                                                    vm.notify("Scheduled: ${preset.title}")
                                                },
                                                label = { Text("${preset.title} ($intervalHint)") },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    items(state.reminders, key = { it.id }) { r ->
                        val spec = ReminderSpec(r.dueDate?.let(LocalDate::parse), r.dueOdoM, r.warningDays, r.warningDistanceM, r.anchorDate?.let(LocalDate::parse), r.anchorOdoM, r.repeatMonths, r.repeatDistanceM)
                        val st = Reminders.evaluate(spec, today, state.latestOdoM)
                        val (pillBg, pillFg) = when (st.severity) {
                            ReminderSeverity.URGENT, ReminderSeverity.DUE -> PvlBrandColors.DangerRedBg to PvlBrandColors.DangerRedFg
                            ReminderSeverity.UPCOMING -> PvlBrandColors.FuelPeachBg to PvlBrandColors.FuelPeachFg
                            else -> PvlBrandColors.EconGreenBg to PvlBrandColors.EconGreenFg
                        }
                        PremiumCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconSquircle(Icons.Default.Build, PvlBrandColors.ServiceStoneBg, PvlBrandColors.ServiceStoneFg, size = 32.dp, iconSize = 16.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(r.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    StatusPill("${com.personal.vehicleledger.ui.components.humanizeStatus(r.status)} • ${com.personal.vehicleledger.ui.components.humanizeStatus(st.severity.name)}", pillBg, pillFg)
                                }
                                r.dueDate?.let { Text("Due date: $it (${st.daysRemaining ?: "-"} days)", style = MaterialTheme.typography.bodySmall) }
                                r.dueOdoM?.let { dueM ->
                                    val remStr = st.distanceRemainingM?.let { rem -> formatDistance(rem, distUnit) } ?: "Odometer unknown"
                                    Text("Due odo: ${formatDistance(dueM, distUnit)} ($remStr)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val odoPts = remember(state.odoObservations) {
                                        state.odoObservations.filter { it.valid == 1 }.mapNotNull { o ->
                                            runCatching { LocalDate.parse(o.localDatetime.take(10)) to o.logicalM }.getOrNull()
                                        }
                                    }
                                    val pred = Analytics.predictServiceEta(odoPts, dueM, today)
                                    if (pred != null) {
                                        val dailyKm = pred.avgDailyMetres.divide(BigDecimal(1000), 1, RoundingMode.HALF_EVEN).plain()
                                        Text(
                                            "Predicted due: ${pred.estimatedDate} (~${pred.daysRemaining}d at $dailyKm km/day)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                        )
                                    }
                                }
                                if (r.repeatDistanceM != null && r.dueOdoM == null && r.status == "ACTIVE") {
                                    Text(
                                        "Odometer reading needed to schedule next distance target.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                st.progress?.let { p ->
                                    LinearProgressIndicator(
                                        progress = { p.toFloat() },
                                        color = pillFg,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                    )
                                }
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (r.status == "ACTIVE" || r.status == "UNRESOLVED") {
                                        Button(
                                            onClick = { logServiceReminder = r },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                        ) { Text("Log Service") }
                                        OutlinedButton(onClick = { completeOnlyReminder = r }, shape = RoundedCornerShape(10.dp)) { Text("Complete") }
                                        TextButton(onClick = { vm.snoozeReminder(r) }) { Text("Snooze 3d") }
                                    }
                                    if (r.occurrence > 0) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                val linkedId = vm.getLastReminderLinkedCostId(r.id)
                                                if (linkedId != null) {
                                                    undoLinkedCostReminder = r
                                                } else {
                                                    vm.undoReminder(r.id, deleteLinkedCost = false)
                                                }
                                            }
                                        }) { Text("Undo") }
                                    }
                                    TextButton(onClick = { editReminder = r }) { Text("Edit") }
                                    TextButton(onClick = { deleteReminder = r }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.templates, key = { it.id }) { t ->
                        val catName = state.costCategories.firstOrNull { it.id == t.categoryId }?.name ?: "Other"
                        val intervalLabel = when {
                            t.intervalMonths != null -> "Every ${t.intervalMonths} mo"
                            t.intervalDays != null -> "Every ${t.intervalDays} d"
                            else -> "One-time"
                        }
                        PremiumCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${t.title} (${com.personal.vehicleledger.ui.components.humanizeStatus(t.status)})", fontWeight = FontWeight.Bold)
                                Text("$catName • ${t.direction} • $intervalLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Expected: ${formatMoney(t.amountDecimal, t.currency, state.prefs.privacyMode)} • Next: ${t.nextDate ?: t.anchorDate}", style = MaterialTheme.typography.bodySmall)
                                Text("Forecast templates are excluded from actual spending until posted.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (t.status == "ACTIVE") {
                                        Button(
                                            onClick = { vm.postTemplateNow(t) },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                        ) { Text("Post Next") }
                                    }
                                    OutlinedButton(onClick = { vm.toggleRecurringTemplateStatus(t) }, shape = RoundedCornerShape(10.dp)) {
                                        Text(if (t.status == "ACTIVE") "Pause" else "Resume")
                                    }
                                    TextButton(onClick = { editTemplate = t }) { Text("Edit") }
                                    TextButton(onClick = { deleteTemplate = t }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                                }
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
        var dialogErr by remember { mutableStateOf<String?>(null) }
        val du = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)

        AlertDialog(
            onDismissRequest = { showAddRem = false },
            title = { Text("New Reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    OutlinedTextField(value = title, onValueChange = { title = it; dialogErr = null }, label = { Text("Title (e.g. Oil & Filter)") })
                    com.personal.vehicleledger.ui.components.DatePickerField(label = "Due Date (opt)", value = dueDateText, onValueChange = { dueDateText = it; dialogErr = null }, optional = true)
                    OutlinedTextField(value = dueOdoText, onValueChange = { dueOdoText = it; dialogErr = null }, label = { Text("Due Odometer (${du.label}, opt)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = repMonths, onValueChange = { repMonths = it; dialogErr = null }, label = { Text("Repeat months") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repKm, onValueChange = { repKm = it; dialogErr = null }, label = { Text("Repeat ${du.label}") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val d = if (dueDateText.isBlank()) null else runCatching { LocalDate.parse(dueDateText.trim()) }.getOrNull()
                    if (dueDateText.isNotBlank() && d == null) { dialogErr = "Invalid due date (use YYYY-MM-DD)."; return@Button }
                    val odoDec = if (dueOdoText.isBlank()) null else dueOdoText.toDecimalOrNull()
                    if (dueOdoText.isNotBlank() && (odoDec == null || odoDec.signum() < 0)) { dialogErr = "Invalid due odometer."; return@Button }
                    val rm = if (repMonths.isBlank()) null else repMonths.toDecimalOrNull()?.toInt()
                    if (repMonths.isNotBlank() && (rm == null || rm <= 0)) { dialogErr = "Invalid repeat months."; return@Button }
                    val rKmDec = if (repKm.isBlank()) null else repKm.toDecimalOrNull()
                    if (repKm.isNotBlank() && (rKmDec == null || rKmDec.signum() <= 0)) { dialogErr = "Invalid repeat distance."; return@Button }
                    vm.saveReminder(active.id, title, d, odoDec?.let { du.toMetres(it) }, rm, rKmDec?.let { du.toMetres(it) }, 7, 500_000L, null)
                    ensureNotifPermission()
                    showAddRem = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddRem = false }) { Text("Cancel") } },
        )
    }

    if (showAddTemplate && active != null) {
        var title by remember { mutableStateOf("") }
        var categoryId by remember(state.costCategories) { mutableStateOf(state.costCategories.firstOrNull { it.archived == 0 }?.id ?: "cat_other") }
        var direction by remember { mutableStateOf(Direction.EXPENSE) }
        var amt by remember { mutableStateOf("") }
        var useDays by remember { mutableStateOf(false) }
        var intervalText by remember { mutableStateOf("1") }
        var anchor by remember { mutableStateOf(today.toString()) }
        var autoPost by remember { mutableStateOf(false) }
        var dialogErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showAddTemplate = false },
            title = { Text("New Recurring Cost") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = direction == Direction.EXPENSE, onClick = { direction = Direction.EXPENSE }, label = { Text("Expense") })
                        FilterChip(selected = direction == Direction.INCOME, onClick = { direction = Direction.INCOME }, label = { Text("Income") })
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it; dialogErr = null }, label = { Text("Title") })
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.costCategories.filter { it.archived == 0 }.forEach { cat ->
                            FilterChip(selected = cat.id == categoryId, onClick = { categoryId = cat.id }, label = { Text(cat.name) })
                        }
                    }
                    OutlinedTextField(value = amt, onValueChange = { amt = it; dialogErr = null }, label = { Text("Expected Amount (${active.currency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    com.personal.vehicleledger.ui.components.DatePickerField(label = "Anchor Date", value = anchor, onValueChange = { anchor = it; dialogErr = null })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = !useDays, onClick = { useDays = false }, label = { Text("Months") })
                        FilterChip(selected = useDays, onClick = { useDays = true }, label = { Text("Days") })
                        OutlinedTextField(
                            value = intervalText,
                            onValueChange = { intervalText = it; dialogErr = null },
                            label = { Text(if (useDays) "Every N days" else "Every N months") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = autoPost, onCheckedChange = { autoPost = it })
                        Text("Auto-post on due date (off = draft)")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isBlank()) { dialogErr = "Title is required."; return@Button }
                    val amtVal = if (amt.isBlank()) null else amt.toDecimalOrNull()
                    if (amt.isNotBlank() && (amtVal == null || amtVal.signum() < 0)) { dialogErr = "Invalid amount."; return@Button }
                    val aDate = runCatching { LocalDate.parse(anchor.trim()) }.getOrNull()
                    if (aDate == null) { dialogErr = "Invalid anchor date (use YYYY-MM-DD)."; return@Button }
                    val ivVal = intervalText.toDecimalOrNull()?.toInt()
                    if (ivVal == null || ivVal <= 0) { dialogErr = "Enter a positive repeat interval."; return@Button }
                    vm.saveRecurringTemplate(
                        active.id, categoryId, title, amtVal, active.currency, direction, aDate,
                        intervalMonths = if (!useDays) ivVal else null,
                        intervalDays = if (useDays) ivVal else null,
                        autoPost = autoPost,
                    )
                    showAddTemplate = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddTemplate = false }) { Text("Cancel") } },
        )
    }

    editTemplate?.let { tpl ->
        var title by remember(tpl) { mutableStateOf(tpl.title) }
        var categoryId by remember(tpl) { mutableStateOf(tpl.categoryId) }
        var direction by remember(tpl) { mutableStateOf(runCatching { Direction.valueOf(tpl.direction) }.getOrDefault(Direction.EXPENSE)) }
        var amt by remember(tpl) { mutableStateOf(tpl.amountDecimal ?: "") }
        var useDays by remember(tpl) { mutableStateOf(tpl.intervalDays != null && tpl.intervalMonths == null) }
        var intervalText by remember(tpl) { mutableStateOf((tpl.intervalDays ?: tpl.intervalMonths ?: 1).toString()) }
        var anchor by remember(tpl) { mutableStateOf(tpl.anchorDate) }
        var autoPost by remember(tpl) { mutableStateOf(tpl.autoPost == 1) }
        var dialogErr by remember(tpl) { mutableStateOf<String?>(null) }
        var confirmPastAnchor by remember(tpl) { mutableStateOf<LocalDate?>(null) }
        AlertDialog(
            onDismissRequest = { editTemplate = null },
            title = { Text("Edit Recurring Cost") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = direction == Direction.EXPENSE, onClick = { direction = Direction.EXPENSE }, label = { Text("Expense") })
                        FilterChip(selected = direction == Direction.INCOME, onClick = { direction = Direction.INCOME }, label = { Text("Income") })
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it; dialogErr = null }, label = { Text("Title") })
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.costCategories.filter { it.archived == 0 }.forEach { cat ->
                            FilterChip(selected = cat.id == categoryId, onClick = { categoryId = cat.id }, label = { Text(cat.name) })
                        }
                    }
                    OutlinedTextField(value = amt, onValueChange = { amt = it; dialogErr = null }, label = { Text("Expected Amount (${tpl.currency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    com.personal.vehicleledger.ui.components.DatePickerField(label = "Anchor Date", value = anchor, onValueChange = { anchor = it; dialogErr = null })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = !useDays, onClick = { useDays = false }, label = { Text("Months") })
                        FilterChip(selected = useDays, onClick = { useDays = true }, label = { Text("Days") })
                        OutlinedTextField(
                            value = intervalText,
                            onValueChange = { intervalText = it; dialogErr = null },
                            label = { Text(if (useDays) "Every N days" else "Every N months") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = autoPost, onCheckedChange = { autoPost = it })
                        Text("Auto-post on due date (off = draft)")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isBlank()) { dialogErr = "Title is required."; return@Button }
                    val amtVal = if (amt.isBlank()) null else amt.toDecimalOrNull()
                    if (amt.isNotBlank() && (amtVal == null || amtVal.signum() < 0)) { dialogErr = "Invalid amount."; return@Button }
                    val aDate = runCatching { LocalDate.parse(anchor.trim()) }.getOrNull()
                    if (aDate == null) { dialogErr = "Invalid anchor date (use YYYY-MM-DD)."; return@Button }
                    val ivVal = intervalText.toDecimalOrNull()?.toInt()
                    if (ivVal == null || ivVal <= 0) { dialogErr = "Enter a positive repeat interval."; return@Button }
                    if (aDate.toString() != tpl.anchorDate && aDate.isBefore(today)) {
                        confirmPastAnchor = aDate
                        return@Button
                    }
                    vm.updateRecurringTemplate(
                        tpl, categoryId, title, amtVal, direction, aDate,
                        intervalMonths = if (!useDays) ivVal else null,
                        intervalDays = if (useDays) ivVal else null,
                        autoPost = autoPost,
                    )
                    editTemplate = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editTemplate = null }) { Text("Cancel") } },
        )

        confirmPastAnchor?.let { pastDate ->
            val amtVal = if (amt.isBlank()) null else amt.toDecimalOrNull()
            val ivVal = intervalText.toDecimalOrNull()?.toInt() ?: 1
            AlertDialog(
                onDismissRequest = { confirmPastAnchor = null },
                title = { Text("Post Past Occurrences?") },
                text = { Text("You changed the start date to $pastDate (in the past). Do you want to post missed past occurrences from $pastDate, or only schedule upcoming dates from today?") },
                confirmButton = {
                    Button(onClick = {
                        vm.updateRecurringTemplate(
                            tpl, categoryId, title, amtVal, direction, pastDate,
                            intervalMonths = if (!useDays) ivVal else null,
                            intervalDays = if (useDays) ivVal else null,
                            autoPost = autoPost,
                            postPastOccurrences = true,
                        )
                        confirmPastAnchor = null
                        editTemplate = null
                    }) { Text("Post Past") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        vm.updateRecurringTemplate(
                            tpl, categoryId, title, amtVal, direction, pastDate,
                            intervalMonths = if (!useDays) ivVal else null,
                            intervalDays = if (useDays) ivVal else null,
                            autoPost = autoPost,
                            postPastOccurrences = false,
                        )
                        confirmPastAnchor = null
                        editTemplate = null
                    }) { Text("Upcoming Only") }
                },
            )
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

    logServiceReminder?.let { rem ->
        val du = runCatching { DistanceUnit.valueOf(active?.distanceUnit ?: "KM") }.getOrDefault(DistanceUnit.KM)
        val initOdo = state.latestOdoM?.let { du.fromMetres(it).setScale(1, RoundingMode.HALF_EVEN).plain() } ?: ""
        var dateText by remember(rem) { mutableStateOf(today.toString()) }
        var odoText by remember(rem) { mutableStateOf(initOdo) }
        var amountText by remember(rem) { mutableStateOf("") }
        var vendorText by remember(rem) { mutableStateOf("") }
        var notesText by remember(rem) { mutableStateOf("") }
        var dialogErr by remember(rem) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { logServiceReminder = null },
            title = { Text("Log Service: ${rem.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    com.personal.vehicleledger.ui.components.DatePickerField(label = "Completion Date", value = dateText, onValueChange = { dateText = it; dialogErr = null })
                    OutlinedTextField(
                        value = odoText,
                        onValueChange = { odoText = it; dialogErr = null },
                        label = { Text("Odometer (${du.label})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("Actual Cost (${active?.currency ?: "BDT"}, opt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    OutlinedTextField(value = vendorText, onValueChange = { vendorText = it }, label = { Text("Workshop / Vendor (opt)") }, singleLine = true)
                    OutlinedTextField(value = notesText, onValueChange = { notesText = it }, label = { Text("Notes (opt)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsedDate = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
                    if (parsedDate == null) {
                        dialogErr = "Enter a valid date (YYYY-MM-DD)."
                        return@Button
                    }
                    val odoVal = if (odoText.isBlank()) null else odoText.toDecimalOrNull()
                    if (odoText.isNotBlank() && (odoVal == null || odoVal.signum() < 0)) {
                        dialogErr = "Enter a valid odometer number."
                        return@Button
                    }
                    val amtVal = if (amountText.isBlank()) null else amountText.toDecimalOrNull()
                    if (amountText.isNotBlank() && (amtVal == null || amtVal.signum() < 0)) {
                        dialogErr = "Enter a valid non-negative cost amount."
                        return@Button
                    }
                    vm.completeReminderWithCost(
                        reminder = rem,
                        completedDate = parsedDate,
                        odoRaw = odoVal,
                        odoUnit = du,
                        amount = amtVal,
                        vendor = vendorText,
                        notes = notesText,
                    )
                    logServiceReminder = null
                }) { Text("Save & Complete") }
            },
            dismissButton = { TextButton(onClick = { logServiceReminder = null }) { Text("Cancel") } },
        )
    }

    completeOnlyReminder?.let { rem ->
        val du = runCatching { DistanceUnit.valueOf(active?.distanceUnit ?: "KM") }.getOrDefault(DistanceUnit.KM)
        val initOdo = state.latestOdoM?.let { du.fromMetres(it).setScale(1, RoundingMode.HALF_EVEN).plain() } ?: ""
        var dateText by remember(rem) { mutableStateOf(today.toString()) }
        var odoText by remember(rem) { mutableStateOf(initOdo) }
        var dialogErr by remember(rem) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { completeOnlyReminder = null },
            title = { Text("Complete: ${rem.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    com.personal.vehicleledger.ui.components.DatePickerField(label = "Completion Date", value = dateText, onValueChange = { dateText = it; dialogErr = null })
                    OutlinedTextField(
                        value = odoText,
                        onValueChange = { odoText = it; dialogErr = null },
                        label = { Text("Odometer (${du.label}, optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    if (rem.repeatDistanceM != null && odoText.isBlank()) {
                        Text(
                            "Without an odometer reading, this repeating reminder will stay active until a reading is entered.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsedDate = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
                    if (parsedDate == null) {
                        dialogErr = "Enter a valid date (YYYY-MM-DD)."
                        return@Button
                    }
                    val odoVal = if (odoText.isBlank()) null else odoText.toDecimalOrNull()
                    if (odoText.isNotBlank() && odoVal == null) {
                        dialogErr = "Enter a valid odometer number."
                        return@Button
                    }
                    vm.completeReminder(rem.id, createCostDraft = false, completedDate = parsedDate, completedOdoM = odoVal?.let { du.toMetres(it) })
                    completeOnlyReminder = null
                }) { Text("Complete") }
            },
            dismissButton = { TextButton(onClick = { completeOnlyReminder = null }) { Text("Cancel") } },
        )
    }

    undoLinkedCostReminder?.let { rem ->
        AlertDialog(
            onDismissRequest = { undoLinkedCostReminder = null },
            title = { Text("Undo Completion?") },
            text = { Text("This completion has a linked service cost. Do you want to remove the linked cost too?") },
            confirmButton = {
                Button(onClick = {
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

    editReminder?.let { rem ->
        val du = runCatching { DistanceUnit.valueOf(active?.distanceUnit ?: "KM") }.getOrDefault(DistanceUnit.KM)
        var title by remember(rem) { mutableStateOf(rem.title) }
        var dueDateText by remember(rem) { mutableStateOf(rem.dueDate ?: "") }
        var dueOdoText by remember(rem) { mutableStateOf(rem.dueOdoM?.let { du.fromMetres(it).setScale(1, RoundingMode.HALF_EVEN).plain() } ?: "") }
        var repMonths by remember(rem) { mutableStateOf(rem.repeatMonths?.toString() ?: "") }
        var repDist by remember(rem) { mutableStateOf(rem.repeatDistanceM?.let { du.fromMetres(it).setScale(1, RoundingMode.HALF_EVEN).plain() } ?: "") }
        var note by remember(rem) { mutableStateOf(rem.note ?: "") }
        var dialogErr by remember(rem) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { editReminder = null },
            title = { Text("Edit Reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    OutlinedTextField(value = title, onValueChange = { title = it; dialogErr = null }, label = { Text("Title") })
                    com.personal.vehicleledger.ui.components.DatePickerField(label = "Due Date (opt)", value = dueDateText, onValueChange = { dueDateText = it; dialogErr = null }, optional = true)
                    OutlinedTextField(value = dueOdoText, onValueChange = { dueOdoText = it; dialogErr = null }, label = { Text("Due Odometer (${du.label}, opt)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = repMonths, onValueChange = { repMonths = it; dialogErr = null }, label = { Text("Repeat months") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repDist, onValueChange = { repDist = it; dialogErr = null }, label = { Text("Repeat ${du.label}") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Notes (opt)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isBlank()) { dialogErr = "Title is required."; return@Button }
                    val d = if (dueDateText.isBlank()) null else runCatching { LocalDate.parse(dueDateText.trim()) }.getOrNull()
                    if (dueDateText.isNotBlank() && d == null) { dialogErr = "Invalid due date (YYYY-MM-DD)."; return@Button }
                    val odoDec = if (dueOdoText.isBlank()) null else dueOdoText.toDecimalOrNull()
                    if (dueOdoText.isNotBlank() && (odoDec == null || odoDec.signum() < 0)) { dialogErr = "Invalid due odometer."; return@Button }
                    val rm = if (repMonths.isBlank()) null else repMonths.toDecimalOrNull()?.toInt()
                    if (repMonths.isNotBlank() && (rm == null || rm <= 0)) { dialogErr = "Invalid repeat months."; return@Button }
                    val rd = if (repDist.isBlank()) null else repDist.toDecimalOrNull()
                    if (repDist.isNotBlank() && (rd == null || rd.signum() <= 0)) { dialogErr = "Invalid repeat distance."; return@Button }
                    vm.updateReminder(rem, title, d, odoDec?.let { du.toMetres(it) }, rm, rd?.let { du.toMetres(it) }, note)
                    editReminder = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editReminder = null }) { Text("Cancel") } },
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

private enum class AnalyticsRange(val label: String) {
    D30("30D"),
    D90("90D"),
    YTD("YTD"),
    Y1("1Y"),
    ALL("All"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(state: MainUiState, onSelectVehicle: (String) -> Unit = {}, onBack: () -> Unit) {
    val active = state.activeVehicle
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Analytics & Charts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (state.vehicles.count { it.archived == 0 } > 1) {
                        VehicleSwitcherBar(
                            vehicles = state.vehicles,
                            activeVehicle = active,
                            onSelectVehicle = onSelectVehicle,
                            compact = true,
                        )
                    }
                },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { EmptyStateCard("No Active Vehicle", "Select a vehicle to view analytics.") }
            return@Scaffold
        }
        var selectedRange by remember { mutableStateOf(AnalyticsRange.ALL) }
        var selectedTankId by remember(active.id, state.tanks) { mutableStateOf(state.tanks.firstOrNull()?.id) }
        val tank = state.tanks.firstOrNull { it.id == selectedTankId } ?: state.tanks.firstOrNull()
        val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
        val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)

        val today = LocalDate.now()
        val cutoffDate: LocalDate? = remember(selectedRange, today) {
            when (selectedRange) {
                AnalyticsRange.D30 -> today.minusDays(30)
                AnalyticsRange.D90 -> today.minusDays(90)
                AnalyticsRange.YTD -> LocalDate.of(today.year, 1, 1)
                AnalyticsRange.Y1 -> today.minusYears(1)
                AnalyticsRange.ALL -> null
            }
        }
        val filteredFuels = remember(state.fuels, cutoffDate) {
            if (cutoffDate == null) state.fuels
            else state.fuels.filter { f ->
                runCatching { LocalDate.parse(f.localDatetime.take(10)) >= cutoffDate }.getOrDefault(false)
            }
        }
        val filteredFuelIds = remember(filteredFuels) { filteredFuels.map { it.id }.toSet() }
        val filteredCosts = remember(state.costs, cutoffDate) {
            val actual = state.costs.filter { it.status == "ACTUAL" }
            if (cutoffDate == null) actual
            else actual.filter { c ->
                runCatching { LocalDate.parse(c.localDatetime.take(10)) >= cutoffDate }.getOrDefault(false)
            }
        }
        val filteredTrips = remember(state.trips, cutoffDate) {
            if (cutoffDate == null) state.trips
            else state.trips.filter { t ->
                runCatching { LocalDate.parse(t.startLocal.take(10)) >= cutoffDate }.getOrDefault(false)
            }
        }

        val catNameById = remember(state.costCategories) { state.costCategories.associate { it.id to it.name } }
        val tripCatNameById = remember(state.tripCategories) { state.tripCategories.associate { it.id to it.name } }
        val stationByFuelId = remember(state.fuels) { state.fuels.associate { it.id to it.stationLabel } }

        val fuelRecs = filteredFuels.mapNotNull { f ->
            val ym = runCatching { YearMonth.parse(f.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            FuelRecord(ym, f.currency, f.paidDecimal?.toDecimalOrNull(), f.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO, QuantityUnit.L, f.unitPriceDecimal?.toDecimalOrNull())
        }
        val costRecs = filteredCosts.mapNotNull { c ->
            val ym = runCatching { YearMonth.parse(c.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            val catLabel = catNameById[c.categoryId] ?: c.categoryId
            CostRecord(ym, c.currency, c.amountDecimal?.toDecimalOrNull(), Direction.valueOf(c.direction), catLabel)
        }
        val byMonth = Analytics.byCurrencyMonth(fuelRecs, costRecs)[active.currency].orEmpty()
        val totals = Analytics.totals(byMonth)
        val filteredSegEntities = state.segments.filter {
            (tank == null || it.tankId == tank.id) &&
                (cutoffDate == null || it.endFuelId in filteredFuelIds)
        }
        val measuredSegs = filteredSegEntities.filter { it.quality == SegmentQuality.MEASURED.name && it.consumedDecimal != null }.map { s ->
            ConsumptionSegment(s.startFuelId, s.endFuelId, 0L, 0L, s.distanceM, s.consumedDecimal?.toDecimalOrNull(), SegmentQuality.MEASURED, s.reason, s.costEstimateDecimal?.toDecimalOrNull(), s.currency, s.priceModel)
        }
        val totalSpanM = measuredSegs.sumOf { it.distanceM }
        val runningCostPerKm = if (totalSpanM > 0 && totals.net.signum() > 0) Analytics.perKm(totals.net, totalSpanM) else null
        val anomaly = Analytics.detectConsumptionAnomaly(measuredSegs, econUnit)
        val leaderboard = Analytics.stationLeaderboard(measuredSegs, stationByFuelId, econUnit)
        val categorySpend = Analytics.byCategory(costRecs, active.currency)
        val tripTaxSummary = Analytics.summarizeTripsByClass(
            filteredTrips.map { t ->
                TripAnalyticsItem(t.categoryId?.let { tripCatNameById[it] }, t.distanceM, t.estimateDecimal?.toDecimalOrNull(), t.currency)
            },
            active.currency,
        )
        val odoPts = remember(state.odoObservations) {
            state.odoObservations.filter { it.valid == 1 }.mapNotNull { o ->
                runCatching { LocalDate.parse(o.localDatetime.take(10)) to o.logicalM }.getOrNull()
            }
        }
        val nextPredictedService = remember(state.reminders, odoPts, today) {
            state.reminders.filter { (it.status == "ACTIVE" || it.status == "UNRESOLVED") && it.dueOdoM != null }
                .mapNotNull { r -> Analytics.predictServiceEta(odoPts, r.dueOdoM!!, today)?.let { r to it } }
                .minByOrNull { it.second.daysRemaining }
        }

        val econPts = measuredSegs.mapIndexedNotNull { i, s ->
            s.economy(econUnit)?.let { ChartPoint("#${i + 1}", it.toDouble()) }
        }
        val spendPts = byMonth.entries.map { (m, b) -> ChartPoint(m.toString(), b.gross.toDouble()) }
        val pricePts = filteredFuels.filter { tank == null || it.tankId == tank.id }.reversed().mapNotNull { f ->
            f.unitPriceDecimal?.toDecimalOrNull()?.let { ChartPoint(f.localDatetime.take(10), it.toDouble()) }
        }

        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AnalyticsRange.entries.forEach { range ->
                    FilterChip(
                        selected = selectedRange == range,
                        onClick = { selectedRange = range },
                        label = { Text(range.label) },
                    )
                }
            }
            if (state.tanks.size > 1) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.tanks.forEach { t ->
                        FilterChip(
                            selected = t.id == tank?.id,
                            onClick = { selectedTankId = t.id },
                            label = { Text("${t.name} (${t.fuelFamily})") },
                        )
                    }
                }
            }
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconSquircle(Icons.Default.Analytics, PvlBrandColors.EconGreenBg, PvlBrandColors.EconGreenFg)
                        Column {
                            Text("${selectedRange.label} Totals (${active.currency})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Fuel fills: ${filteredFuels.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Text("Fuel spend: ${formatMoney(totals.fuel.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Other expenses: ${formatMoney(totals.expense.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Income: ${formatMoney(totals.income.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Net spend: ${formatMoney(totals.net.plain(), active.currency, state.prefs.privacyMode)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (runningCostPerKm != null && !state.prefs.privacyMode) {
                        val perUnit = if (distUnit == DistanceUnit.MI) {
                            totals.net.divide(distUnit.fromMetres(totalSpanM), MC)
                        } else runningCostPerKm
                        Text(
                            "Running cost (measured intervals): ${perUnit.setScale(2, RoundingMode.HALF_EVEN).plain()} ${active.currency}/${distUnit.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = PvlBrandColors.EconGreenFg,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (totals.unknownCount > 0) Text("Rows with unknown amount: ${totals.unknownCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (anomaly != null) {
                val dropPct = anomaly.dropFraction.multiply(BigDecimal(100), MC).setScale(1, RoundingMode.HALF_EVEN).plain()
                PremiumCard(containerColor = PvlBrandColors.DangerRedBg.copy(alpha = 0.45f), borderColor = PvlBrandColors.DangerRedFg.copy(alpha = 0.5f)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Efficiency Anomaly (-$dropPct%)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = PvlBrandColors.DangerRedFg)
                        Text(
                            "Latest fill (${anomaly.latestEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()}) vs baseline (${anomaly.baselineEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()} ${econUnit.label}).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            nextPredictedService?.let { (rem, pred) ->
                PremiumCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Predictive Next Service ETA", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        val dailyKm = pred.avgDailyMetres.divide(BigDecimal(1000), 1, RoundingMode.HALF_EVEN).plain()
                        Text("${rem.title}: predicted ${pred.estimatedDate} (~${pred.daysRemaining} days at $dailyKm km/day)", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (categorySpend.isNotEmpty()) {
                val totalCat = categorySpend.values.fold(BigDecimal.ZERO, BigDecimal::add).coerceAtLeast(BigDecimal.ONE)
                PremiumCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Expense Breakdown by Category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        categorySpend.entries.forEach { (cat, amt) ->
                            val frac = amt.divide(totalCat, MC).toFloat().coerceIn(0f, 1f)
                            val pct = (frac * 100f).toInt()
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(cat, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text("${formatMoney(amt.plain(), active.currency, state.prefs.privacyMode)} ($pct%)", style = MaterialTheme.typography.bodySmall)
                                }
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                )
                            }
                        }
                    }
                }
            }

            if (filteredTrips.isNotEmpty()) {
                PremiumCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Work vs Private Tax Mileage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Work/Business: ${tripTaxSummary.workCount} trips • ${formatDistance(tripTaxSummary.workDistanceM, distUnit)}" +
                                if (!state.prefs.privacyMode && tripTaxSummary.workEstimate.signum() > 0) " • Est. ${tripTaxSummary.workEstimate.setScale(2, RoundingMode.HALF_EVEN).plain()} ${active.currency}" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Private/Other: ${tripTaxSummary.privateCount} trips • ${formatDistance(tripTaxSummary.privateDistanceM, distUnit)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (tripTaxSummary.unratedWorkCount > 0) {
                            Text("${tripTaxSummary.unratedWorkCount} work trip(s) have no reimbursement rate set.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (leaderboard.isNotEmpty()) {
                PremiumCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Station Fuel-Quality Leaderboard", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        leaderboard.take(8).forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${idx + 1}. ${row.stationName}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text("${row.segmentCount} fills • ${formatDistance(row.totalDistanceM, distUnit)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    "${row.weightedEconomy.setScale(2, RoundingMode.HALF_EVEN).plain()} ${econUnit.label}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = PvlBrandColors.EconGreenFg,
                                )
                            }
                        }
                    }
                }
            }

            ChartWithTableToggle("Fuel Economy History", econUnit.label, econPts)
            ChartWithTableToggle("Monthly Gross Spending", active.currency, spendPts, isBar = true)
            ChartWithTableToggle("Fuel Unit Price Trend", "${active.currency}/unit", pricePts)
        }
    }
}

internal enum class ReportRangePreset(val label: String) {
    LAST_30D("30D"),
    LAST_90D("90D"),
    YTD("YTD"),
    LAST_1Y("1Y"),
    ALL("All"),
}

internal fun buildReportDataset(
    state: MainUiState,
    active: VehicleEntity,
    selectedRange: ReportRangePreset,
    today: LocalDate = LocalDate.now(),
): ReportDataset {
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)
    val econUnit = state.tanks.firstOrNull()?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
    val odoById = state.odoObservations.associateBy { it.id }
    val catById = state.costCategories.associateBy { it.id }
    val tripCatById = state.tripCategories.associateBy { it.id }
    val wf = WeekFields.of(Locale.getDefault())

    val rangeStart: LocalDate? = when (selectedRange) {
        ReportRangePreset.LAST_30D -> today.minusDays(29)
        ReportRangePreset.LAST_90D -> today.minusDays(89)
        ReportRangePreset.YTD -> LocalDate.of(today.year, 1, 1)
        ReportRangePreset.LAST_1Y -> today.minusYears(1).plusDays(1)
        ReportRangePreset.ALL -> null
    }
    val rangeLabel = when (selectedRange) {
        ReportRangePreset.ALL -> "All Recorded History"
        else -> "${selectedRange.label} ($rangeStart to $today)"
    }

    fun inRange(isoDatePrefix: String): Boolean {
        val start = rangeStart ?: return true
        val d = runCatching { LocalDate.parse(isoDatePrefix.take(10)) }.getOrNull() ?: return false
        return d in start..today
    }
    val filteredFuels = state.fuels.filter { inRange(it.localDatetime) }
    val fuelIds = filteredFuels.map { it.id }.toSet()
    val filteredSegments = if (rangeStart == null) state.segments else state.segments.filter {
        it.startFuelId in fuelIds && it.endFuelId in fuelIds
    }
    val filteredActualCosts = state.costs.filter { it.status == "ACTUAL" && inRange(it.localDatetime) }
    val filteredTrips = state.trips.filter { inRange(it.startLocal) }
    val filteredOdos = state.odoObservations.filter { it.valid == 1 && inRange(it.localDatetime) }.map { it.logicalM }
    val odoSpanM = if (filteredOdos.size >= 2) (filteredOdos.max() - filteredOdos.min()).takeIf { it > 0L } else null

    return ReportDataset(
        vehicleName = active.name,
        makeModelYear = listOfNotNull(active.make, active.model, active.modelYear?.toString()).joinToString(" ").ifEmpty { null },
        vin = active.vin,
        plate = active.plate,
        insuranceRef = active.insuranceRef,
        currency = active.currency,
        distanceUnit = distUnit,
        economyUnit = econUnit,
        dateRangeLabel = rangeLabel,
        generatedOn = today,
        fuels = filteredFuels.map { f ->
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
        segments = filteredSegments.map { s ->
            ConsumptionSegment(s.startFuelId, s.endFuelId, 0, s.distanceM, s.distanceM, s.consumedDecimal?.toDecimalOrNull(), SegmentQuality.valueOf(s.quality), s.reason, s.costEstimateDecimal?.toDecimalOrNull(), s.currency, s.priceModel)
        },
        costs = filteredActualCosts.map { c ->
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
        trips = filteredTrips.map { t ->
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
        fuelRecordsForAnalytics = filteredFuels.mapNotNull { f ->
            val ym = runCatching { YearMonth.parse(f.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            val qUnit = runCatching { QuantityUnit.valueOf(f.quantityUnit) }.getOrDefault(QuantityUnit.L)
            FuelRecord(ym, f.currency, f.paidDecimal?.toDecimalOrNull(), f.quantityDecimal.toDecimalOrNull() ?: BigDecimal.ZERO, qUnit, f.unitPriceDecimal?.toDecimalOrNull())
        },
        costRecordsForAnalytics = filteredActualCosts.mapNotNull { c ->
            val ym = runCatching { YearMonth.parse(c.localDatetime.take(7)) }.getOrNull() ?: return@mapNotNull null
            CostRecord(ym, c.currency, c.amountDecimal?.toDecimalOrNull(), Direction.valueOf(c.direction), catById[c.categoryId]?.name ?: "Other")
        },
        totalDistanceM = odoSpanM,
        periodStart = rangeStart,
        periodEnd = today,
        capital = TcoCapitalProfile(
            purchasePrice = active.purchasePriceDecimal?.toDecimalOrNull(),
            purchaseDate = active.purchaseDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            currentResaleValue = active.resaleValueDecimal?.toDecimalOrNull(),
        ),
        tankSegments = state.tanks.map { t ->
            val tEcon = runCatching { EconomyUnit.valueOf(t.economyUnit) }.getOrDefault(EconomyUnit.KM_PER_L)
            val tSegs = filteredSegments.filter { it.tankId == t.id }.map { s ->
                ConsumptionSegment(s.startFuelId, s.endFuelId, 0, s.distanceM, s.distanceM, s.consumedDecimal?.toDecimalOrNull(), SegmentQuality.valueOf(s.quality), s.reason, s.costEstimateDecimal?.toDecimalOrNull(), s.currency, s.priceModel)
            }
            com.pvl.domain.report.ReportTankEfficiency(
                tankName = t.name,
                fuelFamily = t.fuelFamily,
                economyUnit = tEcon,
                canonicalUnit = t.canonicalUnit,
                segments = tSegs,
            )
        },
        fuelDatesById = state.fuels.associate { it.id to it.localDatetime.take(10) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(state: MainUiState, onSelectVehicle: (String) -> Unit = {}, onBack: () -> Unit) {
    val active = state.activeVehicle
    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(ReportType.SELLER) }
    var selectedRange by remember { mutableStateOf(ReportRangePreset.ALL) }
    var sellerIncludeVin by remember { mutableStateOf(false) }
    var sellerIncludePrices by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reports") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (state.vehicles.count { it.archived == 0 } > 1) {
                        VehicleSwitcherBar(
                            vehicles = state.vehicles,
                            activeVehicle = active,
                            onSelectVehicle = onSelectVehicle,
                            compact = true,
                        )
                    }
                },
            )
        }
    ) { pad ->
        if (active == null) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) { EmptyStateCard("No Active Vehicle", "Select a vehicle to generate reports.") }
            return@Scaffold
        }
        val today = LocalDate.now()
        val dataset = remember(state, active, selectedRange, today) {
            buildReportDataset(state, active, selectedRange, today)
        }

        val doc = remember(selectedType, dataset, sellerIncludeVin, sellerIncludePrices) {
            ReportBuilder.build(selectedType, dataset, CustomReportOptions(includeVinPlate = sellerIncludeVin, includePricesOnSeller = sellerIncludePrices))
        }
        val previewText = remember(doc) { ReportBuilder.toPlainText(doc) }

        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                ReportRangePreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedRange == preset,
                        onClick = { selectedRange = preset },
                        label = { Text(preset.label, maxLines = 1) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val hasCapitalTco = active.purchasePriceDecimal != null && active.resaleValueDecimal != null
            ReportType.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { rt ->
                        val chipLabel = if (rt == ReportType.COST_OF_OWNERSHIP && !hasCapitalTco) "Operating Cost" else rt.title
                        FilterChip(selected = selectedType == rt, onClick = { selectedType = rt }, label = { Text(chipLabel, maxLines = 1) }, modifier = Modifier.weight(1f))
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

            doc.tcoSummary?.let { tco ->
                TcoDonutChart(
                    slices = tco.slices,
                    totalAmount = tco.slices.fold(BigDecimal.ZERO) { total, slice -> total.add(slice.amount, MC) },
                    currency = tco.currency,
                    privacyMode = state.prefs.privacyMode,
                )
                TcoStackedMonthlyBarChart(
                    series = tco.monthlySeries,
                    avgMonthlyGross = tco.avgMonthlyOperatingGross,
                    currency = tco.currency,
                    privacyMode = state.prefs.privacyMode,
                )
                TcoUnitEconomicsCard(
                    tco = tco,
                    privacyMode = state.prefs.privacyMode,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "${selectedType.name.lowercase()}.pdf", "application/pdf") { out ->
                            PdfReportRenderer.render(doc, out)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share PDF Report"))
                    },
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.weight(1f),
                ) { Text("Share PDF") }

                OutlinedButton(
                    onClick = {
                        val csv = ReportBuilder.toCsv(doc, spreadsheetSafe = true)
                        val intent = SelectiveExporter.writeCacheFileAndShareIntent(context, "${selectedType.name.lowercase()}.csv", "text/csv") { out ->
                            out.write(csv.toByteArray(Charsets.UTF_8))
                        }
                        context.startActivity(Intent.createChooser(intent, "Share CSV"))
                    },
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("Share CSV") }
            }

            PremiumCard {
                Text(previewText, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorScreen(state: MainUiState, onSelectVehicle: (String) -> Unit = {}, onBack: () -> Unit) {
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
                actions = {
                    if (state.vehicles.count { it.archived == 0 } > 1) {
                        VehicleSwitcherBar(
                            vehicles = state.vehicles,
                            activeVehicle = active,
                            onSelectVehicle = onSelectVehicle,
                            compact = true,
                        )
                    }
                },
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
                        is DomainResult.Ok -> PremiumCard(containerColor = PvlBrandColors.EconGreenBg) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Required Fuel: ${res.value.quantity.setScale(2, RoundingMode.HALF_EVEN).plain()}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                res.value.cost?.let { Text("Estimated Cost: ${it.setScale(2, RoundingMode.HALF_EVEN).plain()} $currency", style = MaterialTheme.typography.bodyMedium) }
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
