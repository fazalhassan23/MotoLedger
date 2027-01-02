package com.personal.vehicleledger.ui.more

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.personal.vehicleledger.BuildConfig
import com.personal.vehicleledger.data.AppPreferences
import com.personal.vehicleledger.data.HomeLayout
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.providers.CapabilityEntry
import com.personal.vehicleledger.providers.DeviceServices
import com.personal.vehicleledger.providers.ProviderCapability
import com.personal.vehicleledger.support.FeedbackDiagnostics
import com.personal.vehicleledger.support.FeedbackKind
import com.personal.vehicleledger.tracking.WorkScheduler
import com.personal.vehicleledger.ui.MainUiState
import com.personal.vehicleledger.ui.MainViewModel
import com.personal.vehicleledger.ui.components.ConfirmDialog
import com.personal.vehicleledger.ui.components.LedgerTopBar
import com.personal.vehicleledger.ui.components.MoreDetailsToggle
import com.personal.vehicleledger.ui.components.PremiumCard
import com.personal.vehicleledger.ui.components.PrimaryButton
import com.personal.vehicleledger.ui.components.SecondaryButton
import com.personal.vehicleledger.ui.components.SettingsSection
import com.personal.vehicleledger.ui.components.StatusPill
import com.personal.vehicleledger.ui.components.SwitchRow
import com.personal.vehicleledger.ui.components.humanizeCode
import com.personal.vehicleledger.ui.theme.LedgerTheme
import com.personal.vehicleledger.ui.trips.OnlineMapConsentDialog
import kotlinx.coroutines.launch

private const val PRIVACY_POLICY_URL = "https://github.com/fazalhassan23/MotoLedger/blob/main/PRIVACY.md"

