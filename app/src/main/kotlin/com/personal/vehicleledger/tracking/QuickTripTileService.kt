package com.personal.vehicleledger.tracking

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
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
 * Starting goes through [StartTripActivity], because Android gives no location to a trip started out of sight.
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
            val isStopping = activeSession != null && runCatching {
                startService(Intent(this@QuickTripTileService, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP))
            }.isSuccess
            if (isStopping) {
                refreshTileState()
            } else {
                // Also shows the trip if it couldn't be stopped from here.
                withContext(Dispatchers.Main) { openStartTrip() }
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
    private fun openStartTrip() {
        val intent = StartTripActivity.startIntent(this, trigger = "QS_TILE")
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
