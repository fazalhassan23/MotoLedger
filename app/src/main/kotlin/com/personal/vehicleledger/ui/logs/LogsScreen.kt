package com.personal.vehicleledger.ui.logs

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.AttachmentEntity
import com.personal.vehicleledger.data.db.MediaEntity
import com.personal.vehicleledger.ui.components.LedgerTabRow
import com.personal.vehicleledger.ui.components.ScreenHeader
import com.personal.vehicleledger.ui.components.currentLocale
import com.personal.vehicleledger.ui.components.formatDay
import com.personal.vehicleledger.ui.components.formatDayTime
import com.personal.vehicleledger.ui.components.humanizeFillKind
import com.personal.vehicleledger.ui.components.humanizeFuel
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.NoVehicleState
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.MediaLightboxDialog
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.VehicleSwitcherBar
import com.personal.vehicleledger.ui.components.formatDistance
import com.personal.vehicleledger.ui.components.formatMoney
import com.personal.vehicleledger.ui.components.formatQuantity
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.personal.vehicleledger.ui.theme.LedgerTone
import com.pvl.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode

@OptIn(ExperimentalLayoutApi::class)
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
    onAddVehicle: () -> Unit = {},
) {
    var tab by remember { mutableIntStateOf(0) } // 0=Fuel, 1=Costs, 2=Timeline
    var query by remember { mutableStateOf("") }
    var deleteFuelId by remember { mutableStateOf<String?>(null) }
    var deleteCostId by remember { mutableStateOf<String?>(null) }
    val active = state.activeVehicle
    var visibleLimit by remember(tab, query, active?.id) { mutableIntStateOf(100) }

    if (active == null) {
        if (state.isLoading) return
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            NoVehicleState(onAddVehicle)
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

    val locale = currentLocale()

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.nav_logs), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            VehicleSwitcherBar(
                vehicles = state.vehicles,
                activeVehicle = active,
                onSelectVehicle = onSelectVehicle,
                compact = true,
            )
        }
        LedgerTabRow(
            titles = listOf(
                "Fuel (${filteredFuels.size})",
                "Costs (${filteredCosts.size})",
                stringResource(R.string.logs_timeline),
            ),
            selectedIndex = tab,
            onSelect = { tab = it },
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.logs_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )

        Box(modifier = Modifier.weight(1f)) {
            when (tab) {
                0 -> {
                    if (filteredFuels.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(16.dp)) {
                            EmptyStateCard("No Fuel Entries", "Log your first fill-up offline.", "+ Add Fuel", Icons.Default.LocalGasStation, onAddFuel)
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

                                LedgerEntryCard(
                                    icon = Icons.Default.LocalGasStation,
                                    tone = LedgerTheme.colors.fuel,
                                    title = "${formatQuantity(f.originalQuantity, f.originalUnit)} ${humanizeFuel(f.fuelType)}",
                                    amount = formatMoney(f.paidDecimal, f.currency, state.prefs.privacyMode),
                                    dateTime = formatDayTime(f.localDatetime, locale),
                                    note = listOfNotNull(f.stationLabel, f.notes).filter { it.isNotBlank() }.joinToString(" — "),
                                    deleteDescription = "Delete fuel entry",
                                    onClick = { onEditFuel(f.id) },
                                    onDelete = { deleteFuelId = f.id },
                                ) {
                                    odo?.let { EntryDetail(formatDistance(it.logicalM, distUnit)) }
                                    econ?.let { StatusPill("$it ${econUnit.label}", LedgerTheme.colors.economy) }
                                    if (f.fillKind != FillKind.FULL.name) StatusPill(humanizeFillKind(f.fillKind), LedgerTheme.colors.neutral)
                                    if (f.missedPrevious == 1) StatusPill("Missed previous", LedgerTheme.colors.fuel)
                                }
                            }
                            if (filteredFuels.size > visibleLimit) {
                                item(key = "load_more_fuel") {
                                    SecondaryButton(onClick = { visibleLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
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
                            EmptyStateCard("No Cost Entries", "Track maintenance, insurance, tolls, or vehicle income.", "+ Add Cost", Icons.Default.Receipt, onAddCost)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filteredCosts.take(visibleLimit), key = { it.id }) { c ->
                                val catName = catById[c.categoryId]?.name ?: "Other"
                                val isIncome = c.direction == "INCOME"
                                LedgerEntryCard(
                                    icon = if (isIncome) Icons.Default.Savings else Icons.Default.Receipt,
                                    tone = if (isIncome) LedgerTheme.colors.economy else LedgerTheme.colors.odometer,
                                    title = c.title,
                                    amount = (if (isIncome) "+" else "") + formatMoney(c.amountDecimal, c.currency, state.prefs.privacyMode),
                                    amountColor = if (isIncome) LedgerTheme.colors.economy.content else MaterialTheme.colorScheme.onSurface,
                                    dateTime = formatDay(c.localDatetime, locale),
                                    note = c.notes.orEmpty(),
                                    deleteDescription = "Delete cost entry",
                                    onClick = { onEditCost(c.id) },
                                    onDelete = { deleteCostId = c.id },
                                ) {
                                    StatusPill(catName, LedgerTheme.colors.neutral)
                                    if (c.status == "DRAFT") StatusPill("Draft", LedgerTheme.colors.fuel)
                                }
                            }
                            if (filteredCosts.size > visibleLimit) {
                                item(key = "load_more_cost") {
                                    SecondaryButton(onClick = { visibleLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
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
                    val privacyMode = state.prefs.privacyMode
                    val timeline = remember(filteredFuels, filteredCosts, filteredTrips, privacyMode, distUnit) {
                        (filteredFuels.map { TimelineItem("f_${it.id}", it.localDatetime, TIMELINE_FUEL) { "${formatQuantity(it.originalQuantity, it.originalUnit)} ${humanizeFuel(it.fuelType)}" to formatMoney(it.paidDecimal, it.currency, privacyMode) } } +
                            filteredCosts.map { TimelineItem("c_${it.id}", it.localDatetime, if (it.direction == Direction.INCOME.name) TIMELINE_INCOME else TIMELINE_COST) { it.title to (if (it.direction == Direction.INCOME.name) "+" else "") + formatMoney(it.amountDecimal, it.currency, privacyMode) } } +
                            filteredTrips.map { TimelineItem("t_${it.id}", it.startLocal, TIMELINE_TRIP) { listOfNotNull(it.startLabel, it.endLabel).joinToString(" → ").ifBlank { "Recorded trip" } to (it.distanceM?.let { m -> formatDistance(m, distUnit) } ?: "-") } })
                            .sortedByDescending { it.dt }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(timeline.take(visibleLimit), key = { it.key }) { item ->
                            val (title, right) = remember(item) { item.describe() }
                            val (icon, bg, fg) = when (item.kind) {
                                TIMELINE_FUEL -> Triple(Icons.Default.LocalGasStation, LedgerTheme.colors.fuel.container, LedgerTheme.colors.fuel.content)
                                TIMELINE_COST -> Triple(Icons.Default.Receipt, LedgerTheme.colors.odometer.container, LedgerTheme.colors.odometer.content)
                                TIMELINE_INCOME -> Triple(Icons.Default.Savings, LedgerTheme.colors.economy.container, LedgerTheme.colors.economy.content)
                                else -> Triple(Icons.Default.Route, LedgerTheme.colors.economy.container, LedgerTheme.colors.economy.content)
                            }
                            PremiumCard(
                                onClick = {
                                    val rawId = item.key.substringAfter('_')
                                    when (item.kind) {
                                        TIMELINE_FUEL -> onEditFuel(rawId)
                                        TIMELINE_COST, TIMELINE_INCOME -> onEditCost(rawId)
                                        else -> onOpenTrip(rawId)
                                    }
                                },
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconSquircle(icon, bg, fg, size = 32.dp, iconSize = 16.dp, cornerRadius = 9.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(formatDayTime(item.dt, locale), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(right, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (timeline.size > visibleLimit) {
                            item(key = "load_more_timeline") {
                                SecondaryButton(onClick = { visibleLimit += 100 }, modifier = Modifier.fillMaxWidth()) {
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

private const val TIMELINE_FUEL = 0
private const val TIMELINE_COST = 1
private const val TIMELINE_INCOME = 2
private const val TIMELINE_TRIP = 3

/**
 * One fuel or cost record. The title and amount share the first line; the [details] wrap below
 * them, so large text sizes add lines instead of cutting numbers off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LedgerEntryCard(
    icon: ImageVector,
    tone: LedgerTone,
    title: String,
    amount: String,
    dateTime: String,
    note: String,
    deleteDescription: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    amountColor: Color = MaterialTheme.colorScheme.onSurface,
    details: @Composable FlowRowScope.() -> Unit,
) {
    PremiumCard(onClick = onClick) {
        Row(modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconSquircle(icon = icon, backgroundColor = tone.container, iconTint = tone.content)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(amount, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = amountColor)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    EntryDetail(dateTime)
                    details()
                }
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteOutline, contentDescription = deleteDescription, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowScope.EntryDetail(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.align(Alignment.CenterVertically),
    )
}

@Composable
internal fun AttachedReceiptsStrip(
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
        Text("Receipts (${loaded.size}). Tap one to enlarge or delete it.", style = MaterialTheme.typography.labelMedium)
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

/** [describe] gives the title and the amount or distance. It is only called for rows that are shown. */
private class TimelineItem(val key: String, val dt: String, val kind: Int, val describe: () -> Pair<String, String>)
