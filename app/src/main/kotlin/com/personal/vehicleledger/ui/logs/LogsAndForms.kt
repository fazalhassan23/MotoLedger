package com.personal.vehicleledger.ui.logs

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.SaveCostCommand
import com.personal.vehicleledger.data.SaveFuelCommand
import com.personal.vehicleledger.data.db.AttachmentEntity
import com.personal.vehicleledger.data.db.CostEntryEntity
import com.personal.vehicleledger.data.db.FuelEntryEntity
import com.personal.vehicleledger.data.db.MediaEntity
import com.personal.vehicleledger.data.db.WeatherObservationEntity
import com.personal.vehicleledger.providers.OcrScanResult
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.CameraScannerDialog
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.DateTimeSelectorRow
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.MediaLightboxDialog
import com.personal.vehicleledger.ui.components.ScanMode
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.VehicleSwitcherBar
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

@Composable
fun LogsScreen(
    state: MainUiState,
    onSelectVehicle: (String) -> Unit = {},
    onAddFuel: () -> Unit,
    onEditFuel: (String) -> Unit,
    onDeleteFuel: (String) -> Unit,
    onAddCost: () -> Unit,
    onEditCost: (String) -> Unit,
    onDeleteCost: (String) -> Unit,
    onOpenTrip: (String) -> Unit = {},
) {
    var tab by remember { mutableIntStateOf(0) } // 0=Fuel, 1=Costs, 2=Timeline
    var query by remember { mutableStateOf("") }
    var deleteFuelId by remember { mutableStateOf<String?>(null) }
    var deleteCostId by remember { mutableStateOf<String?>(null) }
    val active = state.activeVehicle
    var visibleLimit by remember(tab, query, active?.id) { mutableIntStateOf(100) }

    if (active == null) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            EmptyStateCard("No Active Vehicle", "Select or create a vehicle in Garage to view logs.")
        }
        return
    }

    val odoById = remember(state.odoObservations) { state.odoObservations.associateBy { it.id } }
    val segByEndId = remember(state.segments) { state.segments.associateBy { it.endFuelId } }
    val tankById = remember(state.tanks) { state.tanks.associateBy { it.id } }
    val catById = remember(state.costCategories) { state.costCategories.associateBy { it.id } }
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)

    val filteredFuels = remember(state.fuels, query) {
        if (query.isBlank()) state.fuels
        else state.fuels.filter {
            (it.notes ?: "").contains(query, ignoreCase = true) ||
                (it.city ?: "").contains(query, ignoreCase = true) ||
                (it.stationLabel ?: "").contains(query, ignoreCase = true) ||
                it.fuelType.contains(query, ignoreCase = true)
        }
    }

    val filteredCosts = remember(state.costs, query) {
        if (query.isBlank()) state.costs
        else state.costs.filter {
            it.title.contains(query, ignoreCase = true) ||
                (it.notes ?: "").contains(query, ignoreCase = true) ||
                (it.vendor ?: "").contains(query, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.nav_logs),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
            VehicleSwitcherBar(
                vehicles = state.vehicles,
                activeVehicle = active,
                onSelectVehicle = onSelectVehicle,
                compact = true,
            )
        }
        TabRow(
            selectedTabIndex = tab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.secondary,
        ) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Fuel (${filteredFuels.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Costs (${filteredCosts.size})") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(stringResource(R.string.logs_timeline)) })
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.logs_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )

        Box(modifier = Modifier.weight(1f)) {
            when (tab) {
                0 -> {
                    if (filteredFuels.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(16.dp)) {
                            EmptyStateCard("No Fuel Entries", "Log your first fill-up offline.", "+ Add Fuel", onAddFuel)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filteredFuels.take(visibleLimit), key = { it.id }) { f ->
                                val odo = odoById[f.odoId]
                                val seg = segByEndId[f.id]
                                val tank = tankById[f.tankId]
                                val econUnit = tank?.let { runCatching { EconomyUnit.valueOf(it.economyUnit) }.getOrNull() } ?: EconomyUnit.KM_PER_L
                                val econ = if (seg != null && seg.quality != SegmentQuality.INVALID.name && seg.consumedDecimal != null) {
                                    Economy.compute(seg.distanceM, BigDecimal(seg.consumedDecimal), econUnit)?.setScale(2, RoundingMode.HALF_EVEN)?.plain()
                                } else null

                                PremiumCard(onClick = { onEditFuel(f.id) }) {
                                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        IconSquircle(
                                            icon = Icons.Default.LocalGasStation,
                                            backgroundColor = PvlBrandColors.FuelPeachBg,
                                            iconTint = PvlBrandColors.FuelPeachFg,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    f.localDatetime.take(16).replace('T', ' '),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                StatusPill(
                                                    text = com.personal.vehicleledger.ui.components.humanizeFillKind(f.fillKind) + if (f.missedPrevious == 1) " • Missed" else "",
                                                    backgroundColor = PvlBrandColors.FuelPeachBg,
                                                    textColor = PvlBrandColors.FuelPeachFg,
                                                )
                                            }
                                            Text("${f.originalQuantity} ${f.originalUnit} ${f.fuelType}", fontWeight = FontWeight.Bold)
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    "Odo: ${odo?.let { formatDistance(it.logicalM, distUnit) } ?: "-"}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                econ?.let {
                                                    StatusPill(
                                                        text = "$it ${econUnit.label}",
                                                        backgroundColor = PvlBrandColors.EconGreenBg,
                                                        textColor = PvlBrandColors.EconGreenFg,
                                                    )
                                                }
                                            }
                                            if (!f.stationLabel.isNullOrBlank() || !f.notes.isNullOrBlank()) {
                                                Text(
                                                    listOfNotNull(f.stationLabel, f.notes).joinToString(" — "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(formatMoney(f.paidDecimal, f.currency, state.prefs.privacyMode), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            IconButton(onClick = { deleteFuelId = f.id }) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete fuel entry", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                            if (filteredFuels.size > visibleLimit) {
                                item(key = "load_more_fuel") {
                                    OutlinedButton(onClick = { visibleLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
                                        Text("${stringResource(R.string.logs_load_more)} (${filteredFuels.size - visibleLimit})")
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    if (filteredCosts.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(16.dp)) {
                            EmptyStateCard("No Cost Entries", "Track maintenance, insurance, tolls, or vehicle income.", "+ Add Cost", onAddCost)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filteredCosts.take(visibleLimit), key = { it.id }) { c ->
                                val catName = catById[c.categoryId]?.name ?: "Other"
                                val isIncome = c.direction == "INCOME"
                                PremiumCard(onClick = { onEditCost(c.id) }) {
                                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        IconSquircle(
                                            icon = if (isIncome) Icons.Default.Savings else Icons.Default.Receipt,
                                            backgroundColor = if (isIncome) PvlBrandColors.EconGreenBg else PvlBrandColors.OdoBlueBg,
                                            iconTint = if (isIncome) PvlBrandColors.EconGreenFg else PvlBrandColors.OdoBlueFg,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(c.localDatetime.take(10), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                StatusPill(
                                                    text = catName,
                                                    backgroundColor = PvlBrandColors.ServiceStoneBg,
                                                    textColor = PvlBrandColors.ServiceStoneFg,
                                                )
                                                if (c.status == "DRAFT") {
                                                    StatusPill(
                                                        text = "DRAFT",
                                                        backgroundColor = PvlBrandColors.FuelPeachBg,
                                                        textColor = PvlBrandColors.FuelPeachFg,
                                                    )
                                                }
                                            }
                                            Text(c.title, fontWeight = FontWeight.Bold)
                                            c.notes?.let {
                                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            val prefix = if (isIncome) "+" else ""
                                            Text(
                                                prefix + formatMoney(c.amountDecimal, c.currency, state.prefs.privacyMode),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isIncome) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                                            )
                                            IconButton(onClick = { deleteCostId = c.id }) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete cost entry", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                            if (filteredCosts.size > visibleLimit) {
                                item(key = "load_more_cost") {
                                    OutlinedButton(onClick = { visibleLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
                                        Text("${stringResource(R.string.logs_load_more)} (${filteredCosts.size - visibleLimit})")
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    val filteredTrips = remember(state.trips, query) {
                        if (query.isBlank()) state.trips
                        else state.trips.filter {
                            (it.startLabel ?: "").contains(query, ignoreCase = true) ||
                                (it.endLabel ?: "").contains(query, ignoreCase = true) ||
                                (it.notes ?: "").contains(query, ignoreCase = true)
                        }
                    }
                    val timeline = remember(filteredFuels, filteredCosts, filteredTrips, state.prefs.privacyMode, distUnit) {
                        (filteredFuels.map { TimelineItem("f_${it.id}", it.localDatetime, "FUEL: ${it.originalQuantity} ${it.originalUnit}", formatMoney(it.paidDecimal, it.currency, state.prefs.privacyMode), 0) } +
                            filteredCosts.map { TimelineItem("c_${it.id}", it.localDatetime, "${it.direction}: ${it.title}", formatMoney(it.amountDecimal, it.currency, state.prefs.privacyMode), 1) } +
                            filteredTrips.map { TimelineItem("t_${it.id}", it.startLocal, "TRIP: ${it.startLabel ?: "Recorded"}", it.distanceM?.let { m -> formatDistance(m, distUnit) } ?: "-", 2) })
                            .sortedByDescending { it.dt }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(timeline.take(visibleLimit), key = { it.key }) { item ->
                            val (icon, bg, fg) = when (item.kind) {
                                0 -> Triple(Icons.Default.LocalGasStation, PvlBrandColors.FuelPeachBg, PvlBrandColors.FuelPeachFg)
                                1 -> Triple(Icons.Default.Receipt, PvlBrandColors.OdoBlueBg, PvlBrandColors.OdoBlueFg)
                                else -> Triple(Icons.Default.Route, PvlBrandColors.EconGreenBg, PvlBrandColors.EconGreenFg)
                            }
                            PremiumCard(
                                onClick = {
                                    val rawId = item.key.substringAfter('_')
                                    when (item.kind) {
                                        0 -> onEditFuel(rawId)
                                        1 -> onEditCost(rawId)
                                        else -> onOpenTrip(rawId)
                                    }
                                },
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconSquircle(icon, bg, fg, size = 32.dp, iconSize = 16.dp, cornerRadius = 9.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.dt.take(16).replace('T', ' '), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(item.right, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (timeline.size > visibleLimit) {
                            item(key = "load_more_timeline") {
                                OutlinedButton(onClick = { visibleLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
                                    Text("${stringResource(R.string.logs_load_more)} (${timeline.size - visibleLimit})")
                                }
                            }
                        }
                    }
                }
            }

            var showTimelineAddMenu by remember { mutableStateOf(false) }
            Box(modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                FloatingActionButton(
                    onClick = {
                        when (tab) {
                            0 -> onAddFuel()
                            1 -> onAddCost()
                            else -> showTimelineAddMenu = true
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add entry")
                }
                DropdownMenu(
                    expanded = showTimelineAddMenu,
                    onDismissRequest = { showTimelineAddMenu = false },
                ) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.LocalGasStation, contentDescription = null) },
                        text = { Text("+ Fuel") },
                        onClick = { showTimelineAddMenu = false; onAddFuel() },
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Receipt, contentDescription = null) },
                        text = { Text("+ Cost") },
                        onClick = { showTimelineAddMenu = false; onAddCost() },
                    )
                }
            }
        }
    }

    deleteFuelId?.let { id ->
        ConfirmDialog(
            title = "Delete Fuel Record?",
            body = "Deleting this fill-up will recalculate adjacent fuel consumption intervals.",
            confirmText = "Delete",
            destructive = true,
            onConfirm = { onDeleteFuel(id); deleteFuelId = null },
            onDismiss = { deleteFuelId = null },
        )
    }
    deleteCostId?.let { id ->
        ConfirmDialog(
            title = "Delete Cost Record?",
            body = "This record will be removed from spending analytics.",
            confirmText = "Delete",
            destructive = true,
            onConfirm = { onDeleteCost(id); deleteCostId = null },
            onDismiss = { deleteCostId = null },
        )
    }
}

private val LocalDateTimeSaver: Saver<LocalDateTime, String> = Saver(
    save = { it.toString() },
    restore = { runCatching { LocalDateTime.parse(it) }.getOrElse { LocalDateTime.now() } },
)

private val NullableUriSaver: Saver<Uri?, String> = Saver(
    save = { it?.toString().orEmpty() },
    restore = { if (it.isBlank()) null else Uri.parse(it) },
)

internal fun fuelUnitPricePrefill(
    existing: FuelEntryEntity?,
    fuels: List<FuelEntryEntity>,
    tankId: String,
    displayUnit: QuantityUnit = QuantityUnit.L,
): String {
    val rawCanonical = if (existing != null) existing.unitPriceDecimal
    else fuels.firstOrNull { it.tankId == tankId && it.unitPriceDecimal != null }?.unitPriceDecimal
    val dec = rawCanonical?.toDecimalOrNull() ?: return rawCanonical.orEmpty()
    return if (displayUnit.toCanonical.compareTo(BigDecimal.ONE) == 0) {
        dec.plain()
    } else {
        displayUnit.priceFromCanonical(dec).setScale(4, java.math.RoundingMode.HALF_EVEN).plain()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FuelFormScreen(
    vm: MainViewModel,
    state: MainUiState,
    editFuelId: String?,
    onDone: () -> Unit,
) {
    val active = state.activeVehicle ?: return
    val existing = remember(editFuelId, state.fuels) { state.fuels.firstOrNull { it.id == editFuelId } }
    val existingOdo = remember(existing, state.odoObservations) { existing?.let { f -> state.odoObservations.firstOrNull { it.id == f.odoId } } }
    val scope = rememberCoroutineScope()

    var selectedTankId by rememberSaveable(existing?.id) { mutableStateOf(existing?.tankId ?: state.tanks.firstOrNull()?.id.orEmpty()) }
    LaunchedEffect(state.tanks) {
        if (selectedTankId.isEmpty() && state.tanks.isNotEmpty()) {
            selectedTankId = existing?.tankId ?: state.tanks.first().id
        }
    }
    val selectedTankObj = remember(selectedTankId, state.tanks) { state.tanks.firstOrNull { it.id == selectedTankId } ?: state.tanks.firstOrNull() }
    val qtyUnit = selectedTankObj?.let { runCatching { QuantityUnit.valueOf(it.displayUnit) }.getOrNull() } ?: QuantityUnit.L
    val initOdo = remember(existingOdo) { existingOdo?.rawDecimal ?: "" }
    val initQty = remember(existing) { existing?.originalQuantity ?: "" }
    val initUnitPrice = remember(existing, selectedTankId, state.fuels, qtyUnit) {
        fuelUnitPricePrefill(existing, state.fuels, selectedTankId, qtyUnit)
    }
    val initPaid = remember(existing) { existing?.paidDecimal ?: "" }
    val initDiscount = remember(existing) { existing?.discountInputDecimal ?: "" }
    val initFillKind = remember(existing) { existing?.let { runCatching { FillKind.valueOf(it.fillKind) }.getOrNull() } ?: FillKind.FULL }
    val initMissed = remember(existing) { existing?.missedPrevious == 1 }
    val initExcl = remember(existing) { existing?.let { if (it.excludedDistanceM > 0) (it.excludedDistanceM / 1000.0).toString() else "" } ?: "" }
    val initBefore = remember(existing, qtyUnit) {
        existing?.beforeLevelDecimal?.toDecimalOrNull()?.let { qtyUnit.fromCanonical(it).setScale(4, java.math.RoundingMode.HALF_EVEN).plain() } ?: ""
    }
    val initAfter = remember(existing, qtyUnit) {
        existing?.afterLevelDecimal?.toDecimalOrNull()?.let { qtyUnit.fromCanonical(it).setScale(4, java.math.RoundingMode.HALF_EVEN).plain() } ?: ""
    }
    val initStation = remember(existing) { existing?.stationLabel ?: "" }
    val initCity = remember(existing) { existing?.city ?: "" }
    val initNotes = remember(existing) { existing?.notes ?: "" }
    val initDateTime = remember(existing, active.timezone) {
        existing?.let { runCatching { LocalDateTime.parse(it.localDatetime) }.getOrNull() }
            ?: LocalDateTime.now(ZoneId.of(active.timezone))
    }

    var fuelFamily by rememberSaveable(existing?.id, selectedTankId) {
        mutableStateOf(
            existing?.let { runCatching { FuelFamily.valueOf(it.fuelType) }.getOrNull() }
                ?: selectedTankObj?.let { runCatching { FuelFamily.valueOf(it.fuelFamily) }.getOrNull() }
                ?: FuelFamily.PETROL
        )
    }
    var showMoreDetails by rememberSaveable(existing?.id) {
        mutableStateOf(
            existing != null && (
                !existing.discountInputDecimal.isNullOrBlank() ||
                    existing.missedPrevious == 1 ||
                    existing.excludedDistanceM > 0L ||
                    !existing.city.isNullOrBlank() ||
                    existing.weatherId != null
                )
        )
    }
    var entryDateTime by rememberSaveable(existing?.id, stateSaver = LocalDateTimeSaver) { mutableStateOf(initDateTime) }
    var odoText by rememberSaveable(initOdo) { mutableStateOf(initOdo) }
    var qtyText by rememberSaveable(initQty) { mutableStateOf(initQty) }
    var unitPriceText by rememberSaveable(initUnitPrice) { mutableStateOf(initUnitPrice) }
    var unitPriceEditedByUser by rememberSaveable(existing?.id, selectedTankId) { mutableStateOf(existing != null) }
    var paidText by rememberSaveable(initPaid) { mutableStateOf(initPaid) }
    var discountText by rememberSaveable(initDiscount) { mutableStateOf(initDiscount) }
    var fillKind by rememberSaveable(initFillKind) { mutableStateOf(initFillKind) }
    var missedPrevious by rememberSaveable(initMissed) { mutableStateOf(initMissed) }
    var excludedKmText by rememberSaveable(initExcl) { mutableStateOf(initExcl) }
    var beforePctText by rememberSaveable(initBefore) { mutableStateOf(initBefore) }
    var afterPctText by rememberSaveable(initAfter) { mutableStateOf(initAfter) }
    var stationText by rememberSaveable(initStation) { mutableStateOf(initStation) }
    var cityText by rememberSaveable(initCity) { mutableStateOf(initCity) }
    var notesText by rememberSaveable(initNotes) { mutableStateOf(initNotes) }
    var weatherText by rememberSaveable { mutableStateOf("") }
    var weatherId by rememberSaveable(existing?.id) { mutableStateOf(existing?.weatherId) }
    var attachUri by rememberSaveable(stateSaver = NullableUriSaver) { mutableStateOf<Uri?>(null) }
    var ocrResult by remember { mutableStateOf<OcrScanResult?>(null) }
    var errorMsg by rememberSaveable { mutableStateOf<String?>(null) }
    var needResetConfirm by rememberSaveable { mutableStateOf<String?>(null) }
    var needJumpConfirm by rememberSaveable { mutableStateOf<String?>(null) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    var cameraScanMode by remember { mutableStateOf<ScanMode?>(null) }

    val hasEdits = if (existing == null) {
        odoText.isNotEmpty() || qtyText.isNotEmpty() || paidText.isNotEmpty() || unitPriceText.isNotEmpty() || notesText.isNotEmpty() || attachUri != null
    } else {
        odoText != initOdo || qtyText != initQty || unitPriceText != initUnitPrice || paidText != initPaid ||
            discountText != initDiscount || fillKind != initFillKind || missedPrevious != initMissed ||
            excludedKmText != initExcl || stationText != initStation || cityText != initCity || notesText != initNotes ||
            entryDateTime != initDateTime || attachUri != null
    }
    BackHandler(enabled = hasEdits) { showDiscardDialog = true }

    val receiptPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            attachUri = uri
            scope.launch { ocrResult = vm.scanReceipt(uri) }
        }
    }

    val tank = selectedTankObj
    val distUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM)

    val priceResolution = remember(qtyText, unitPriceText, paidText, discountText, unitPriceEditedByUser) {
        val qtyDec = qtyText.toDecimalOrNull()
        val paidDec = paidText.toDecimalOrNull()
        val effectiveUnitPrice = if (!unitPriceEditedByUser && qtyDec != null && paidDec != null) {
            null
        } else {
            unitPriceText.toDecimalOrNull()
        }
        PriceMath.resolve(
            quantity = qtyDec,
            unitPrice = effectiveUnitPrice,
            paid = paidDec,
            currency = active.currency,
            discount = discountText.toDecimalOrNull(),
        )
    }

    fun buildFuelCommand(
        approveReset: Boolean = false,
        approveJump: Boolean = false,
    ): SaveFuelCommand? {
        val odoV = odoText.toDecimalOrNull()
        if (odoText.isNotBlank() && odoV == null) { errorMsg = "Invalid odometer value: '$odoText'"; return null }
        val typedQty = if (qtyText.isBlank()) null else qtyText.toDecimalOrNull()
        if (qtyText.isNotBlank() && typedQty == null) { errorMsg = "Invalid quantity value: '$qtyText'"; return null }
        val typedPrice = if (unitPriceText.isBlank()) null else unitPriceText.toDecimalOrNull()
        if (unitPriceText.isNotBlank() && typedPrice == null) { errorMsg = "Invalid unit price: '$unitPriceText'"; return null }
        val typedPaid = if (paidText.isBlank()) null else paidText.toDecimalOrNull()
        if (paidText.isNotBlank() && typedPaid == null) { errorMsg = "Invalid total paid: '$paidText'"; return null }
        val typedDiscount = if (discountText.isBlank()) null else discountText.toDecimalOrNull()
        if (discountText.isNotBlank() && typedDiscount == null) { errorMsg = "Invalid discount: '$discountText'"; return null }
        val typedExcl = if (excludedKmText.isBlank()) null else excludedKmText.toDecimalOrNull()
        if (excludedKmText.isNotBlank() && typedExcl == null) { errorMsg = "Invalid excluded distance: '$excludedKmText'"; return null }
        val typedBefore = if (beforePctText.isBlank()) null else beforePctText.toDecimalOrNull()
        if (beforePctText.isNotBlank() && typedBefore == null) { errorMsg = "Invalid before-level value: '$beforePctText'"; return null }
        val typedAfter = if (afterPctText.isBlank()) null else afterPctText.toDecimalOrNull()
        if (afterPctText.isNotBlank() && typedAfter == null) { errorMsg = "Invalid after-level value: '$afterPctText'"; return null }

        val qV = priceResolution.quantity ?: typedQty
        if (odoV == null || qV == null) {
            errorMsg = "Odometer and fuel quantity are required."
            return null
        }
        val exclM = typedExcl?.let { distUnit.toMetres(it) } ?: 0L
        return SaveFuelCommand(
            id = existing?.id,
            vehicleId = active.id,
            tankId = tank?.id.orEmpty(),
            localDateTime = entryDateTime,
            zone = active.timezone,
            odoRaw = odoV,
            odoUnit = distUnit,
            fuelType = fuelFamily,
            quantity = qV,
            quantityUnit = qtyUnit,
            unitPrice = priceResolution.unitPrice,
            paid = priceResolution.paid,
            discount = typedDiscount,
            discountInput = typedDiscount,
            currency = active.currency,
            fillKind = fillKind,
            missedPrevious = missedPrevious,
            excludedDistanceM = exclM,
            beforeLevel = typedBefore,
            afterLevel = typedAfter,
            stationLabel = stationText,
            city = cityText,
            weatherId = weatherId,
            notes = notesText,
            approveOdometerReset = approveReset,
            resetReason = if (approveReset) "OWNER_CONFIRMED_RESET" else null,
            approveLargeOdometerJump = approveJump,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Add Fuel" else "Edit Fuel") },
                navigationIcon = {
                    IconButton(onClick = { if (hasEdits) showDiscardDialog = true else onDone() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { cameraScanMode = ScanMode.RECEIPT_PUMP }) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = "Camera scan")
                    }
                    IconButton(onClick = { receiptPicker.launch("image/*") }) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = "Scan receipt")
                    }
                },
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier.padding(pad).imePadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (errorMsg != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(errorMsg!!, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }

            if (state.tanks.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.tanks.forEach { t ->
                        FilterChip(selected = t.id == selectedTankId, onClick = { selectedTankId = t.id }, label = { Text(t.name) })
                    }
                }
            }

            DateTimeSelectorRow(dateTime = entryDateTime, onDateTimeChange = { entryDateTime = it })

            OutlinedTextField(
                value = odoText,
                onValueChange = { odoText = it },
                label = { Text("Odometer (${distUnit.label})") },
                supportingText = state.latestOdoM?.let { { Text("Latest: ${formatDistance(it, distUnit)}") } },
                trailingIcon = {
                    IconButton(onClick = { cameraScanMode = ScanMode.ODOMETER }) {
                        Icon(Icons.Default.Speed, contentDescription = "Scan odometer")
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it },
                    label = { Text("Quantity (${qtyUnit.label})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                val priceUnitSuffix = if (qtyUnit == QuantityUnit.L) "" else "/${qtyUnit.label}"
                OutlinedTextField(
                    value = unitPriceText,
                    onValueChange = { unitPriceText = it; unitPriceEditedByUser = true },
                    label = { Text("Unit Price (${active.currency}$priceUnitSuffix)") },
                    placeholder = priceResolution.unitPrice?.let { { Text(it.plain()) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = paidText,
                    onValueChange = { paidText = it },
                    label = { Text("Total Paid (${active.currency})") },
                    placeholder = priceResolution.paid?.let { { Text(it.plain()) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (priceResolution.conflict) {
                Text(
                    "Note: Quantity × Unit Price differs from Total Paid by ${priceResolution.conflictDelta?.abs()?.plain()}. Entered values will be preserved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Text("Fill Type", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(FillKind.FULL, FillKind.PARTIAL, FillKind.VIRTUAL).forEach { k ->
                    val label = if (k == FillKind.VIRTUAL) "Gauge Level" else k.name
                    FilterChip(selected = fillKind == k, onClick = { fillKind = k }, label = { Text(label) })
                }
            }

            if (fillKind == FillKind.VIRTUAL) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = beforePctText, onValueChange = { beforePctText = it }, label = { Text("Before level (${qtyUnit.label})") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = afterPctText, onValueChange = { afterPctText = it }, label = { Text("After level (${qtyUnit.label})") }, modifier = Modifier.weight(1f))
                }
            }

            val quickStations = remember(state.favorites, state.stations, state.fuels) {
                val favNames = state.favorites.mapNotNull { fav -> state.stations.firstOrNull { it.id == fav.stationId }?.name }
                val recentNames = state.fuels.mapNotNull { it.stationLabel?.trim()?.takeIf(String::isNotEmpty) }
                (favNames + recentNames).distinct().take(5)
            }
            if (quickStations.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickStations.forEach { stName ->
                        FilterChip(
                            selected = stationText.equals(stName, ignoreCase = true),
                            onClick = {
                                stationText = stName
                                if (unitPriceText.isBlank()) {
                                    val stObj = state.stations.firstOrNull { it.name.equals(stName, ignoreCase = true) }
                                    val stPrice = stObj?.let { s ->
                                        state.stationPrices.firstOrNull { it.stationId == s.id && it.currency == active.currency }?.priceDecimal
                                    }
                                    if (!stPrice.isNullOrBlank()) unitPriceText = stPrice
                                }
                            },
                            label = { Text(stName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            OutlinedTextField(value = stationText, onValueChange = { stationText = it }, label = { Text("Station (optional)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = notesText, onValueChange = { notesText = it }, label = { Text("Notes (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())

            TextButton(onClick = { showMoreDetails = !showMoreDetails }) {
                Icon(if (showMoreDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (showMoreDetails) "Hide extra details" else "More details (discount, weather, excluded distance)")
            }

            if (showMoreDetails) {
                OutlinedTextField(
                    value = discountText,
                    onValueChange = { discountText = it },
                    label = { Text("Discount (${active.currency})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = missedPrevious, onCheckedChange = { missedPrevious = it })
                    Text("Missed previous fill-up (break interval)")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = cityText, onValueChange = { cityText = it }, label = { Text("City (optional)") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = excludedKmText,
                        onValueChange = { excludedKmText = it },
                        label = { Text("Excluded (${distUnit.label})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = weatherText, onValueChange = { weatherText = it }, label = { Text("Weather (manual or opt-in)") }, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        scope.launch {
                            val todayInZone = java.time.LocalDate.now(ZoneId.of(active.timezone))
                            val savedLoc = if (existing?.latitude != null && existing.longitude != null) {
                                com.pvl.domain.GeoPoint(existing.latitude, existing.longitude)
                            } else null
                            val loc = when {
                                savedLoc != null -> savedLoc
                                entryDateTime.toLocalDate() != todayInZone -> {
                                    weatherText = "Historical fill has no saved location; enter weather manually."
                                    return@launch
                                }
                                else -> vm.resolveReferenceLocation()
                            }
                            if (loc == null) {
                                weatherText = "Location unavailable; enter weather manually."
                                return@launch
                            }
                            val inst = entryDateTime.atZone(ZoneId.of(active.timezone)).toInstant()
                            when (val r = vm.container.weatherProvider.fetchAt(loc, inst, state.prefs.weatherOptIn)) {
                                is ProviderResult.Ok -> {
                                    weatherText = "${r.value.temperatureC}°C ${r.value.condition}"
                                    val wid = UUID.randomUUID().toString()
                                    vm.container.db.fuelDao().upsertWeather(
                                        WeatherObservationEntity(wid, r.value.observedMs, r.value.temperatureC, r.value.condition, r.value.humidityPercent, r.value.source, "OK", r.value.rawJson)
                                    )
                                    weatherId = wid
                                }
                                is ProviderResult.Err -> weatherText = r.error.describe()
                            }
                        }
                    }) { Text("Fetch") }
                }
            }

            if (attachUri != null) {
                Text("Receipt image attached", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (existing != null) {
                val attsFlow = remember(existing.id) { vm.container.db.mediaDao().observeForFuel(existing.id) }
                AttachedReceiptsStrip(vm = vm, attachmentsFlow = attsFlow)
            }

            Button(
                onClick = {
                    val cmd = buildFuelCommand() ?: return@Button
                    scope.launch(Dispatchers.Main) {
                        val res = withContext(Dispatchers.IO) { vm.saveFuel(cmd, attachUri) }
                        when (res) {
                            is DomainResult.Ok -> { vm.notify("Fuel entry saved"); onDone() }
                            is DomainResult.Err -> {
                                val err = res.error
                                if (err is DomainError.Validation && err.code == "LOWER_THAN_PREVIOUS") {
                                    needResetConfirm = err.detail
                                } else if (err is DomainError.Validation && err.code == "IMPLAUSIBLE_JUMP") {
                                    needJumpConfirm = err.detail
                                } else {
                                    errorMsg = err.describe()
                                }
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("Save Fuel Entry") }
            Spacer(Modifier.height(80.dp))
        }
    }

    needResetConfirm?.let { detail ->
        ConfirmDialog(
            title = "Confirm Odometer Reset?",
            body = detail,
            confirmText = "Create Reset Segment",
            onConfirm = {
                val cmd = buildFuelCommand(approveReset = true) ?: return@ConfirmDialog
                needResetConfirm = null
                scope.launch(Dispatchers.Main) {
                    val res = withContext(Dispatchers.IO) { vm.saveFuel(cmd, attachUri) }
                    if (res is DomainResult.Ok) { vm.notify("Fuel entry saved"); onDone() } else errorMsg = (res as DomainResult.Err).error.describe()
                }
            },
            onDismiss = { needResetConfirm = null },
        )
    }

    needJumpConfirm?.let { detail ->
        ConfirmDialog(
            title = "Confirm Large Odometer Jump?",
            body = detail,
            confirmText = "Save Reading",
            onConfirm = {
                val cmd = buildFuelCommand(approveJump = true) ?: return@ConfirmDialog
                needJumpConfirm = null
                scope.launch(Dispatchers.Main) {
                    val res = withContext(Dispatchers.IO) { vm.saveFuel(cmd, attachUri) }
                    if (res is DomainResult.Ok) { vm.notify("Fuel entry saved"); onDone() } else errorMsg = (res as DomainResult.Err).error.describe()
                }
            },
            onDismiss = { needJumpConfirm = null },
        )
    }

    ocrResult?.let { ocr ->
        AlertDialog(
            onDismissRequest = { ocrResult = null },
            title = { Text("Receipt OCR Candidates") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(ocr.note, style = MaterialTheme.typography.bodySmall)
                    Text("Station: ${ocr.candidates.stationLine ?: "-"}")
                    Text("Quantity: ${ocr.candidates.quantity?.plain() ?: "Unconfirmed"}")
                    Text("Unit price: ${ocr.candidates.unitPrice?.plain() ?: "Unconfirmed"}")
                    Text("Total: ${ocr.candidates.total?.plain() ?: "Unconfirmed"}")
                    ocr.candidates.odometer?.let { Text("Odometer: ${it.plain()}") }
                }
            },
            confirmButton = {
                Button(onClick = {
                    ocr.candidates.quantity?.let { qtyText = it.plain() }
                    ocr.candidates.unitPrice?.let { unitPriceText = it.plain() }
                    ocr.candidates.total?.let { paidText = it.plain() }
                    ocr.candidates.stationLine?.let { if (stationText.isBlank()) stationText = it }
                    ocr.candidates.odometer?.let { if (odoText.isBlank()) odoText = it.plain() }
                    ocrResult = null
                }) { Text("Apply to Form") }
            },
            dismissButton = { TextButton(onClick = { ocrResult = null }) { Text("Dismiss") } },
        )
    }

    if (showDiscardDialog) {
        ConfirmDialog(
            title = "Discard unsaved changes?",
            body = "Your edits on this fuel form have not been saved.",
            confirmText = "Discard",
            destructive = true,
            onConfirm = { showDiscardDialog = false; onDone() },
            onDismiss = { showDiscardDialog = false },
        )
    }

    cameraScanMode?.let { mode ->
        CameraScannerDialog(
            mode = mode,
            stagingDir = vm.container.mediaStore.stagingDir,
            onCaptured = { uri ->
                cameraScanMode = null
                scope.launch {
                    if (mode == ScanMode.ODOMETER) {
                        val (_, reading) = vm.scanOdometer(uri)
                        if (reading != null) {
                            odoText = reading.plain()
                            vm.notify("Odometer scanned: ${reading.plain()}")
                        } else {
                            vm.notify("Could not read odometer digits cleanly; enter manually.")
                        }
                    } else {
                        attachUri = uri
                        ocrResult = vm.scanReceipt(uri)
                    }
                }
            },
            onDismiss = { cameraScanMode = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CostFormScreen(
    vm: MainViewModel,
    state: MainUiState,
    editCostId: String?,
    onDone: () -> Unit,
) {
    val active = state.activeVehicle ?: return
    val existing = remember(editCostId, state.costs) { state.costs.firstOrNull { it.id == editCostId } }
    val existingOdo = remember(existing, state.odoObservations) { existing?.odoId?.let { oid -> state.odoObservations.firstOrNull { it.id == oid } } }
    val scope = rememberCoroutineScope()

    val initTitle = remember(existing) { existing?.title ?: "" }
    val initCategoryId = remember(existing, state.costCategories) { existing?.categoryId ?: state.costCategories.firstOrNull()?.id ?: "cat_service" }
    val initDirection = remember(existing) { existing?.let { Direction.valueOf(it.direction) } ?: Direction.EXPENSE }
    val initAmount = remember(existing) { existing?.amountDecimal ?: "" }
    val initOdo = remember(existingOdo) { existingOdo?.rawDecimal ?: "" }
    val initVendor = remember(existing) { existing?.vendor ?: "" }
    val initNotes = remember(existing) { existing?.notes ?: "" }
    val initDateTime = remember(existing, active.timezone) {
        existing?.let { runCatching { LocalDateTime.parse(it.localDatetime) }.getOrNull() }
            ?: LocalDateTime.now(ZoneId.of(active.timezone))
    }

    var title by rememberSaveable(initTitle) { mutableStateOf(initTitle) }
    var categoryId by rememberSaveable(initCategoryId) { mutableStateOf(initCategoryId) }
    var direction by rememberSaveable(initDirection) { mutableStateOf(initDirection) }
    var amountText by rememberSaveable(initAmount) { mutableStateOf(initAmount) }
    var odoText by rememberSaveable(initOdo) { mutableStateOf(initOdo) }
    var vendorText by rememberSaveable(initVendor) { mutableStateOf(initVendor) }
    var notesText by rememberSaveable(initNotes) { mutableStateOf(initNotes) }
    var entryDateTime by rememberSaveable(existing?.id, stateSaver = LocalDateTimeSaver) { mutableStateOf(initDateTime) }
    var newCategoryName by rememberSaveable { mutableStateOf("") }
    var attachUri by rememberSaveable(stateSaver = NullableUriSaver) { mutableStateOf<Uri?>(null) }
    var showCameraScanner by remember { mutableStateOf(false) }
    var errorMsg by rememberSaveable { mutableStateOf<String?>(null) }
    var needResetConfirm by rememberSaveable { mutableStateOf<String?>(null) }
    var needJumpConfirm by rememberSaveable { mutableStateOf<String?>(null) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }

    val hasEdits = if (existing == null) {
        title.isNotEmpty() || amountText.isNotEmpty() || odoText.isNotEmpty() || vendorText.isNotEmpty() || notesText.isNotEmpty() || attachUri != null
    } else {
        title != initTitle || categoryId != initCategoryId || direction != initDirection ||
            amountText != initAmount || odoText != initOdo || vendorText != initVendor ||
            notesText != initNotes || entryDateTime != initDateTime || attachUri != null
    }
    BackHandler(enabled = hasEdits) { showDiscardDialog = true }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            attachUri = uri
            scope.launch {
                val res = vm.scanReceipt(uri)
                if (res != null) {
                    if (amountText.isBlank()) res.candidates.total?.let { amountText = it.plain() }
                    if (vendorText.isBlank()) res.candidates.stationLine?.let { vendorText = it }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Add Expense / Income" else "Edit Cost") },
                navigationIcon = {
                    IconButton(onClick = { if (hasEdits) showDiscardDialog = true else onDone() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { showCameraScanner = true }) { Icon(Icons.Default.PhotoCamera, contentDescription = "Camera receipt") }
                    IconButton(onClick = { picker.launch("image/*") }) { Icon(Icons.Default.AttachFile, contentDescription = "Attach receipt") }
                },
            )
        }
    ) { pad ->
        Column(modifier = Modifier.padding(pad).imePadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (errorMsg != null) Text(errorMsg!!, color = MaterialTheme.colorScheme.error)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = direction == Direction.EXPENSE, onClick = { direction = Direction.EXPENSE }, label = { Text("Expense") })
                FilterChip(selected = direction == Direction.INCOME, onClick = { direction = Direction.INCOME }, label = { Text("Income") })
            }

            if (existing == null) {
                val quickPresets = remember {
                    listOf(
                        "Engine Oil" to "cat_oil",
                        "Parking" to "cat_parking",
                        "Toll" to "cat_toll",
                        "Wash" to "cat_wash",
                        "Service" to "cat_service",
                        "Insurance" to "cat_insurance",
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.templates.filter { it.status == "ACTIVE" }.forEach { tmpl ->
                        AssistChip(
                            onClick = {
                                title = tmpl.title
                                categoryId = tmpl.categoryId
                                direction = runCatching { Direction.valueOf(tmpl.direction) }.getOrDefault(Direction.EXPENSE)
                                tmpl.amountDecimal?.let { amountText = it }
                            },
                            label = { Text(tmpl.title) },
                        )
                    }
                    quickPresets.forEach { (presetTitle, presetCat) ->
                        AssistChip(
                            onClick = {
                                title = presetTitle
                                if (state.costCategories.any { it.id == presetCat }) categoryId = presetCat
                                direction = Direction.EXPENSE
                            },
                            label = { Text(presetTitle) },
                        )
                    }
                }
            }

            DateTimeSelectorRow(dateTime = entryDateTime, onDateTimeChange = { entryDateTime = it })

            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = amountText, onValueChange = { amountText = it },
                label = { Text("Amount (${active.currency}, blank = unknown)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = odoText, onValueChange = { odoText = it },
                label = { Text("Odometer (${active.distanceUnit}, optional)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            Text("Category", style = MaterialTheme.typography.labelMedium)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.costCategories.filter { it.archived == 0 }.forEach { cat ->
                    FilterChip(selected = cat.id == categoryId, onClick = { categoryId = cat.id }, label = { Text(cat.name) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = newCategoryName, onValueChange = { newCategoryName = it }, label = { Text("New category") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { vm.addCostCategory(newCategoryName); newCategoryName = "" }) { Text("Add") }
            }

            OutlinedTextField(value = vendorText, onValueChange = { vendorText = it }, label = { Text("Vendor / Place (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = notesText, onValueChange = { notesText = it }, label = { Text("Notes (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())

            if (attachUri != null) {
                Text("Receipt image attached", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (existing != null) {
                val attsFlow = remember(existing.id) { vm.container.db.mediaDao().observeForCost(existing.id) }
                AttachedReceiptsStrip(vm = vm, attachmentsFlow = attsFlow)
            }

            fun buildCostCommand(approveReset: Boolean = false, approveJump: Boolean = false): SaveCostCommand? {
                val amt = if (amountText.isBlank()) null else amountText.toDecimalOrNull()
                if (amountText.isNotBlank() && amt == null) { errorMsg = "Invalid amount: '$amountText'"; return null }
                val odoV = if (odoText.isBlank()) null else odoText.toDecimalOrNull()
                if (odoText.isNotBlank() && odoV == null) { errorMsg = "Invalid odometer: '$odoText'"; return null }
                return SaveCostCommand(
                    id = existing?.id,
                    vehicleId = active.id,
                    categoryId = categoryId,
                    title = title,
                    localDateTime = entryDateTime,
                    zone = active.timezone,
                    odoRaw = odoV,
                    odoUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM),
                    amount = amt,
                    currency = active.currency,
                    direction = direction,
                    vendor = vendorText,
                    notes = notesText,
                    approveOdometerReset = approveReset,
                    resetReason = if (approveReset) "OWNER_CONFIRMED_RESET" else null,
                    approveLargeOdometerJump = approveJump,
                )
            }

            Button(
                onClick = {
                    val cmd = buildCostCommand() ?: return@Button
                    scope.launch(Dispatchers.Main) {
                        val res = withContext(Dispatchers.IO) { vm.saveCost(cmd, attachUri) }
                        when (res) {
                            is DomainResult.Ok -> { vm.notify("Cost saved"); onDone() }
                            is DomainResult.Err -> {
                                val err = res.error
                                if (err is DomainError.Validation && err.code == "LOWER_THAN_PREVIOUS") {
                                    needResetConfirm = err.detail
                                } else if (err is DomainError.Validation && err.code == "IMPLAUSIBLE_JUMP") {
                                    needJumpConfirm = err.detail
                                } else {
                                    errorMsg = err.describe()
                                }
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("Save") }
            Spacer(Modifier.height(80.dp))
        }
    }

    needResetConfirm?.let { detail ->
        ConfirmDialog(
            title = "Confirm Odometer Reset?",
            body = detail,
            confirmText = "Create Reset Segment",
            onConfirm = {
                val amt = if (amountText.isBlank()) null else amountText.toDecimalOrNull()
                val cmd = SaveCostCommand(
                    id = existing?.id,
                    vehicleId = active.id,
                    categoryId = categoryId,
                    title = title,
                    localDateTime = entryDateTime,
                    zone = active.timezone,
                    odoRaw = odoText.toDecimalOrNull(),
                    odoUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM),
                    amount = amt,
                    currency = active.currency,
                    direction = direction,
                    vendor = vendorText,
                    notes = notesText,
                    approveOdometerReset = true,
                    resetReason = "OWNER_CONFIRMED_RESET",
                )
                needResetConfirm = null
                scope.launch(Dispatchers.Main) {
                    val res = withContext(Dispatchers.IO) { vm.saveCost(cmd, attachUri) }
                    if (res is DomainResult.Ok) { vm.notify("Cost saved"); onDone() } else errorMsg = (res as DomainResult.Err).error.describe()
                }
            },
            onDismiss = { needResetConfirm = null },
        )
    }

    needJumpConfirm?.let { detail ->
        ConfirmDialog(
            title = "Confirm Large Odometer Jump?",
            body = detail,
            confirmText = "Save Reading",
            onConfirm = {
                val amt = if (amountText.isBlank()) null else amountText.toDecimalOrNull()
                val cmd = SaveCostCommand(
                    id = existing?.id,
                    vehicleId = active.id,
                    categoryId = categoryId,
                    title = title,
                    localDateTime = entryDateTime,
                    zone = active.timezone,
                    odoRaw = odoText.toDecimalOrNull(),
                    odoUnit = runCatching { DistanceUnit.valueOf(active.distanceUnit) }.getOrDefault(DistanceUnit.KM),
                    amount = amt,
                    currency = active.currency,
                    direction = direction,
                    vendor = vendorText,
                    notes = notesText,
                    approveLargeOdometerJump = true,
                )
                needJumpConfirm = null
                scope.launch(Dispatchers.Main) {
                    val res = withContext(Dispatchers.IO) { vm.saveCost(cmd, attachUri) }
                    if (res is DomainResult.Ok) { vm.notify("Cost saved"); onDone() } else errorMsg = (res as DomainResult.Err).error.describe()
                }
            },
            onDismiss = { needJumpConfirm = null },
        )
    }

    if (showDiscardDialog) {
        ConfirmDialog(
            title = "Discard unsaved changes?",
            body = "Your edits on this cost form have not been saved.",
            confirmText = "Discard",
            destructive = true,
            onConfirm = { showDiscardDialog = false; onDone() },
            onDismiss = { showDiscardDialog = false },
        )
    }

    if (showCameraScanner) {
        CameraScannerDialog(
            mode = ScanMode.RECEIPT_PUMP,
            stagingDir = vm.container.mediaStore.stagingDir,
            onCaptured = { uri ->
                showCameraScanner = false
                attachUri = uri
                scope.launch {
                    val res = vm.scanReceipt(uri)
                    if (res != null) {
                        if (amountText.isBlank()) res.candidates.total?.let { amountText = it.plain() }
                        if (vendorText.isBlank()) res.candidates.stationLine?.let { vendorText = it }
                    }
                }
            },
            onDismiss = { showCameraScanner = false },
        )
    }
}

@Composable
private fun AttachedReceiptsStrip(
    vm: MainViewModel,
    attachmentsFlow: Flow<List<AttachmentEntity>>,
) {
    val attachments by attachmentsFlow.collectAsState(initial = emptyList())
    var loaded by remember { mutableStateOf<List<Triple<AttachmentEntity, MediaEntity, Bitmap?>>>(emptyList()) }
    var activePreview by remember { mutableStateOf<Pair<AttachmentEntity, MediaEntity>?>(null) }
    LaunchedEffect(attachments) {
        if (attachments.isEmpty()) {
            loaded = emptyList()
            return@LaunchedEffect
        }
        loaded = withContext(Dispatchers.IO) {
            val mediaMap = vm.container.db.mediaDao().getMediaByIds(attachments.map { it.mediaId }.distinct()).associateBy { it.id }
            attachments.mapNotNull { att ->
                val m = mediaMap[att.mediaId] ?: return@mapNotNull null
                val bmp = vm.container.mediaStore.loadBoundedThumbnail(m.relativePath, maxDimPx = 512)
                Triple(att, m, bmp)
            }
        }
    }
    if (loaded.isNotEmpty()) {
        Text("Attached Receipts (${loaded.size}) • Tap to zoom/delete", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            loaded.forEach { (att, media, bmp) ->
                OutlinedCard(
                    onClick = { activePreview = att to media },
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = media.originalFilename ?: "Receipt image",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(120.dp),
                            )
                        } else {
                            Icon(Icons.Default.BrokenImage, contentDescription = null, modifier = Modifier.size(48.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            (att.caption ?: media.originalFilename ?: media.relativePath).take(22),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }

    activePreview?.let { (att, media) ->
        MediaLightboxDialog(
            vm = vm,
            attachment = att,
            media = media,
            onDismiss = { activePreview = null },
        )
    }
}

private data class TimelineItem(val key: String, val dt: String, val title: String, val right: String, val kind: Int)
