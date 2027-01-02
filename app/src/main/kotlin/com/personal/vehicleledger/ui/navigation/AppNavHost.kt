package com.personal.vehicleledger.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.personal.vehicleledger.R
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.explore.ExploreScreen
import com.personal.vehicleledger.ui.home.HomeScreen
import com.personal.vehicleledger.ui.logs.CostFormScreen
import com.personal.vehicleledger.ui.logs.FuelFormScreen
import com.personal.vehicleledger.ui.logs.LogsScreen
import com.personal.vehicleledger.ui.more.*
import com.personal.vehicleledger.ui.trips.LiveTripTrackerScreen
import com.personal.vehicleledger.ui.trips.TripDetailScreen
import com.personal.vehicleledger.ui.trips.TripFormScreen
import com.personal.vehicleledger.ui.trips.TripsScreen
import com.personal.vehicleledger.ui.vehicle.VehicleFormScreen
import kotlinx.coroutines.flow.collectLatest

private const val BACKUP_SNOOZE_DAYS = 14L
private val optionalId = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })
private val SAVE_BAR_HEIGHT = 72.dp
private val FORM_ROUTES = setOf(Routes.FUEL_FORM, Routes.COST_FORM, Routes.VEHICLE_FORM, Routes.TRIP_FORM, Routes.REMINDER_FORM, Routes.RECURRING_FORM, Routes.SERVICE_FORM)

object Routes {
    const val HOME = "home"
    const val LOGS = "logs"
    const val TRIPS = "trips"
    const val LIVE_TRIP = "live_trip"
    const val EXPLORE = "explore"
    const val MORE = "more"
    const val FUEL_FORM = "fuel_form?id={id}"
    const val COST_FORM = "cost_form?id={id}"
    const val TRIP_DETAIL = "trip_detail/{id}"
    const val TRIP_FORM = "trip_form?id={id}"
    const val GARAGE = "garage"
    const val VEHICLE_FORM = "vehicle_form?id={id}"
    const val REMINDERS = "reminders"
    const val REMINDER_FORM = "reminder_form?id={id}"
    const val RECURRING_FORM = "recurring_form?id={id}"
    const val SERVICE_FORM = "service_form/{id}"
    const val ANALYTICS = "analytics"
    const val REPORTS = "reports"
    const val CALCULATOR = "calculator"
    const val BACKUP_IMPORT = "backup_import?backup={backup}"
    const val SETTINGS = "settings"
}

