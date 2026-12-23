package com.personal.vehicleledger.tracking

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * FR-13 opt-in Bluetooth trip automation receiver.
 * Handles ACL connect/disconnect for user-bound vehicle Bluetooth devices with debounce and
 * a notification to tap since Android 11, which gives no location to a trip started in the background.
 */
class BluetoothTripReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val key = device?.address ?: return

        val pending = goAsync()
        val app = context.applicationContext as VehicleLedgerApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = app.container.db
                val binding = db.vehicleDao().findEnabledBluetoothBinding(key) ?: return@launch
                val activeSession = db.tripDao().getActiveSession()

                if (action == BluetoothDevice.ACTION_ACL_CONNECTED) {
                    val deviceLabel = binding.label ?: "Vehicle Bluetooth"
                    val title = context.getString(R.string.trip_prompt_connected, deviceLabel)
                    val isSameVehicle = activeSession?.vehicleId == binding.vehicleId
                    if (activeSession == null) {
                        startOrAsk(context, TripTrackingService.startIntent(context, binding.vehicleId, trigger = "BLUETOOTH")) {
                            val start = StartTripActivity.startIntent(context, trigger = "BLUETOOTH", vehicleId = binding.vehicleId)
                            TripPrompt.show(context, title, context.getString(R.string.trip_prompt_start), start)
                        }
                    } else if (isSameVehicle && activeSession.status == "RECORDING") {
                        cancelPendingDisconnect(context)
                    } else if (isSameVehicle && activeSession.status in listOf("PAUSED", "RECOVERABLE")) {
                        if (activeSession.status == "PAUSED") cancelPendingDisconnect(context)
                        val resume = Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME)
                        startOrAsk(context, resume) {
                            TripPrompt.show(context, title, context.getString(R.string.trip_prompt_resume), StartTripActivity.resumeIntent(context))
                        }
                    }
                } else if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
                    TripPrompt.clear(context)
                    if (activeSession != null && activeSession.vehicleId == binding.vehicleId) {
                        runCatching {
                            context.startService(
                                Intent(context, TripTrackingService::class.java).apply {
                                    this.action = TripTrackingService.ACTION_BT_DISCONNECT_GRACE
                                    putExtra(TripTrackingService.EXTRA_DISCONNECT_POLICY, binding.disconnectPolicy)
                                    putExtra(TripTrackingService.EXTRA_GRACE_SECONDS, binding.graceSeconds)
                                }
                            )
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** Since Android 11 a trip started from here would run without location, so [ask] offers it in a notification. */
    private fun startOrAsk(context: Context, service: Intent, ask: () -> Unit) {
        val isStarted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
            runCatching { ContextCompat.startForegroundService(context, service) }.isSuccess
        if (!isStarted) ask()
    }

    private fun cancelPendingDisconnect(context: Context) {
        runCatching {
            context.startService(Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_BT_RECONNECTED))
        }
    }
}
