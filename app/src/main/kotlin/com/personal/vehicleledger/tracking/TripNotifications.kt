package com.personal.vehicleledger.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.R

/** Builds the notification that is shown while a trip records, with its buttons. */
internal class TripNotifications(private val context: Context) {
    private val openTrip: PendingIntent
        get() = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply { data = Uri.parse("pvl://live-trip") },
            PENDING_FLAGS,
        )
    private val resume get() = action(1, R.drawable.ic_notif_play, "Resume", TripTrackingService.ACTION_RESUME)
    private val pause get() = action(2, R.drawable.ic_notif_pause, "Pause", TripTrackingService.ACTION_PAUSE)
    private val stop get() = action(3, R.drawable.ic_notif_stop, "Stop", TripTrackingService.ACTION_STOP)
    private val discard get() = action(4, R.drawable.ic_notif_discard, "Discard", TripTrackingService.ACTION_DISCARD)

    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(TripTrackingService.CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(TripTrackingService.CHANNEL_ID, "Trip Recording", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    /** Shown for the moment before the trip's own numbers are known, because Android wants a notification at once. */
    fun starting(text: String): Notification = builder()
        .setContentTitle("MotoLedger")
        .setContentText(text)
        .addAction(pause)
        .addAction(stop)
        .build()

    fun live(model: LiveTripNotificationModel): Notification {
        val actions = if (model.paused) listOf(resume, stop, discard) else listOf(pause, stop)
        return builder()
            .setContentTitle(model.title)
            .setContentText(model.collapsedText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(model.expandedText)
                    .setBigContentTitle(model.title)
            )
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(if (model.privacyMode) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setUsesChronometer(model.usesChronometer)
            .setShowWhen(model.usesChronometer)
            .setWhen(model.chronometerBaseEpochMs)
            .apply { actions.forEach { addAction(it) } }
            .build()
    }

    private fun builder() = NotificationCompat.Builder(context, TripTrackingService.CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notif_trip)
        .setContentIntent(openTrip)
        .setOngoing(true)
        .setOnlyAlertOnce(true)

    /** Android tells pending intents apart by [requestCode], so each button needs its own. */
    private fun action(requestCode: Int, icon: Int, label: String, serviceAction: String) = NotificationCompat.Action(
        icon,
        label,
        PendingIntent.getService(
            context,
            requestCode,
            Intent(context, TripTrackingService::class.java).setAction(serviceAction),
            PENDING_FLAGS,
        ),
    )

    private companion object {
        const val PENDING_FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
