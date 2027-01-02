package com.personal.vehicleledger

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.updateAll
import com.personal.vehicleledger.data.LedgerRepository
import com.personal.vehicleledger.data.MediaStoreManager
import com.personal.vehicleledger.data.PreferencesRepository
import com.personal.vehicleledger.data.SecureCredentialStore
import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import com.personal.vehicleledger.importexport.FuelioImportEngine
import com.personal.vehicleledger.importexport.NativeBackupEngine
import com.personal.vehicleledger.providers.CloudBackupManager
import com.personal.vehicleledger.providers.OpenMeteoWeatherProvider
import com.personal.vehicleledger.providers.OpenRouteServiceProvider
import com.personal.vehicleledger.providers.ReceiptOcrEngine
import com.personal.vehicleledger.providers.StationProviderManager
import androidx.work.Configuration
import androidx.work.WorkManager
import com.personal.vehicleledger.support.CrashReportStore
import com.personal.vehicleledger.tracking.WorkScheduler
import com.personal.vehicleledger.widgets.QuickTripWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class AppContainer(
    context: Context,
    inMemoryDb: Boolean = false,
    val ocrEngine: ReceiptOcrEngine = ReceiptOcrEngine(context),
) {
    val db: VehicleLedgerDatabase = VehicleLedgerDatabase.create(context, inMemory = inMemoryDb)
    val prefs: PreferencesRepository = PreferencesRepository(context)
    val creds: SecureCredentialStore = SecureCredentialStore(context)
    val mediaStore: MediaStoreManager = MediaStoreManager(context)
    val repo: LedgerRepository = LedgerRepository(db, mediaStore)
    val importEngine: FuelioImportEngine = FuelioImportEngine(context, repo, mediaStore)
    val backupEngine: NativeBackupEngine = NativeBackupEngine(context, repo, prefs, mediaStore)
    val weatherProvider: OpenMeteoWeatherProvider = OpenMeteoWeatherProvider(context)
    val stationProviders: StationProviderManager = StationProviderManager(context, creds)
    val routingProvider: OpenRouteServiceProvider = OpenRouteServiceProvider(context, creds)
    val cloudBackup: CloudBackupManager = CloudBackupManager(context, creds)
    val crashReports: CrashReportStore = CrashReportStore(context)
}

class VehicleLedgerApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    internal fun replaceContainerForTest(testContainer: AppContainer) {
        container = testContainer
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        val appStartedMs = System.currentTimeMillis()
        container = AppContainer(this)
        container.crashReports.install()
        // The first screen doesn't depend on scheduled work, and setting it up opens WorkManager's own database.
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                if (!WorkManager.isInitialized()) {
                    WorkManager.initialize(this@VehicleLedgerApp, workManagerConfiguration)
                }
                WorkScheduler.scheduleAll(this@VehicleLedgerApp)
            }
        }
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { container.mediaStore.deleteTemporaryFiles(olderThanMs = TimeUnit.DAYS.toMillis(1)) }
        }
        CoroutineScope(Dispatchers.IO).launch {
            val tripDao = container.db.tripDao()
            runCatching { tripDao.markInterruptedSessions(appStartedMs) }
            // Trips also start and end from the tile, the notification and Bluetooth, so the widget follows the database.
            runCatching {
                tripDao.observeActiveSession().map { it?.status }.distinctUntilChanged().collect {
                    QuickTripWidget().updateAll(this@VehicleLedgerApp)
                }
            }
        }
    }
}
