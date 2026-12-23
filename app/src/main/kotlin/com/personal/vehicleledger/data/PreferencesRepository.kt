package com.personal.vehicleledger.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.pvlDataStore: DataStore<Preferences> by preferencesDataStore(name = "pvl_settings")

enum class HomeLayout(val id: String, val label: String) {
    CLASSIC("CLASSIC", "Classic"),
    GARAGE("GARAGE", "Garage");

    companion object {
        fun fromStored(raw: String?): HomeLayout = entries.firstOrNull { it.id == raw } ?: CLASSIC
    }
}

@Serializable
data class AppPreferences(
    val activeVehicleId: String? = null,
    val defaultCurrency: String = "BDT",
    val defaultDistanceUnit: String = "KM",
    val defaultQuantityUnit: String = "L",
    val defaultTimezone: String = "Asia/Dhaka",
    val themeMode: String = "SYSTEM", // SYSTEM, LIGHT, DARK
    val dynamicColors: Boolean = false,
    val homeLayout: String = HomeLayout.CLASSIC.id, // CLASSIC, GARAGE
    val localeTag: String = "en",     // en, bn
    val privacyMode: Boolean = false,
    val biometricLock: Boolean = false,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val mutedVehicleIds: Set<String> = emptySet(),
    val weatherOptIn: Boolean = false,
    val stationOverpassOptIn: Boolean = false,
    /** Consent is for this provider only. Use a new name if the map ever comes from someone else. */
    val openFreeMapOptIn: Boolean = false,
    val customPriceFeedUrl: String = "",
    val stationRadiusKm: Int = 15,
    val priceTtlHours: Int = 24,
    val cloudProvider: String = "NONE", // NONE, DRIVE, DROPBOX
    val cloudAutoBackup: Boolean = false,
    val cloudRetentionCount: Int = 5,
    val onboardingCompleted: Boolean = false,
    val pinnedWidgetVehicleId: String? = null,
    val autoOdoOnTrip: Boolean = false,
    val localAutoBackupEnabled: Boolean = false,
    val localAutoBackupTreeUri: String? = null,
    val localRetentionCount: Int = 5,
    val lastLocalAutoBackupAt: String? = null,
    val lastLocalAutoBackupError: String? = null,
    val lastCloudAutoBackupAt: String? = null,
    val lastCloudAutoBackupError: String? = null,
    val lastManualBackupAt: String? = null,
    val backupReminderSnoozedUntil: String? = null,
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val activeVehicleId = stringPreferencesKey("active_vehicle_id")
        val defaultCurrency = stringPreferencesKey("default_currency")
        val defaultDistanceUnit = stringPreferencesKey("default_distance_unit")
        val defaultQuantityUnit = stringPreferencesKey("default_quantity_unit")
        val defaultTimezone = stringPreferencesKey("default_timezone")
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColors = booleanPreferencesKey("dynamic_colors")
        val homeLayout = stringPreferencesKey("home_layout")
        val localeTag = stringPreferencesKey("locale_tag")
        val privacyMode = booleanPreferencesKey("privacy_mode")
        val biometricLock = booleanPreferencesKey("biometric_lock")
        val reminderHour = intPreferencesKey("reminder_hour")
        val reminderMinute = intPreferencesKey("reminder_minute")
        val mutedVehicles = stringPreferencesKey("muted_vehicles_json")
        val weatherOptIn = booleanPreferencesKey("weather_opt_in")
        val stationOverpassOptIn = booleanPreferencesKey("station_overpass_opt_in")
        val openFreeMapOptIn = booleanPreferencesKey("open_free_map_opt_in")
        val customPriceFeedUrl = stringPreferencesKey("custom_price_feed_url")
        val stationRadiusKm = intPreferencesKey("station_radius_km")
        val priceTtlHours = intPreferencesKey("price_ttl_hours")
        val cloudProvider = stringPreferencesKey("cloud_provider")
        val cloudAutoBackup = booleanPreferencesKey("cloud_auto_backup")
        val cloudRetentionCount = intPreferencesKey("cloud_retention_count")
        val onboardingCompleted = booleanPreferencesKey("onboarding_completed")
        val pinnedWidgetVehicleId = stringPreferencesKey("pinned_widget_vehicle_id")
        val autoOdoOnTrip = booleanPreferencesKey("auto_odo_on_trip")
        val localAutoBackupEnabled = booleanPreferencesKey("local_auto_backup_enabled")
        val localAutoBackupTreeUri = stringPreferencesKey("local_auto_backup_tree_uri")
        val localRetentionCount = intPreferencesKey("local_retention_count")
        val lastLocalAutoBackupAt = stringPreferencesKey("last_local_auto_backup_at")
        val lastLocalAutoBackupError = stringPreferencesKey("last_local_auto_backup_error")
        val lastCloudAutoBackupAt = stringPreferencesKey("last_cloud_auto_backup_at")
        val lastCloudAutoBackupError = stringPreferencesKey("last_cloud_auto_backup_error")
        val lastManualBackupAt = stringPreferencesKey("last_manual_backup_at")
        val backupReminderSnoozedUntil = stringPreferencesKey("backup_reminder_snoozed_until")
    }

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var latestSnapshot: AppPreferences? = null

    val preferences: Flow<AppPreferences> = context.pvlDataStore.data.map { p ->
        val regional = regionalPreferences()
        val muted = p[Keys.mutedVehicles]?.let {
            runCatching { json.decodeFromString<Set<String>>(it) }.getOrNull()
        } ?: emptySet()
        AppPreferences(
            activeVehicleId = p[Keys.activeVehicleId],
            defaultCurrency = p[Keys.defaultCurrency] ?: regional.defaultCurrency,
            defaultDistanceUnit = p[Keys.defaultDistanceUnit] ?: regional.defaultDistanceUnit,
            defaultQuantityUnit = p[Keys.defaultQuantityUnit] ?: regional.defaultQuantityUnit,
            defaultTimezone = p[Keys.defaultTimezone] ?: regional.defaultTimezone,
            themeMode = p[Keys.themeMode] ?: "SYSTEM",
            dynamicColors = p[Keys.dynamicColors] ?: false,
            homeLayout = HomeLayout.fromStored(p[Keys.homeLayout]).id,
            localeTag = p[Keys.localeTag] ?: regional.localeTag,
            privacyMode = p[Keys.privacyMode] ?: false,
            biometricLock = p[Keys.biometricLock] ?: false,
            reminderHour = p[Keys.reminderHour] ?: 9,
            reminderMinute = p[Keys.reminderMinute] ?: 0,
            mutedVehicleIds = muted,
            weatherOptIn = p[Keys.weatherOptIn] ?: false,
            stationOverpassOptIn = p[Keys.stationOverpassOptIn] ?: false,
            openFreeMapOptIn = p[Keys.openFreeMapOptIn] ?: false,
            customPriceFeedUrl = p[Keys.customPriceFeedUrl] ?: "",
            stationRadiusKm = p[Keys.stationRadiusKm] ?: 15,
            priceTtlHours = p[Keys.priceTtlHours] ?: 24,
            cloudProvider = p[Keys.cloudProvider] ?: "NONE",
            cloudAutoBackup = p[Keys.cloudAutoBackup] ?: false,
            cloudRetentionCount = p[Keys.cloudRetentionCount] ?: 5,
            onboardingCompleted = p[Keys.onboardingCompleted] ?: false,
            pinnedWidgetVehicleId = p[Keys.pinnedWidgetVehicleId],
            autoOdoOnTrip = p[Keys.autoOdoOnTrip] ?: false,
            localAutoBackupEnabled = p[Keys.localAutoBackupEnabled] ?: false,
            localAutoBackupTreeUri = p[Keys.localAutoBackupTreeUri],
            localRetentionCount = p[Keys.localRetentionCount] ?: 5,
            lastLocalAutoBackupAt = p[Keys.lastLocalAutoBackupAt],
            lastLocalAutoBackupError = p[Keys.lastLocalAutoBackupError],
            lastCloudAutoBackupAt = p[Keys.lastCloudAutoBackupAt],
            lastCloudAutoBackupError = p[Keys.lastCloudAutoBackupError],
            lastManualBackupAt = p[Keys.lastManualBackupAt],
            backupReminderSnoozedUntil = p[Keys.backupReminderSnoozedUntil],
        )
    }.onEach { latestSnapshot = it }

    fun cachedOrNull(): AppPreferences? = latestSnapshot

    suspend fun current(): AppPreferences = latestSnapshot ?: preferences.first().also { latestSnapshot = it }

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        val next = transform(current())
        writeAll(next)
    }

    suspend fun setActiveVehicle(id: String?) = update { it.copy(activeVehicleId = id) }

    suspend fun resetToDefaults() {
        val currentActive = current().activeVehicleId
        writeAll(regionalPreferences().copy(activeVehicleId = currentActive, onboardingCompleted = true))
    }

    suspend fun exportJson(): String = json.encodeToString(current())

    /** App lock stays as it is set on this phone: a backup must neither switch it off nor lock someone out. */
    suspend fun restoreFromJson(raw: String) {
        val decoded = runCatching { json.decodeFromString<AppPreferences>(raw) }.getOrNull() ?: return
        writeAll(decoded.copy(biometricLock = current().biometricLock))
    }

    private suspend fun writeAll(s: AppPreferences) {
        context.pvlDataStore.edit { p ->
            if (s.activeVehicleId != null) p[Keys.activeVehicleId] = s.activeVehicleId else p.remove(Keys.activeVehicleId)
            p[Keys.defaultCurrency] = s.defaultCurrency
            p[Keys.defaultDistanceUnit] = s.defaultDistanceUnit
            p[Keys.defaultQuantityUnit] = s.defaultQuantityUnit
            p[Keys.defaultTimezone] = s.defaultTimezone
            p[Keys.themeMode] = s.themeMode
            p[Keys.dynamicColors] = s.dynamicColors
            p[Keys.homeLayout] = HomeLayout.fromStored(s.homeLayout).id
            p[Keys.localeTag] = s.localeTag
            p[Keys.privacyMode] = s.privacyMode
            p[Keys.biometricLock] = s.biometricLock
            p[Keys.reminderHour] = s.reminderHour
            p[Keys.reminderMinute] = s.reminderMinute
            p[Keys.mutedVehicles] = json.encodeToString(s.mutedVehicleIds)
            p[Keys.weatherOptIn] = s.weatherOptIn
            p[Keys.stationOverpassOptIn] = s.stationOverpassOptIn
            p[Keys.openFreeMapOptIn] = s.openFreeMapOptIn
            p[Keys.customPriceFeedUrl] = s.customPriceFeedUrl
            p[Keys.stationRadiusKm] = s.stationRadiusKm
            p[Keys.priceTtlHours] = s.priceTtlHours
            p[Keys.cloudProvider] = s.cloudProvider
            p[Keys.cloudAutoBackup] = s.cloudAutoBackup
            p[Keys.cloudRetentionCount] = s.cloudRetentionCount
            p[Keys.onboardingCompleted] = s.onboardingCompleted
            if (s.pinnedWidgetVehicleId != null) p[Keys.pinnedWidgetVehicleId] = s.pinnedWidgetVehicleId else p.remove(Keys.pinnedWidgetVehicleId)
            p[Keys.autoOdoOnTrip] = s.autoOdoOnTrip
            p[Keys.localAutoBackupEnabled] = s.localAutoBackupEnabled
            if (s.localAutoBackupTreeUri != null) p[Keys.localAutoBackupTreeUri] = s.localAutoBackupTreeUri else p.remove(Keys.localAutoBackupTreeUri)
            p[Keys.localRetentionCount] = s.localRetentionCount.coerceAtLeast(1)
            if (s.lastLocalAutoBackupAt != null) p[Keys.lastLocalAutoBackupAt] = s.lastLocalAutoBackupAt else p.remove(Keys.lastLocalAutoBackupAt)
            if (s.lastLocalAutoBackupError != null) p[Keys.lastLocalAutoBackupError] = s.lastLocalAutoBackupError else p.remove(Keys.lastLocalAutoBackupError)
            if (s.lastCloudAutoBackupAt != null) p[Keys.lastCloudAutoBackupAt] = s.lastCloudAutoBackupAt else p.remove(Keys.lastCloudAutoBackupAt)
            if (s.lastCloudAutoBackupError != null) p[Keys.lastCloudAutoBackupError] = s.lastCloudAutoBackupError else p.remove(Keys.lastCloudAutoBackupError)
            if (s.lastManualBackupAt != null) p[Keys.lastManualBackupAt] = s.lastManualBackupAt else p.remove(Keys.lastManualBackupAt)
            if (s.backupReminderSnoozedUntil != null) p[Keys.backupReminderSnoozedUntil] = s.backupReminderSnoozedUntil else p.remove(Keys.backupReminderSnoozedUntil)
        }
        latestSnapshot = s.copy(homeLayout = HomeLayout.fromStored(s.homeLayout).id)
    }
}
