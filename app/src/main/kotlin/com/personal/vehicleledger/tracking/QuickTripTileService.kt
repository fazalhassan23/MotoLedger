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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Android Quick Settings tile for one-tap GPS trip start/stop from the notification shade.
 * Starting goes through [StartTripActivity], because Android gives no location to a trip started out of sight.
 */
class QuickTripTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var labelUpdates: Job? = null
    private var shownLabel: Label? = null

    override fun onStartListening() {
        super.onStartListening()
        keepLabelCurrent()
    }

    override fun onClick() {
        super.onClick()
        // The tap means what the tile said, so a label that is behind never ends a trip by accident.
        val saidStop = qsTile?.state == Tile.STATE_ACTIVE
        keepLabelCurrent()
        scope.launch {
            val hasSession = (applicationContext as VehicleLedgerApp).container.db.tripDao().getActiveSession() != null
            if (!saidStop) {
                openStartTrip()
            } else if (hasSession) {
                val stop = Intent(this@QuickTripTileService, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_STOP)
                // If it can't be stopped from here, show the trip.
                if (runCatching { startService(stop) }.isFailure) openStartTrip()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Follows the trip for as long as the tile is connected, since a trip starts and ends a while after the tap. */
    private fun keepLabelCurrent() {
        if (labelUpdates?.isActive == true) {
            shownLabel?.let(::show)
            return
        }
        val container = (applicationContext as VehicleLedgerApp).container
        labelUpdates = scope.launch {
            combine(
                container.db.tripDao().observeActiveSession(),
                container.db.vehicleDao().observeAll(),
                container.prefs.preferences,
            ) { session, vehicles, prefs ->
                val current = vehicles.filter { it.archived == 0 }
                Label(isRecording = session != null, vehicle = (current.firstOrNull { it.id == prefs.activeVehicleId } ?: current.firstOrNull())?.name)
            }.distinctUntilChanged().collect { label ->
                shownLabel = label
                show(label)
            }
        }
    }

    private fun show(label: Label) {
        val tile = qsTile ?: return
        tile.state = if (label.isRecording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (label.isRecording) "Stop Trip" else "Start Trip"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = label.vehicle ?: "Tap to open"
        }
        tile.updateTile()
    }

    private data class Label(val isRecording: Boolean, val vehicle: String?)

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
