package com.personal.vehicleledger.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.VehicleLedgerApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android Quick Settings tile for one-tap GPS trip start/stop from the notification shade.
 * Falls back safely to opening the Trips tab when location permission or foreground start
 * is unavailable.
 */
class QuickTripTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val app = applicationContext as VehicleLedgerApp
            val db = app.container.db
            val activeSession = db.tripDao().getActiveSession()
            if (activeSession != null) {
                runCatching {
                    startService(Intent(this@QuickTripTileService, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP))
                }
                refreshTileState()
                return@launch
            }

            val prefs = app.container.prefs.preferences.first()
            val vehicles = db.vehicleDao().getAll().filter { it.archived == 0 }
            val activeVehicle = vehicles.firstOrNull { it.id == prefs.activeVehicleId } ?: vehicles.firstOrNull()
            val hasLoc = ContextCompat.checkSelfPermission(this@QuickTripTileService, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this@QuickTripTileService, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

            val started = if (activeVehicle != null && hasLoc) {
                runCatching {
                    ContextCompat.startForegroundService(
                        this@QuickTripTileService,
                        TripTrackingService.startIntent(this@QuickTripTileService, activeVehicle.id, trigger = "QS_TILE"),
                    )
                }.isSuccess
            } else {
                false
            }

            if (started) {
                refreshTileState()
            } else {
                withContext(Dispatchers.Main) { openTripsScreen() }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun refreshTileState() {
        scope.launch {
            val app = applicationContext as VehicleLedgerApp
            val db = app.container.db
            val activeSession = db.tripDao().getActiveSession()
            val prefs = app.container.prefs.preferences.first()
            val vehicles = db.vehicleDao().getAll().filter { it.archived == 0 }
            val activeVehicle = vehicles.firstOrNull { it.id == prefs.activeVehicleId } ?: vehicles.firstOrNull()

            withContext(Dispatchers.Main) {
                val tile = qsTile ?: return@withContext
                tile.state = if (activeSession != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.label = if (activeSession != null) "Stop Trip" else "Start Trip"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = activeVehicle?.name ?: "Tap to open"
                }
                tile.updateTile()
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openTripsScreen() {
        val intent = Intent(this, MainActivity::class.java).apply {
            data = Uri.parse("pvl://trips")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                403,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
