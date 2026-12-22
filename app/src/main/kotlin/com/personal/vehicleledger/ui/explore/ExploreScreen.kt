package com.personal.vehicleledger.ui.explore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.R
import com.personal.vehicleledger.data.db.RoutePlanEntity
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.providers.ProviderResult
import com.personal.vehicleledger.providers.RouteAlternative
import com.personal.vehicleledger.providers.RouteOptions
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.EmptyStateCard
import com.personal.vehicleledger.ui.components.IconSquircle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.theme.PvlBrandColors
import com.pvl.domain.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
fun ExploreScreen(vm: MainViewModel, state: MainUiState) {
    var tab by remember { mutableIntStateOf(0) } // 0=Stations, 1=Route Planner
    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = tab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.secondary,
        ) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.explore_tab_stations)) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.explore_tab_routes)) })
        }
        when (tab) {
            0 -> StationsTab(vm, state)
            else -> RoutePlannerTab(vm, state)
        }
    }
}

@Composable
private fun StationsTab(vm: MainViewModel, state: MainUiState) {
    val active = state.activeVehicle
    val currency = active?.currency ?: state.prefs.defaultCurrency
    var sortByPrice by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editStation by remember { mutableStateOf<com.personal.vehicleledger.data.db.StationEntity?>(null) }
    var priceStation by remember { mutableStateOf<com.personal.vehicleledger.data.db.StationEntity?>(null) }
    var deleteStation by remember { mutableStateOf<com.personal.vehicleledger.data.db.StationEntity?>(null) }
    var search by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val poiCap = vm.container.stationProviders.poiCapability(state.prefs.stationOverpassOptIn)
    val priceCap = vm.container.stationProviders.livePriceFeedCapability(state.prefs.customPriceFeedUrl)
    val nowMs = System.currentTimeMillis()
    val favIds = remember(state.favorites) { state.favorites.map { it.stationId }.toSet() }
    var refPoint by remember { mutableStateOf<GeoPoint?>(null) }
    LaunchedEffect(state.activeVehicle?.id, state.stations.size) {
        refPoint = vm.resolveReferenceLocation()
    }
    val activeTank = state.tanks.firstOrNull()
    val targetFuel = remember(activeTank) {
        activeTank?.let { runCatching { FuelFamily.valueOf(it.fuelFamily) }.getOrNull() } ?: FuelFamily.PETROL
    }
    val targetUnit = remember(activeTank, targetFuel) {
        activeTank?.let { runCatching { QuantityUnit.valueOf(it.displayUnit) }.getOrNull() }
            ?: QuantityUnit.forDimension(targetFuel.dimension).first()
    }
    val latestPriceByStation = remember(state.stationPrices, targetFuel) {
        state.stationPrices.groupBy { it.stationId }.mapValues { (_, list) ->
            list.filter { it.fuelType == targetFuel.name }.maxByOrNull { it.observedMs }
                ?: list.maxByOrNull { it.observedMs }
        }
    }

    val priceViews = remember(state.stations, latestPriceByStation, search) {
        state.stations
            .filter { search.isBlank() || it.name.contains(search, ignoreCase = true) || (it.address ?: "").contains(search, ignoreCase = true) }
            .map { st ->
                val p = latestPriceByStation[st.id]
                StationPriceView(
                    stationId = st.id,
                    name = st.name,
                    point = if (st.latitude != null && st.longitude != null) GeoPoint(st.latitude, st.longitude) else null,
                    price = p?.priceDecimal?.toDecimalOrNull(),
                    currency = p?.currency,
                    unit = p?.unit?.let { runCatching { QuantityUnit.valueOf(it) }.getOrNull() },
                    fuel = p?.fuelType?.let { runCatching { FuelFamily.valueOf(it) }.getOrNull() },
                    observedMs = p?.observedMs,
                )
            }
    }
    val ranked = remember(priceViews, sortByPrice, currency, refPoint, targetFuel, targetUnit) {
        StationRanking.rank(priceViews, refPoint, targetFuel, targetUnit, currency, nowMs, state.prefs.priceTtlHours * 3600_000L, sortByPrice)
    }
    val areaAvg = remember(ranked) { StationRanking.areaAverage(ranked) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PremiumCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("POI Source: ${poiCap.label} • Live Price Feed: ${priceCap.label}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text("Local stations & user-entered prices always work offline. Regional live Bangladesh prices require a configured official feed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showAddDialog = true }, shape = RoundedCornerShape(12.dp)) { Text("+ Local Station") }
                    if (poiCap == ProviderCapability.READY) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val loc = vm.resolveReferenceLocation()
                                    refPoint = loc
                                    if (loc == null) {
                                        vm.notify("Location unavailable. Enable location permission or save a station with coordinates.")
                                        return@launch
                                    }
                                    val res = vm.container.stationProviders.fetchNearbyOverpassStations(
                                        loc, state.prefs.stationRadiusKm * 1000, true
                                    )
                                    when (res) {
                                        is ProviderResult.Ok -> {
                                            vm.container.db.stationDao().upsertAll(res.value)
                                            vm.notify("Fetched ${res.value.size} stations from Overpass")
                                        }
                                        is ProviderResult.Err -> vm.notify(res.error.describe())
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        ) { Text("Refresh POIs") }
                    }
                    if (priceCap == ProviderCapability.READY) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    when (val res = vm.container.stationProviders.fetchConfiguredPriceFeed(state.prefs.customPriceFeedUrl)) {
                                        is ProviderResult.Ok -> {
                                            val pairs = res.value
                                            vm.container.db.stationDao().upsertAll(pairs.map { it.first })
                                            vm.container.db.stationDao().upsertPrices(pairs.map { it.second })
                                            vm.notify("Updated ${pairs.size} prices from feed")
                                        }
                                        is ProviderResult.Err -> vm.notify(res.error.describe())
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("Refresh Prices") }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search stations…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            FilterChip(selected = sortByPrice, onClick = { sortByPrice = !sortByPrice }, label = { Text(if (sortByPrice) "Cheapest" else "Nearest") })
        }

        areaAvg?.let {
            StatusPill(
                text = "Area average (fresh $currency/${targetUnit.label} ${targetFuel.name.lowercase()}): ${it.setScale(2, RoundingMode.HALF_EVEN).plain()}",
                backgroundColor = PvlBrandColors.EconGreenBg,
                textColor = PvlBrandColors.EconGreenFg,
            )
        }

        if (ranked.isEmpty()) {
            EmptyStateCard("No Stations Saved", "Add your frequent local fuel stations and prices.", "+ Local Station") { showAddDialog = true }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(ranked, key = { it.station.stationId }) { r ->
                    val st = state.stations.first { it.id == r.station.stationId }
                    val isFav = st.id in favIds
                    PremiumCard {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconSquircle(
                                icon = Icons.Default.EvStation,
                                backgroundColor = if (isFav) PvlBrandColors.FuelPeachBg else PvlBrandColors.ServiceStoneBg,
                                iconTint = if (isFav) PvlBrandColors.FuelPeachFg else PvlBrandColors.ServiceStoneFg,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(st.name, fontWeight = FontWeight.Bold)
                                Text(
                                    (st.address ?: st.provider) + (r.straightLineM?.let { " • ${"%.1f".format(it / 1000)} km straight-line" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val p = latestPriceByStation[st.id]
                                Text(
                                    if (p != null) "${p.priceDecimal} ${p.currency}/${p.unit} (${p.source}${if (r.stale) ", Stale" else ""})"
                                    else "Price unavailable",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (p != null) PvlBrandColors.EconGreenFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (p != null) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                            if (active != null) {
                                IconButton(onClick = { vm.toggleFavoriteStation(active.id, st.id, isFav) }) {
                                    Icon(
                                        if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = "Favorite",
                                        tint = if (isFav) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { priceStation = st }) {
                                Icon(Icons.Default.AttachMoney, contentDescription = "Update price")
                            }
                            IconButton(onClick = { editStation = st }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit station")
                            }
                            IconButton(onClick = { deleteStation = st }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete station", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var brand by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        var latText by remember { mutableStateOf("") }
        var lonText by remember { mutableStateOf("") }
        var fuelFamily by remember { mutableStateOf(state.tanks.firstOrNull()?.let { runCatching { FuelFamily.valueOf(it.fuelFamily) }.getOrNull() } ?: FuelFamily.PETROL) }
        var priceText by remember { mutableStateOf("") }
        val defaultUnit = QuantityUnit.forDimension(fuelFamily.dimension).first()
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Local Station") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Station name") })
                    OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text("Brand (optional)") })
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address / City") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = latText, onValueChange = { latText = it }, label = { Text("Lat (opt)") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = lonText, onValueChange = { lonText = it }, label = { Text("Lon (opt)") }, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FuelFamily.entries.forEach { ff ->
                            FilterChip(selected = fuelFamily == ff, onClick = { fuelFamily = ff }, label = { Text(ff.name) })
                        }
                    }
                    val fuelLabel = fuelFamily.name.lowercase().replaceFirstChar { it.uppercase() }
                    OutlinedTextField(value = priceText, onValueChange = { priceText = it }, label = { Text("$fuelLabel price ($currency/${defaultUnit.label})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.addLocalStation(name, brand, address, latText.toDoubleOrNull(), lonText.toDoubleOrNull(), fuelFamily, priceText.toDecimalOrNull(), currency)
                    showAddDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } },
        )
    }

    editStation?.let { st ->
        var name by remember(st) { mutableStateOf(st.name) }
        var brand by remember(st) { mutableStateOf(st.brand ?: "") }
        var address by remember(st) { mutableStateOf(st.address ?: "") }
        var latText by remember(st) { mutableStateOf(st.latitude?.toString() ?: "") }
        var lonText by remember(st) { mutableStateOf(st.longitude?.toString() ?: "") }
        AlertDialog(
            onDismissRequest = { editStation = null },
            title = { Text("Edit Station") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Station name") })
                    OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text("Brand (optional)") })
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address / City") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = latText, onValueChange = { latText = it }, label = { Text("Lat (opt)") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = lonText, onValueChange = { lonText = it }, label = { Text("Lon (opt)") }, modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.updateLocalStation(st, name, brand, address, latText.toDoubleOrNull(), lonText.toDoubleOrNull())
                    editStation = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editStation = null }) { Text("Cancel") } },
        )
    }

    priceStation?.let { st ->
        var fuelFamily by remember(st) { mutableStateOf(state.tanks.firstOrNull()?.let { runCatching { FuelFamily.valueOf(it.fuelFamily) }.getOrNull() } ?: FuelFamily.PETROL) }
        val units = QuantityUnit.forDimension(fuelFamily.dimension)
        var unit by remember(fuelFamily) { mutableStateOf(units.first()) }
        var priceText by remember(st, fuelFamily) { mutableStateOf("") }
        var dialogErr by remember(st) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { priceStation = null },
            title = { Text("Update Price: ${st.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dialogErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FuelFamily.entries.forEach { ff ->
                            FilterChip(selected = fuelFamily == ff, onClick = { fuelFamily = ff }, label = { Text(ff.name) })
                        }
                    }
                    if (units.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            units.forEach { u ->
                                FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u.label) })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it; dialogErr = null },
                        label = { Text("Price ($currency/${unit.label})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val p = priceText.toDecimalOrNull()
                    if (p == null || p.signum() < 0) {
                        dialogErr = "Enter a valid non-negative price."
                        return@Button
                    }
                    vm.updateStationPrice(st.id, fuelFamily, unit, p, currency)
                    priceStation = null
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { priceStation = null }) { Text("Cancel") } },
        )
    }

    deleteStation?.let { st ->
        com.personal.vehicleledger.ui.components.ConfirmDialog(
            title = "Delete Station?",
            body = "Delete '${st.name}'? Past fuel entries will keep their station name.",
            confirmText = "Delete",
            destructive = true,
            onConfirm = {
                vm.deleteStation(st.id)
                deleteStation = null
            },
            onDismiss = { deleteStation = null },
        )
    }
}

