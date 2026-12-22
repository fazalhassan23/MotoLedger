package com.personal.vehicleledger.tracking

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * FR-13 opt-in Bluetooth trip automation receiver.
 * Handles ACL connect/disconnect for user-bound vehicle Bluetooth devices with debounce and
 * safe actionable-notification fallback when Android 12+ blocks background FGS start.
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
                    if (activeSession == null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            // Android 14+ forbids starting a location FGS from the background without a visible activity.
                            postActionableTripPrompt(context, deviceLabel, "Tap to start trip tracking")
                        } else {
                            val started = runCatching {
                                ContextCompat.startForegroundService(
                                    context,
                                    TripTrackingService.startIntent(context, binding.vehicleId, trigger = "BLUETOOTH")
                                )
                            }.isSuccess
                            if (!started) {
                                postActionableTripPrompt(context, deviceLabel, "Tap to start trip tracking")
                            }
                        }
                    } else if (activeSession.status == "RECORDING" && activeSession.vehicleId == binding.vehicleId) {
                        runCatching {
                            context.startService(
                                Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_BT_RECONNECTED)
                            )
                        }
                    } else if (activeSession.status == "PAUSED" && activeSession.vehicleId == binding.vehicleId) {
                        runCatching {
                            context.startService(
                                Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_BT_RECONNECTED)
                            )
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            postActionableTripPrompt(context, deviceLabel, "Tap to resume trip tracking")
                        } else {
                            val resumed = runCatching {
                                ContextCompat.startForegroundService(
                                    context,
                                    Intent(context, TripTrackingService::class.java).setAction(TripTrackingService.ACTION_RESUME)
                                )
                            }.isSuccess
                            if (!resumed) {
                                postActionableTripPrompt(context, deviceLabel, "Tap to resume trip tracking")
                            }
                        }
                    }
                } else if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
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

    private fun postActionableTripPrompt(context: Context, deviceName: String, message: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val chId = "pvl_bt_prompt"
        if (nm.getNotificationChannel(chId) == null) {
            nm.createNotificationChannel(NotificationChannel(chId, "Trip Automation Prompts", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val pi = PendingIntent.getActivity(
            context, 42,
            Intent(context, MainActivity::class.java).apply { data = Uri.parse("pvl://trips") },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, chId)
            .setSmallIcon(R.drawable.ic_notif_trip)
            .setContentTitle("$deviceName connected")
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(4102, notif)
    }
}
