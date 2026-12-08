package com.personal.vehicleledger.tracking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.personal.vehicleledger.MainActivity
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.data.db.TripEntity
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.data.db.TripStopEntity
import com.pvl.domain.FilterConfig
import com.pvl.domain.GpsSample
import com.pvl.domain.TripMath
import com.pvl.domain.WorkRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * FR-12 foreground GPS trip recording service.
 * Enforces single active session via DB partial unique index, supports pause/resume/stop/discard,
 * and falls back from FusedLocationProvider to platform LocationManager when needed.
 */
class TripTrackingService : LifecycleService() {
    private val app by lazy { application as VehicleLedgerApp }
    private var fusedClient: FusedLocationProviderClient? = null
    private var fusedCallback: LocationCallback? = null
    private var platformManager: LocationManager? = null
    private var platformListener: LocationListener? = null
    private val acceptedSamples = mutableListOf<GpsSample>()
    private var seqCounter = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        ensureChannel()
        when (intent?.action) {
            ACTION_START -> {
                val vehicleId = intent.getStringExtra(EXTRA_VEHICLE_ID)
                val trigger = intent.getStringExtra(EXTRA_TRIGGER) ?: "MANUAL"
                if (vehicleId != null) {
                    startForeground(NOTIF_ID, buildNotification("Starting trip…", paused = false))
                    lifecycleScope.launch(Dispatchers.IO) { startRecording(vehicleId, trigger) }
                }
            }
            ACTION_PAUSE -> lifecycleScope.launch(Dispatchers.IO) { pauseRecording() }
            ACTION_RESUME -> lifecycleScope.launch(Dispatchers.IO) { resumeRecording() }
            ACTION_STOP -> lifecycleScope.launch(Dispatchers.IO) { stopAndFinalize(discard = false) }
            ACTION_DISCARD -> lifecycleScope.launch(Dispatchers.IO) { stopAndFinalize(discard = true) }
        }
        return START_NOT_STICKY
    }

    private suspend fun startRecording(vehicleId: String, trigger: String) {
        val db = app.container.db
        val existing = db.tripDao().getActiveSession()
        if (existing != null) {
            updateNotif("Trip already active", existing.status == "PAUSED")
            return
        }
        if (!hasLocationPermission()) {
            stopSelf()
            return
        }

        val now = System.currentTimeMillis()
        val vehicle = db.vehicleDao().getById(vehicleId) ?: return
        val zone = ZoneId.of(vehicle.timezone)
        val localStart = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        val tripId = UUID.randomUUID().toString()
        val sessionId = UUID.randomUUID().toString()

        db.withTransaction {
            db.tripDao().upsert(
                TripEntity(
                    id = tripId,
                    vehicleId = vehicleId,
                    source = "GPS",
                    status = "REVIEW",
                    startMs = now,
                    startLocal = localStart,
                    zone = vehicle.timezone,
                    createdMs = now,
                    updatedMs = now,
                )
            )
            db.tripDao().insertSession(
                TrackingSessionEntity(
                    id = sessionId,
                    vehicleId = vehicleId,
                    tripId = tripId,
                    status = "RECORDING",
                    startedMs = now,
                    lastCheckpointMs = now,
                    segmentNo = 0,
                    trigger = trigger,
                )
            )
        }
        acceptedSamples.clear()
        seqCounter = 0
        beginLocationUpdates()
        updateNotif("Recording trip…", paused = false)
    }

    private suspend fun pauseRecording() {
        val db = app.container.db
        val s = db.tripDao().getActiveSession() ?: return
        if (s.status != "RECORDING") return
        stopLocationUpdates()
        db.tripDao().updateSession(s.copy(status = "PAUSED", lastCheckpointMs = System.currentTimeMillis()))
        updateNotif("Trip paused", paused = true)
    }

    private suspend fun resumeRecording() {
        val db = app.container.db
        val s = db.tripDao().getActiveSession() ?: return
        if (s.status != "PAUSED" && s.status != "RECOVERABLE") return
        db.tripDao().updateSession(s.copy(status = "RECORDING", segmentNo = s.segmentNo + 1, lastCheckpointMs = System.currentTimeMillis()))
        beginLocationUpdates()
        updateNotif("Recording trip…", paused = false)
    }

    private suspend fun stopAndFinalize(discard: Boolean) {
        stopLocationUpdates()
        val db = app.container.db
        val session = db.tripDao().getActiveSession()
        if (session == null || session.tripId == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val tripId = session.tripId
        if (discard) {
            db.withTransaction {
                db.tripDao().updateSession(session.copy(status = "ENDED", lastCheckpointMs = System.currentTimeMillis()))
                db.tripDao().deleteById(tripId)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val pts = db.tripDao().getPoints(tripId).filter { it.accepted == 1 }.map {
            GpsSample(
                epochMs = it.capturedMs,
                elapsedMs = (it.elapsedNanos ?: (it.capturedMs * 1_000_000L)) / 1_000_000L,
                lat = it.latitude,
                lon = it.longitude,
                accuracyM = it.accuracyM,
                speedMps = it.speedMps,
                altitudeM = it.altitudeM,
                segment = it.segmentNo,
            )
        }
        val stats = TripMath.stats(pts)
        val now = System.currentTimeMillis()
        val trip = db.tripDao().getById(tripId)
        if (trip != null) {
            val zone = ZoneId.of(trip.zone)
            val endLocal = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            val startDt = runCatching { LocalDateTime.parse(trip.startLocal) }.getOrNull()
            val schedules = db.tripDao().getWorkSchedules().filter { it.active == 1 && (it.vehicleId == null || it.vehicleId == trip.vehicleId) }
            val matchedCategory = if (startDt != null) {
                schedules.firstOrNull { ws ->
                    WorkRule(WorkRule.daysOf(ws.dayMask), ws.startMinute, ws.endMinute).isWork(startDt)
                }?.categoryId
            } else null

            val distanceM = kotlin.math.round(stats.distanceM).toLong()
            db.withTransaction {
                db.tripDao().upsert(
                    trip.copy(
                        status = "SAVED",
                        endMs = now,
                        endLocal = endLocal,
                        distanceM = distanceM,
                        activeDurationMs = stats.activeMs,
                        movingDurationMs = stats.movingMs,
                        maxSpeedMps = stats.maxSpeedMps,
                        categoryId = matchedCategory ?: trip.categoryId,
                        classificationSource = if (matchedCategory != null) "WORK_RULE" else trip.classificationSource,
                        updatedMs = now,
                    )
                )
                db.tripDao().deleteStops(tripId)
                db.tripDao().insertStops(
                    stats.stops.map { st ->
                        TripStopEntity(UUID.randomUUID().toString(), tripId, st.startEpochMs, st.endEpochMs, st.lat, st.lon, "DWELL_RADIUS")
                    }
                )
                db.tripDao().updateSession(session.copy(status = "ENDED", lastCheckpointMs = now))
            }
            if (distanceM > 0L && app.container.prefs.current().autoOdoOnTrip) {
                app.container.repo.approveTripOdometerProposal(tripId)
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun beginLocationUpdates() {
        val fine = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return
        val client = LocationServices.getFusedLocationProviderClient(this).also { fusedClient = it }
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
            .setMinUpdateDistanceMeters(10f)
            .build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(res: LocationResult) {
                res.locations.forEach { onNewLocation(it) }
            }
        }.also { fusedCallback = it }
        try {
            client.requestLocationUpdates(req, cb, Looper.getMainLooper())
        } catch (_: SecurityException) {
            stopSelf()
        } catch (_: Throwable) {
            // Fallback to platform LocationManager
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            platformManager = lm
            val listener = LocationListener { loc -> onNewLocation(loc) }.also { platformListener = it }
            try {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5_000L, 10f, listener, Looper.getMainLooper())
            } catch (_: SecurityException) {
                stopSelf()
            }
        }
    }

    private fun stopLocationUpdates() {
        fusedCallback?.let { fusedClient?.removeLocationUpdates(it) }
        fusedCallback = null
        platformListener?.let { platformManager?.removeUpdates(it) }
        platformListener = null
    }

    private fun onNewLocation(loc: Location) {
        lifecycleScope.launch(Dispatchers.IO) {
            val db = app.container.db
            val s = db.tripDao().getActiveSession() ?: return@launch
            if (s.status != "RECORDING" || s.tripId == null) return@launch
            val sample = GpsSample(
                epochMs = if (loc.time > 0) loc.time else System.currentTimeMillis(),
                elapsedMs = SystemClock.elapsedRealtime(),
                lat = loc.latitude,
                lon = loc.longitude,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
                speedMps = if (loc.hasSpeed()) loc.speed else null,
                altitudeM = if (loc.hasAltitude()) loc.altitude else null,
                segment = s.segmentNo,
            )
            val decisions = TripMath.filter(acceptedSamples + sample, FilterConfig())
            val d = decisions.last()
            if (d.accepted) acceptedSamples += sample
            val seq = seqCounter++
            db.tripDao().insertPoints(
                listOf(
                    TripPointEntity(
                        tripId = s.tripId,
                        seq = seq,
                        segmentNo = sample.segment,
                        capturedMs = sample.epochMs,
                        elapsedNanos = sample.elapsedMs * 1_000_000L,
                        latitude = sample.lat,
                        longitude = sample.lon,
                        accuracyM = sample.accuracyM,
                        altitudeM = sample.altitudeM,
                        speedMps = sample.speedMps,
                        accepted = if (d.accepted) 1 else 0,
                        rejectionReason = d.reason,
                    )
                )
            )
        }
    }

    private fun hasLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Trip Recording", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun updateNotif(text: String, paused: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text, paused))
    }

    private fun buildNotification(text: String, paused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply { data = android.net.Uri.parse("pvl://trips") },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleAction = if (paused) {
            NotificationCompat.Action(
                R.drawable.ic_notif_play, "Resume",
                PendingIntent.getService(this, 1, Intent(this, TripTrackingService::class.java).setAction(ACTION_RESUME), PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            NotificationCompat.Action(
                R.drawable.ic_notif_pause, "Pause",
                PendingIntent.getService(this, 2, Intent(this, TripTrackingService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)
            )
        }
        val stopAction = NotificationCompat.Action(
            R.drawable.ic_notif_stop, "Stop",
            PendingIntent.getService(this, 3, Intent(this, TripTrackingService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_trip)
            .setContentTitle("Personal Vehicle Ledger")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(toggleAction)
            .addAction(stopAction)
            .build()
    }

    override fun onDestroy() {
        stopLocationUpdates()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "pvl_trip_tracking"
        const val NOTIF_ID = 4101
        const val ACTION_START = "com.personal.vehicleledger.trip.START"
        const val ACTION_PAUSE = "com.personal.vehicleledger.trip.PAUSE"
        const val ACTION_RESUME = "com.personal.vehicleledger.trip.RESUME"
        const val ACTION_STOP = "com.personal.vehicleledger.trip.STOP"
        const val ACTION_DISCARD = "com.personal.vehicleledger.trip.DISCARD"
        const val EXTRA_VEHICLE_ID = "vehicle_id"
        const val EXTRA_TRIGGER = "trigger"

        fun startIntent(context: Context, vehicleId: String, trigger: String = "MANUAL") =
            Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_VEHICLE_ID, vehicleId)
                putExtra(EXTRA_TRIGGER, trigger)
            }
    }
}