@Composable
fun AppNavHost(vm: MainViewModel, initialDeepLink: String?, onDeepLinkHandled: () -> Unit = {}) {
    val navController = rememberNavController()
    val state by vm.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    val onForm = currentRoute in FORM_ROUTES

    // "Saved" from the last entry must not cover the next form's Save button.
    LaunchedEffect(onForm) {
        if (onForm) snackbarHostState.currentSnackbarData?.dismiss()
    }

    fun openTab(route: String) {
        navController.navigate(route) {
            popUpTo(Routes.HOME) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openForm(route: String, id: String? = null) {
        navController.navigate(if (id == null) route else "$route?id=$id")
    }

    fun openVehicleForm(id: String? = null) = openForm("vehicle_form", id)

    LaunchedEffect(Unit) {
        // The newest message replaces the one on screen instead of waiting behind it.
        vm.messages.collectLatest { msg -> snackbarHostState.showSnackbar(msg) }
    }

    LaunchedEffect(initialDeepLink) {
        val host = initialDeepLink?.let { Uri.parse(it).host }
        when (host) {
            "add-fuel" -> { navController.navigate("fuel_form"); onDeepLinkHandled() }
            "add-cost" -> { navController.navigate("cost_form"); onDeepLinkHandled() }
            "trips" -> { navController.navigate(Routes.TRIPS); onDeepLinkHandled() }
            "live-trip" -> {
                navController.navigate(Routes.LIVE_TRIP) { launchSingleTop = true }
                onDeepLinkHandled()
            }
            "reminders" -> { navController.navigate(Routes.REMINDERS); onDeepLinkHandled() }
            "oauth2redirect" -> {
                vm.handleOAuthRedirect(initialDeepLink)
                navController.navigate("backup_import?backup=true")
                onDeepLinkHandled()
            }
        }
    }

    val topTabs = listOf(
        Triple(Routes.HOME, stringResource(R.string.nav_home), Icons.Default.Home),
        Triple(Routes.LOGS, stringResource(R.string.nav_logs), Icons.AutoMirrored.Filled.ReceiptLong),
        Triple(Routes.TRIPS, stringResource(R.string.nav_trips), Icons.Default.Route),
        Triple(Routes.EXPLORE, stringResource(R.string.nav_explore), Icons.Default.Explore),
        Triple(Routes.MORE, stringResource(R.string.nav_more), Icons.Default.MoreHoriz),
    )
    val showBottomBar = currentRoute in topTabs.map { it.first }
    val wide = LocalConfiguration.current.screenWidthDp >= 720

    Scaffold(
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        snackbarHost = {
            SnackbarHost(snackbarHostState, modifier = Modifier.imePadding().padding(bottom = if (onForm) SAVE_BAR_HEIGHT else 0.dp))
        },
        bottomBar = {
            if (showBottomBar && !wide) {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        val navItemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.secondary,
                            selectedTextColor = MaterialTheme.colorScheme.secondary,
                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        topTabs.forEach { (route, label, icon) ->
                            NavigationBarItem(
                                selected = currentRoute == route,
                                onClick = { openTab(route) },
                                icon = { Icon(icon, contentDescription = null) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                colors = navItemColors,
                            )
                        }
                    }
                }
            }
        }
    ) { pad ->
        Row(modifier = Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            if (showBottomBar && wide) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    val railItemColors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.secondary,
                        selectedTextColor = MaterialTheme.colorScheme.secondary,
                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    )
                    topTabs.forEach { (route, label, icon) ->
                        NavigationRailItem(
                            selected = currentRoute == route,
                            onClick = { openTab(route) },
                            icon = { Icon(icon, contentDescription = null) },
                            label = { Text(label) },
                            colors = railItemColors,
                        )
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                NavHost(navController = navController, startDestination = Routes.HOME) {
                    composable(Routes.HOME) {
                        HomeScreen(
                            state = state,
                            onSelectVehicle = vm::selectVehicle,
                            onAddFuel = { navController.navigate("fuel_form") },
                            onAddCost = { navController.navigate("cost_form") },
                            onOpenTrips = { navController.navigate(Routes.TRIPS) },
                            onOpenLiveTrip = { navController.navigate(Routes.LIVE_TRIP) { launchSingleTop = true } },
                            onOpenGarage = { navController.navigate(Routes.GARAGE) },
                            onAddVehicle = { openVehicleForm() },
                            onOpenReminders = { navController.navigate(Routes.REMINDERS) },
                            onOpenBackup = { navController.navigate("backup_import?backup=true") },
                            onSnoozeBackupReminder = { vm.snoozeBackupReminder(BACKUP_SNOOZE_DAYS) },
                            onOpenImport = { navController.navigate("backup_import") },
                            onSetVehicleHeroPhoto = vm::setVehicleHeroPhoto,
                            onRemoveVehicleHeroPhoto = vm::removeVehicleHeroPhoto,
                            onEditFuel = { id -> navController.navigate("fuel_form?id=$id") },
                            onEditCost = { id -> navController.navigate("cost_form?id=$id") },
                            onOpenExplore = { openTab(Routes.EXPLORE) },
                        )
                    }
                    composable(Routes.LOGS) {
                        LogsScreen(
                            state = state,
                            onSelectVehicle = vm::selectVehicle,
                            onAddFuel = { navController.navigate("fuel_form") },
                            onEditFuel = { id -> navController.navigate("fuel_form?id=$id") },
                            onDeleteFuel = vm::deleteFuel,
                            onAddCost = { navController.navigate("cost_form") },
                            onEditCost = { id -> navController.navigate("cost_form?id=$id") },
                            onDeleteCost = vm::deleteCost,
                            onOpenTrip = { id -> navController.navigate("trip_detail/$id") },
                            onAddVehicle = { openVehicleForm() },
                        )
                    }
                    composable(Routes.TRIPS) {
                        TripsScreen(
                            vm = vm,
                            state = state,
                            onOpenTrip = { id -> navController.navigate("trip_detail/$id") },
                            onAddManualTrip = { openForm("trip_form") },
                            onOpenLiveTracker = { navController.navigate(Routes.LIVE_TRIP) { launchSingleTop = true } },
                            onAddVehicle = { openVehicleForm() },
                        )
                    }
                    composable(Routes.TRIP_FORM, arguments = optionalId) { entry ->
                        TripFormScreen(vm, state, entry.arguments?.getString("id"), onAddVehicle = { openVehicleForm() }) { navController.popBackStack() }
                    }
                    composable(Routes.LIVE_TRIP) {
                        LiveTripTrackerScreen(
                            vm = vm,
                            state = state,
                            onBack = { navController.popBackStack() },
                            onOpenFinishedTrip = { tripId ->
                                navController.navigate("trip_detail/$tripId") {
                                    popUpTo(Routes.LIVE_TRIP) { inclusive = true }
                                }
                            },
                        )
                    }
                    composable(Routes.EXPLORE) { ExploreScreen(vm, state) }
                    composable(Routes.MORE) {
                        MoreMenuScreen(
                            onOpenGarage = { navController.navigate(Routes.GARAGE) },
                            onOpenReminders = { navController.navigate(Routes.REMINDERS) },
                            onOpenAnalytics = { navController.navigate(Routes.ANALYTICS) },
                            onOpenReports = { navController.navigate(Routes.REPORTS) },
                            onOpenCalculator = { navController.navigate(Routes.CALCULATOR) },
                            onOpenBackupImport = { navController.navigate("backup_import") },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        )
                    }
                    composable(
                        route = Routes.FUEL_FORM,
                        arguments = optionalId,
                    ) { entry ->
                        FuelFormScreen(vm, state, entry.arguments?.getString("id"), onAddVehicle = { openVehicleForm() }) { navController.popBackStack() }
                    }
                    composable(
                        route = Routes.COST_FORM,
                        arguments = optionalId,
                    ) { entry ->
                        CostFormScreen(vm, state, entry.arguments?.getString("id"), onAddVehicle = { openVehicleForm() }) { navController.popBackStack() }
                    }
                    composable(
                        route = Routes.TRIP_DETAIL,
                        arguments = listOf(navArgument("id") { type = NavType.StringType }),
                    ) { entry ->
                        val tripId = entry.arguments?.getString("id").orEmpty()
                        TripDetailScreen(vm, state, tripId, onEdit = { openForm("trip_form", tripId) }) { navController.popBackStack() }
                    }
                    composable(Routes.GARAGE) {
                        GarageScreen(vm, state, onAddVehicle = { openVehicleForm() }, onEditVehicle = ::openVehicleForm) { navController.popBackStack() }
                    }
                    composable(
                        route = Routes.VEHICLE_FORM,
                        arguments = optionalId,
                    ) { entry ->
                        VehicleFormScreen(vm, state, entry.arguments?.getString("id")) { navController.popBackStack() }
                    }
                    composable(Routes.REMINDERS) {
                        RemindersScreen(
                            vm = vm,
                            state = state,
                            onAddVehicle = { openVehicleForm() },
                            onEditReminder = { id -> openForm("reminder_form", id) },
                            onEditRecurring = { id -> openForm("recurring_form", id) },
                            onLogService = { id -> navController.navigate("service_form/$id") },
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.REMINDER_FORM, arguments = optionalId) { entry ->
                        ReminderFormScreen(vm, state, entry.arguments?.getString("id"), onAddVehicle = { openVehicleForm() }) { navController.popBackStack() }
                    }
                    composable(Routes.RECURRING_FORM, arguments = optionalId) { entry ->
                        RecurringCostFormScreen(vm, state, entry.arguments?.getString("id"), onAddVehicle = { openVehicleForm() }) { navController.popBackStack() }
                    }
                    composable(Routes.SERVICE_FORM, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                        ServiceFormScreen(vm, state, entry.arguments?.getString("id").orEmpty(), onAddVehicle = { openVehicleForm() }) { navController.popBackStack() }
                    }
                    composable(Routes.ANALYTICS) { AnalyticsScreen(state, onSelectVehicle = vm::selectVehicle, onAddVehicle = { openVehicleForm() }) { navController.popBackStack() } }
                    composable(Routes.REPORTS) { ReportsScreen(state, onSelectVehicle = vm::selectVehicle, onAddVehicle = { openVehicleForm() }) { navController.popBackStack() } }
                    composable(Routes.CALCULATOR) { CalculatorScreen(state, onSelectVehicle = vm::selectVehicle) { navController.popBackStack() } }
                    composable(
                        route = Routes.BACKUP_IMPORT,
                        arguments = listOf(navArgument("backup") { type = NavType.BoolType; defaultValue = false }),
                    ) { entry ->
                        BackupImportScreen(vm, state, startOnBackup = entry.arguments?.getBoolean("backup") == true) { navController.popBackStack() }
                    }
                    composable(Routes.SETTINGS) { SettingsScreen(vm, state) { navController.popBackStack() } }
                }
            }
        }
    }
}