@Composable
fun SettingsScreen(vm: MainViewModel, state: MainUiState, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = state.prefs
    // Counts changes that are not in [prefs], such as a saved key, but change what the services can do.
    var servicesVersion by remember { mutableIntStateOf(0) }
    val services = remember(prefs, servicesVersion) { vm.capabilityMatrix() }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var lastCrash by remember { mutableStateOf(vm.container.crashReports.readLastCrash()) }
    val feedback = remember { FeedbackDraft() }
    var showFeedback by remember { mutableStateOf(false) }

    fun update(change: (AppPreferences) -> AppPreferences) {
        vm.updatePrefs(change)
    }

    fun updateWithWidgets(change: (AppPreferences) -> AppPreferences) {
        scope.launch {
            vm.container.prefs.update(change)
            vm.refreshWidgets()
        }
    }

    Scaffold(topBar = { LedgerTopBar(title = "Settings & help", onBack = onBack) }) { pad ->
        Column(modifier = Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppearanceSection(prefs, onChange = ::update)
            PrivacySection(prefs, onChange = ::update, onChangeWidgets = ::updateWithWidgets)
            WidgetsRemindersTripsSection(
                state = state,
                onChange = ::update,
                onChangeWidgets = ::updateWithWidgets,
                onReminderHourChange = { hour ->
                    scope.launch {
                        vm.container.prefs.update { it.copy(reminderHour = hour) }
                        WorkScheduler.scheduleReminderCheck(context, hour, replaceExisting = true)
                    }
                },
            )
            OnlineServicesSection(prefs, onChange = ::update)
            MoreDetailsToggle(showAdvanced, "Advanced: route planning key, price feed and service status") { showAdvanced = !showAdvanced }
            if (showAdvanced) {
                ServiceKeys(vm, prefs, onSaved = { servicesVersion++ })
                ServiceStatusList(services)
            }

            HorizontalDivider()
            Text("Feedback", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (lastCrash != null) {
                CrashCard(
                    onSend = {
                        feedback.kind = FeedbackKind.BUG
                        feedback.title = "Crash report"
                        feedback.attachCrashLog = true
                        showFeedback = true
                    },
                    onDismiss = {
                        vm.container.crashReports.clearLastCrash()
                        lastCrash = null
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryButton(onClick = { showFeedback = true }, modifier = Modifier.weight(1f)) { Text("Report a problem") }
                SecondaryButton(
                    onClick = {
                        context.copyToClipboard("MotoLedger Diagnostics", deviceInfo(prefs, services))
                        vm.notify("Device info copied")
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Copy device info") }
            }

            HorizontalDivider()
            GoodToKnow(onNoBrowser = { vm.notify("No browser was found to open the privacy policy.") })

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(onClick = { showResetConfirm = true }, modifier = Modifier.weight(1f)) { Text("Reset settings") }
                PrimaryButton(onClick = { showWipeConfirm = true }, destructive = true, modifier = Modifier.weight(1f)) { Text("Delete all data") }
            }
        }
    }

    if (showResetConfirm) {
        ConfirmDialog(
            title = "Reset all settings?",
            body = "Theme, language, reminder time and online services go back to how they started, and automatic backups are turned off. App lock, your vehicles and your entries are kept.",
            confirmText = "Reset settings",
            destructive = true,
            onConfirm = {
                showResetConfirm = false
                scope.launch {
                    vm.container.prefs.resetToDefaults()
                    WorkScheduler.scheduleReminderCheck(context, reminderHour = 9, replaceExisting = true)
                    vm.refreshWidgets()
                    servicesVersion++
                    vm.notify("Settings reset. Automatic backups are off.")
                }
            },
            onDismiss = { showResetConfirm = false },
        )
    }
    if (showFeedback) {
        FeedbackDialog(
            draft = feedback,
            crashLog = lastCrash,
            deviceInfo = { crashLog -> deviceInfo(prefs, services, crashLog) },
            onCopied = { vm.notify("Feedback copied to clipboard") },
            onDismiss = { showFeedback = false },
        )
    }
    if (showWipeConfirm) {
        ConfirmDialog(
            title = "Delete all data?",
            body = "This permanently deletes every vehicle, entry, reminder, trip and picture on this phone. It can't be undone, so make a backup first.",
            confirmText = "Delete everything",
            destructive = true,
            onConfirm = { vm.wipeAllData(); showWipeConfirm = false },
            onDismiss = { showWipeConfirm = false },
        )
    }
}

private fun deviceInfo(prefs: AppPreferences, services: List<CapabilityEntry>, crashLog: String? = null): String =
    FeedbackDiagnostics.buildDiagnosticBlock(
        localeTag = prefs.localeTag,
        themeMode = prefs.themeMode,
        capabilitySummary = services.map { "${it.feature}=${it.status.name}" },
        crashLog = crashLog,
    )

@Composable
private fun AppearanceSection(prefs: AppPreferences, onChange: ((AppPreferences) -> AppPreferences) -> Unit) {
    val wallpaperColoursSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SettingsSection("Appearance") {
        ChoiceSetting(
            title = "Theme",
            options = listOf("SYSTEM", "LIGHT", "DARK"),
            selected = prefs.themeMode,
            label = ::humanizeCode,
            onSelect = { mode -> onChange { it.copy(themeMode = mode) } },
        )
        ChoiceSetting(
            title = "Home layout",
            options = HomeLayout.entries,
            selected = HomeLayout.fromStored(prefs.homeLayout),
            label = HomeLayout::label,
            onSelect = { layout -> onChange { it.copy(homeLayout = layout.id) } },
        )
        ChoiceSetting(
            title = "Language",
            options = listOf("en", "bn"),
            selected = prefs.localeTag,
            label = { if (it == "bn") "বাংলা" else "English" },
            onSelect = { tag -> onChange { it.copy(localeTag = tag) } },
        )
        SwitchRow(
            title = "Match wallpaper colours",
            supportingText = if (wallpaperColoursSupported) "Uses Android's Material You palette." else "Requires Android 12+",
            checked = prefs.dynamicColors && wallpaperColoursSupported,
            enabled = wallpaperColoursSupported,
            onCheckedChange = { v -> onChange { it.copy(dynamicColors = v) } },
        )
    }
}

@Composable
private fun PrivacySection(
    prefs: AppPreferences,
    onChange: ((AppPreferences) -> AppPreferences) -> Unit,
    onChangeWidgets: ((AppPreferences) -> AppPreferences) -> Unit,
) {
    SettingsSection("Privacy & security") {
        SwitchRow(
            title = "Hide money amounts",
            supportingText = "In the app and on widgets.",
            checked = prefs.privacyMode,
            onCheckedChange = { v -> onChangeWidgets { it.copy(privacyMode = v) } },
        )
        SwitchRow(
            title = "App lock",
            supportingText = "Asks for your fingerprint, face or screen lock.",
            checked = prefs.biometricLock,
            onCheckedChange = { v -> onChange { it.copy(biometricLock = v) } },
        )
    }
}

@Composable
private fun WidgetsRemindersTripsSection(
    state: MainUiState,
    onChange: ((AppPreferences) -> AppPreferences) -> Unit,
    onChangeWidgets: ((AppPreferences) -> AppPreferences) -> Unit,
    onReminderHourChange: (Int) -> Unit,
) {
    val prefs = state.prefs
    SettingsSection("Widgets, reminders & trips") {
        val activeVehicles = remember(state.vehicles) { state.vehicles.filter { it.archived == 0 } }
        if (activeVehicles.isNotEmpty()) {
            ChoiceSetting(
                title = "Vehicle shown on widgets",
                options = listOf<String?>(null) + activeVehicles.map { it.id },
                selected = prefs.pinnedWidgetVehicleId,
                label = { id -> activeVehicles.firstOrNull { it.id == id }?.name ?: "Same as in the app" },
                onSelect = { id -> onChangeWidgets { it.copy(pinnedWidgetVehicleId = id) } },
            )
        }
        ReminderHourSetting(hour = prefs.reminderHour, onHourChange = onReminderHourChange)
        state.activeVehicle?.let { v ->
            SwitchRow(
                title = "Mute reminder alerts for ${v.name}",
                checked = v.id in prefs.mutedVehicleIds,
                onCheckedChange = { mute ->
                    onChange { it.copy(mutedVehicleIds = if (mute) it.mutedVehicleIds + v.id else it.mutedVehicleIds - v.id) }
                },
            )
        }
        SwitchRow(
            title = "Add recorded trips to the odometer",
            checked = prefs.autoOdoOnTrip,
            onCheckedChange = { v -> onChange { it.copy(autoOdoOnTrip = v) } },
        )
    }
}

@Composable
private fun OnlineServicesSection(prefs: AppPreferences, onChange: ((AppPreferences) -> AppPreferences) -> Unit) {
    var showMapConsent by remember { mutableStateOf(false) }
    SettingsSection("Online services (off unless you turn them on)") {
        SwitchRow(
            title = "Weather for fill-ups",
            supportingText = "From Open-Meteo.",
            checked = prefs.weatherOptIn,
            onCheckedChange = { v -> onChange { it.copy(weatherOptIn = v) } },
        )
        SwitchRow(
            title = "Find nearby stations",
            supportingText = "From Overpass / OpenStreetMap.",
            checked = prefs.stationOverpassOptIn,
            onCheckedChange = { v -> onChange { it.copy(stationOverpassOptIn = v) } },
        )
        SwitchRow(
            title = "Map behind trips",
            supportingText = "From OpenFreeMap.",
            checked = prefs.openFreeMapOptIn,
            onCheckedChange = { v ->
                if (v) showMapConsent = true else onChange { it.copy(openFreeMapOptIn = false) }
            },
        )
        if (showMapConsent) {
            OnlineMapConsentDialog(
                onAgree = {
                    showMapConsent = false
                    onChange { it.copy(openFreeMapOptIn = true) }
                },
                onDismiss = { showMapConsent = false },
            )
        }
    }
}

@Composable
private fun ServiceKeys(vm: MainViewModel, prefs: AppPreferences, onSaved: () -> Unit) {
    var orsKey by remember { mutableStateOf(vm.container.creds.get(SecureCredentialStore.KEY_ORS_API_KEY) ?: "") }
    var feedUrl by remember(prefs.customPriceFeedUrl) { mutableStateOf(prefs.customPriceFeedUrl) }
    OutlinedTextField(
        value = orsKey,
        onValueChange = { orsKey = it },
        label = { Text("OpenRouteService key (stored encrypted)") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = feedUrl,
        onValueChange = { feedUrl = it },
        label = { Text("Fuel price feed address (https)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    PrimaryButton(onClick = {
        vm.container.creds.put(SecureCredentialStore.KEY_ORS_API_KEY, orsKey)
        vm.updatePrefs { it.copy(customPriceFeedUrl = feedUrl.trim()) }
        onSaved()
        vm.notify("Saved")
    }) { Text("Save") }
}

@Composable
private fun ServiceStatusList(services: List<CapabilityEntry>) {
    Text("Service status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    services.forEach { cap ->
        val (bg, fg) = when (cap.status) {
            ProviderCapability.READY -> LedgerTheme.colors.economy.container to LedgerTheme.colors.economy.content
            ProviderCapability.OPT_IN_DISABLED, ProviderCapability.NOT_CONFIGURED -> LedgerTheme.colors.fuel.container to LedgerTheme.colors.fuel.content
            else -> LedgerTheme.colors.neutral.container to LedgerTheme.colors.neutral.content
        }
        PremiumCard {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${cap.feature} — ${cap.provider}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                StatusPill(cap.status.label, bg, fg)
                Text(cap.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CrashCard(onSend: () -> Unit, onDismiss: () -> Unit) {
    PremiumCard {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "MotoLedger closed unexpectedly",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                "Details of the crash are saved on this phone. You can send them with a bug report, or dismiss them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(
                    onClick = onSend,
                    modifier = Modifier.weight(1f),
                ) { Text("Send report") }
                SecondaryButton(
                    onClick = onDismiss,
                ) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun GoodToKnow(onNoBrowser: () -> Unit) {
    val context = LocalContext.current
    Text("Good to know", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Text(
        "• Fuel economy is measured from one full tank to the next, so it appears after your second full fill-up. Partial fills in between are counted.\n" +
            "• If you forgot to log a fill-up, say so on the next one. That stretch is then left out instead of guessed.\n" +
            "• Your records stay on this phone unless you export them or turn on an online service. There is no account.\n" +
            "• ${DeviceServices.PHOTO_PRIVACY}\n" +
            "• MotoLedger ${BuildConfig.VERSION_NAME}",
        style = MaterialTheme.typography.bodySmall,
    )
    TextButton(
        onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))) }
                .onFailure { onNoBrowser() }
        },
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
    ) { Text("Privacy policy") }
}

/** One setting picked from a few [options], shown as wrapping chips under its [title]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceSetting(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}

@Composable
private fun ReminderHourSetting(hour: Int, onHourChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Daily reminder check", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = { onHourChange(hour - 1) }, enabled = hour > 0) {
            Icon(Icons.Default.Remove, contentDescription = "One hour earlier")
        }
        Text("%02d:00".format(hour), fontWeight = FontWeight.SemiBold)
        IconButton(onClick = { onHourChange(hour + 1) }, enabled = hour < 23) {
            Icon(Icons.Default.Add, contentDescription = "One hour later")
        }
    }
}