@Composable
private fun RoutePlannerTab(vm: MainViewModel, state: MainUiState) {
    val active = state.activeVehicle
    val tank = state.tanks.firstOrNull()
    val currency = active?.currency ?: state.prefs.defaultCurrency
    val scope = rememberCoroutineScope()

    val savedPlans by remember(active?.id) {
        if (active == null) kotlinx.coroutines.flow.flowOf(emptyList()) else vm.observeRoutePlans(active.id)
    }.collectAsState(initial = emptyList())

    var planTitle by remember { mutableStateOf("") }
    var originLat by remember { mutableStateOf("") }
    var originLon by remember { mutableStateOf("") }
    var destLat by remember { mutableStateOf("") }
    var destLon by remember { mutableStateOf("") }
    var manualKmText by remember { mutableStateOf("250") }
    var economyText by remember { mutableStateOf("12.5") }
    var priceText by remember { mutableStateOf("125") }
    var tankCapText by remember(tank) { mutableStateOf(tank?.capacityDecimal ?: "45") }
    var reserveText by remember(tank) { mutableStateOf(tank?.reserveDecimal ?: "5") }
    var startLevelText by remember(tank) { mutableStateOf(tank?.capacityDecimal ?: "25") }
    var avoidHighways by remember { mutableStateOf(false) }
    var avoidTolls by remember { mutableStateOf(false) }
    var routeAlts by remember { mutableStateOf<List<RouteAlternative>>(emptyList()) }
    var routeError by remember { mutableStateOf<String?>(null) }

    val orsCap = vm.container.routingProvider.capability()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Routing Provider (ORS): ${orsCap.label} • Live Traffic: Unsupported", style = MaterialTheme.typography.labelMedium)
                Text("Use OpenRouteService when an API key is configured in Settings, or estimate offline using manual route distance.", style = MaterialTheme.typography.bodySmall)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = originLat, onValueChange = { originLat = it }, label = { Text("Origin Lat") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = originLon, onValueChange = { originLon = it }, label = { Text("Origin Lon") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = destLat, onValueChange = { destLat = it }, label = { Text("Dest Lat") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = destLon, onValueChange = { destLon = it }, label = { Text("Dest Lon") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = avoidHighways, onClick = { avoidHighways = !avoidHighways }, label = { Text("Avoid Highways") })
            FilterChip(selected = avoidTolls, onClick = { avoidTolls = !avoidTolls }, label = { Text("Avoid Tolls") })
            AssistChip(
                onClick = {
                    scope.launch {
                        val p = vm.resolveReferenceLocation()
                        if (p != null) {
                            originLat = "%.5f".format(p.lat)
                            originLon = "%.5f".format(p.lon)
                        } else {
                            routeError = "Location unavailable. Enter origin coordinates manually."
                        }
                    }
                },
                label = { Text("Use GPS Origin") },
            )
        }

        Button(
            onClick = {
                val oLat = originLat.toDoubleOrNull(); val oLon = originLon.toDoubleOrNull()
                val dLat = destLat.toDoubleOrNull(); val dLon = destLon.toDoubleOrNull()
                if (oLat == null || oLon == null || dLat == null || dLon == null) {
                    routeError = "Enter valid coordinates"; return@Button
                }
                scope.launch {
                    when (val res = vm.computeRoute(listOf(GeoPoint(oLat, oLon), GeoPoint(dLat, dLon)), RouteOptions("fastest", avoidHighways, avoidTolls))) {
                        is ProviderResult.Ok -> {
                            routeAlts = res.value
                            routeError = null
                            res.value.firstOrNull()?.let { manualKmText = "%.1f".format(it.distanceM / 1000.0) }
                        }
                        is ProviderResult.Err -> routeError = res.error.describe()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Fetch Online Route Alternatives") }

        routeError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        routeAlts.forEach { alt ->
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("${alt.label} (${alt.provider})", fontWeight = FontWeight.SemiBold)
                    Text("Distance: ${"%.1f".format(alt.distanceM / 1000.0)} km • ETA: ${alt.etaSeconds / 60} min (No live traffic)")
                }
            }
        }

        HorizontalDivider()
        Text("Offline Distance & Range Stop Planner", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = manualKmText, onValueChange = { manualKmText = it }, label = { Text("Distance (km)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            OutlinedTextField(value = economyText, onValueChange = { economyText = it }, label = { Text("Economy (km/L)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = priceText, onValueChange = { priceText = it }, label = { Text("Price ($currency/L)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            OutlinedTextField(value = startLevelText, onValueChange = { startLevelText = it }, label = { Text("Start Fuel (L)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = tankCapText, onValueChange = { tankCapText = it }, label = { Text("Capacity (L)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            OutlinedTextField(value = reserveText, onValueChange = { reserveText = it }, label = { Text("Reserve (L)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }

        val km = manualKmText.toDecimalOrNull()
        val econ = economyText.toDecimalOrNull()
        val price = priceText.toDecimalOrNull()
        val cap = tankCapText.toDecimalOrNull()
        val resv = reserveText.toDecimalOrNull() ?: BigDecimal.ZERO
        val startL = startLevelText.toDecimalOrNull()

        if (km != null && econ != null && econ.signum() > 0 && km.signum() > 0) {
            val perKm = Economy.quantityPerKm(econ, EconomyUnit.KM_PER_L)!!
            val line = routeAlts.firstOrNull()?.polyline.orEmpty()
            val cands = state.stations.mapNotNull { st ->
                val pt = if (st.latitude != null && st.longitude != null) GeoPoint(st.latitude, st.longitude) else return@mapNotNull null
                val proj = if (line.size >= 2) Geo.projectOnto(pt, line) else null
                if (proj != null) StopPlanner.Candidate(st.id, st.name, proj.second, proj.first, price) else null
            }
            val plan = StopPlanner.plan(
                routeLengthM = km.toDouble() * 1000.0,
                perKm = perKm,
                startLevel = startL ?: cap ?: BigDecimal("30"),
                capacity = cap ?: BigDecimal("45"),
                reserve = resv,
                candidates = cands,
                corridorM = 5_000.0,
                defaultPrice = price,
            )
            PremiumCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Estimated Fuel Needed: ${plan.fuelNeeded.setScale(2, RoundingMode.HALF_EVEN).plain()} L", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    plan.estimatedCost?.let { Text("Estimated Fuel Cost: ${it.setScale(2, RoundingMode.HALF_EVEN).plain()} $currency (estimate only)") }
                    if (plan.stops.isNotEmpty()) {
                        Text("Recommended stops: ${plan.stops.joinToString { it.candidate.name }}")
                    }
                    if (plan.gaps.isNotEmpty()) {
                        Text("Range coverage gap: ${plan.gaps.size} segment(s) exceed usable tank range without a known corridor station.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (active != null && tank != null) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = planTitle,
                            onValueChange = { planTitle = it },
                            label = { Text("Plan name (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val oLat = originLat.toDoubleOrNull() ?: 0.0
                        val oLon = originLon.toDoubleOrNull() ?: 0.0
                        val dLat = destLat.toDoubleOrNull() ?: 0.0
                        val dLon = destLon.toDoubleOrNull() ?: 0.0
                        val chosenAlt = routeAlts.firstOrNull()
                        OutlinedButton(
                            onClick = {
                                vm.saveRoutePlan(
                                    vehicleId = active.id,
                                    tankId = tank.id,
                                    title = planTitle,
                                    oLat = oLat,
                                    oLon = oLon,
                                    dLat = dLat,
                                    dLon = dLon,
                                    km = km.toDouble(),
                                    fuelNeeded = plan.fuelNeeded,
                                    estCost = plan.estimatedCost,
                                    stops = plan.stops,
                                    provider = chosenAlt?.provider,
                                    etaSeconds = chosenAlt?.etaSeconds,
                                )
                                planTitle = ""
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Save Route Plan") }
                    }
                }
            }
        }

        if (savedPlans.isNotEmpty()) {
            HorizontalDivider()
            Text("Saved Route Plans (${savedPlans.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            savedPlans.forEach { saved ->
                PremiumCard {
                    Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(saved.title ?: "Route Plan", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            val kmStr = saved.distanceM?.let { "%.1f km".format(it / 1000.0) } ?: "-"
                            val estMap = runCatching { Json.parseToJsonElement(saved.estimatesJson ?: "{}").jsonObject }.getOrNull()
                            val fuelStr = estMap?.get("fuelNeeded")?.jsonPrimitive?.content?.let { " • $it L" } ?: ""
                            Text("$kmStr$fuelStr • ${saved.provider ?: "OFFLINE"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            runCatching {
                                val orig = Json.parseToJsonElement(saved.originJson).jsonObject
                                val dest = Json.parseToJsonElement(saved.destinationJson).jsonObject
                                orig["lat"]?.jsonPrimitive?.doubleOrNull?.let { originLat = "%.5f".format(it) }
                                orig["lon"]?.jsonPrimitive?.doubleOrNull?.let { originLon = "%.5f".format(it) }
                                dest["lat"]?.jsonPrimitive?.doubleOrNull?.let { destLat = "%.5f".format(it) }
                                dest["lon"]?.jsonPrimitive?.doubleOrNull?.let { destLon = "%.5f".format(it) }
                                saved.distanceM?.let { manualKmText = "%.1f".format(it / 1000.0) }
                            }
                            vm.notify("Loaded route plan")
                        }) { Text("Load") }
                        IconButton(onClick = { vm.deleteRoutePlan(saved.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete plan")
                        }
                    }
                }
            }
        }
    }
}
