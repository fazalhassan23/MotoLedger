package com.personal.vehicleledger.ui.more

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.data.DeletePreview
import com.personal.vehicleledger.data.db.TankEntity
import com.personal.vehicleledger.data.db.VehicleEntity
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.InputDialog
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.OverflowAction
import com.personal.vehicleledger.ui.components.OverflowMenu
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.components.humanizeFuel
import com.personal.vehicleledger.ui.components.vehicleIconForKind
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.pvl.domain.*
import com.pvl.domain.report.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GarageScreen(
    vm: MainViewModel,
    state: MainUiState,
    onAddVehicle: () -> Unit,
    onEditVehicle: (String) -> Unit,
    onBack: () -> Unit,
) {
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
            LedgerTopBar(
                title = "Garage",
                onBack = onBack,
                actions = { IconButton(onClick = onAddVehicle) { Icon(Icons.Default.Add, contentDescription = "Add vehicle") } },
            )
        }
    ) { pad ->
        if (state.vehicles.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize().padding(16.dp)) {
                EmptyStateCard("No vehicles yet", "Add one to start logging fuel and costs.", "Add vehicle", onAction = onAddVehicle)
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
                                    backgroundColor = if (isActive) LedgerTheme.colors.fuel.container else LedgerTheme.colors.neutral.container,
                                    iconTint = if (isActive) LedgerTheme.colors.fuel.content else LedgerTheme.colors.neutral.content,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(v.name + if (v.archived == 1) " (Archived)" else "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("${humanizeCode(v.kind)} • ${v.currency} • ${v.distanceUnit.lowercase()} • ${v.timezone}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    listOfNotNull(v.make, v.model, v.modelYear?.toString(), v.plate).takeIf { it.isNotEmpty() }?.let {
                                        Text(it.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (isActive) {
                                    StatusPill("Active", LedgerTheme.colors.economy.container, LedgerTheme.colors.economy.content)
                                }
                            }
                            val vTanks = tanksByVehicle[v.id].orEmpty()
                            if (vTanks.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    vTanks.forEach { t ->
                                        val econLbl = runCatching { EconomyUnit.valueOf(t.economyUnit).label }.getOrDefault(t.economyUnit)
                                        AssistChip(
                                            onClick = { editTank = t },
                                            label = { Text("${t.name}: ${humanizeFuel(t.fuelFamily)} • $econLbl", style = MaterialTheme.typography.labelSmall) },
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FlowRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!isActive && v.archived == 0) {
                                        PrimaryButton(onClick = { vm.selectVehicle(v.id) }) { Text("Select") }
                                    }
                                    SecondaryButton(onClick = { gloveboxVehicle = v }) { Text("Documents") }
                                    TextButton(onClick = { onEditVehicle(v.id) }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text("Edit") }
                                }
                                OverflowMenu(
                                    listOf(
                                        OverflowAction("Add tank") { addTankForVehicle = v },
                                        OverflowAction(if (v.archived == 0) "Archive" else "Restore") { vm.archiveVehicle(v, v.archived == 0) },
                                        OverflowAction("Delete", destructive = true) {
                                            scope.launch { deleteCandidate = v to vm.container.repo.previewDeleteVehicle(v.id) }
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    addTankForVehicle?.let { v ->
        var tName by remember { mutableStateOf("Secondary Tank") }
        var ff by remember { mutableStateOf(FuelFamily.CNG) }
        var cap by remember { mutableStateOf("") }
        InputDialog(
            title = "Add Tank to ${v.name}",
            onDismissRequest = { addTankForVehicle = null },
            confirmButton = {
                PrimaryButton(onClick = { vm.addSecondTank(v.id, tName, ff, cap.toDecimalOrNull(), null); addTankForVehicle = null }) { Text("Add Tank") }
            },
            dismissButton = { TextButton(onClick = { addTankForVehicle = null }) { Text("Cancel") } },
        ) {
            OutlinedTextField(value = tName, onValueChange = { tName = it }, label = { Text("Tank Name") }, modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(FuelFamily.CNG, FuelFamily.PETROL, FuelFamily.LPG, FuelFamily.ELECTRIC).forEach { f ->
                    FilterChip(selected = ff == f, onClick = { ff = f }, label = { Text(f.label) })
                }
            }
            OutlinedTextField(value = cap, onValueChange = { cap = it }, label = { Text("Capacity (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        }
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
        InputDialog(
            title = "Edit tank (${humanizeFuel(t.fuelFamily)})",
            onDismissRequest = { editTank = null },
            confirmButton = {
                PrimaryButton(onClick = {
                    vm.updateTank(t, tName, dispUnit, econUnit, cap.toDecimalOrNull(), res.toDecimalOrNull())
                    editTank = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editTank = null }) { Text("Cancel") } },
        ) {
            OutlinedTextField(value = tName, onValueChange = { tName = it }, label = { Text("Tank Name") }, modifier = Modifier.fillMaxWidth())
            Text("Fuel is measured in", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                allowedQty.forEach { u ->
                    FilterChip(selected = dispUnit == u, onClick = { dispUnit = u }, label = { Text(u.label) })
                }
            }
            Text("Show fuel economy as", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                allowedEcon.forEach { eu ->
                    FilterChip(selected = econUnit == eu, onClick = { econUnit = eu }, label = { Text(eu.label) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = cap, onValueChange = { cap = it }, label = { Text("Capacity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                OutlinedTextField(value = res, onValueChange = { res = it }, label = { Text("Reserve") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            }
        }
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
