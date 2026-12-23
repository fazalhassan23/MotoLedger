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
import com.pvl.domain.Geo
import com.pvl.domain.GeoPoint
import com.pvl.domain.GpsSample
import com.pvl.domain.SampleDecision
import com.pvl.domain.StillnessFilter
import com.pvl.domain.TripMath
import com.pvl.domain.WrongStartDetector
import com.pvl.domain.WorkRule
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.round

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
    private val wrongStart = WrongStartDetector()
    private val stillness = StillnessFilter()
    private var seqCounter = 0
    private var sessionContext: LiveTripSessionContext? = null
    private var runtimeState = TrackingSessionRuntimeState()
    private var hydratedTripId: String? = null
    private var lastNotifUpdateElapsedMs = 0L
    private var btDisconnectJob: kotlinx.coroutines.Job? = null
    private val sampleMutex = kotlinx.coroutines.sync.Mutex()
    private var incrementalDistanceM: Double = 0.0
    private var incrementalMovingMs: Long = 0L
    private var stopAnchor: GpsSample? = null
    private var stopCountedForAnchor: Boolean = false
    private var incrementalStopsCount: Int = 0
    private val startsLock = Any()
    private var lastStartId = 0
    private var waitingStarts = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        synchronized(startsLock) {
            lastStartId = startId
            if (intent?.action == ACTION_START && intent.hasExtra(EXTRA_VEHICLE_ID)) waitingStarts++
        }
        ensureChannel()
        when (intent?.action) {
            ACTION_START -> {
                btDisconnectJob?.cancel()
                btDisconnectJob = null
                val vehicleId = intent.getStringExtra(EXTRA_VEHICLE_ID)
                val trigger = intent.getStringExtra(EXTRA_TRIGGER) ?: "MANUAL"
                if (vehicleId != null) {
                    if (!safeStartForeground("Starting trip…", paused = false)) {
                        askToTryAgain(StartTripActivity.startIntent(this, trigger, vehicleId))
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    runInOrder { startRecording(vehicleId, trigger) }
                }
            }
            ACTION_PAUSE -> {
                btDisconnectJob?.cancel()
                btDisconnectJob = null
                runInOrder { pauseRecording() }
            }
            ACTION_RESUME -> {
                btDisconnectJob?.cancel()
                btDisconnectJob = null
                if (hydratedTripId == null && !safeStartForeground("Resuming trip…", paused = false)) {
                    askToTryAgain(StartTripActivity.resumeIntent(this))
                    stopSelf()
                    return START_NOT_STICKY
                }
                runInOrder { resumeRecording() }
            }
            ACTION_BT_RECONNECTED -> {
                btDisconnectJob?.cancel()
                btDisconnectJob = null
            }
            ACTION_BT_DISCONNECT_GRACE -> {
                val policy = intent.getStringExtra(EXTRA_DISCONNECT_POLICY) ?: "STOP"
                val graceSec = intent.getIntExtra(EXTRA_GRACE_SECONDS, 120).coerceAtLeast(0)
                btDisconnectJob?.cancel()
                btDisconnectJob = lifecycleScope.launch(Dispatchers.IO) {
                    if (graceSec > 0) kotlinx.coroutines.delay(graceSec * 1000L)
                    if (policy == "PAUSE") pauseRecording() else stopAndFinalize(discard = false)
                }
            }
            ACTION_STOP -> {
                btDisconnectJob?.cancel()
                btDisconnectJob = null
                runInOrder { stopAndFinalize(discard = false) }
            }
            ACTION_DISCARD -> {
                btDisconnectJob?.cancel()
                btDisconnectJob = null
                runInOrder { stopAndFinalize(discard = true) }
            }
        }
        return START_NOT_STICKY
    }

    /** Takes its place in the queue for [sampleMutex] at once, so a start right after a stop can't overtake it. */
    private fun runInOrder(command: suspend () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { command() }
    }

    private fun safeStartForeground(statusText: String, paused: Boolean): Boolean {
        return runCatching {
            startForeground(NOTIF_ID, buildBootstrapNotification(statusText, paused))
        }.isSuccess
    }

    /** A trip that can't be recorded must not fail unnoticed. */
    private fun askToTryAgain(onTap: Intent) = TripPrompt.show(
        this,
        getString(R.string.trip_not_recording_title),
        getString(R.string.trip_not_recording_text),
        onTap,
    )

    private suspend fun ensureHydrated(session: TrackingSessionEntity) {
        val tripId = session.tripId ?: return
        val db = app.container.db
        if (hydratedTripId != tripId) {
            val allPts = db.tripDao().getPoints(tripId)
            seqCounter = (allPts.maxOfOrNull { it.seq } ?: -1) + 1
            acceptedSamples.clear()
            allPts.filter { it.accepted == 1 }.mapTo(acceptedSamples) {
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
            val parsed = LiveTripNotification.parseRuntimeState(session.stateJson)
            runtimeState = parsed ?: TrackingSessionRuntimeState(
                accumulatedActiveMs = if (session.status == "PAUSED") {
                    ((session.lastCheckpointMs ?: session.startedMs) - session.startedMs).coerceAtLeast(0L)
                } else {
                    0L
                },
                segmentStartedMs = if (session.status == "RECORDING") session.startedMs else null,
            )
            if (acceptedSamples.isNotEmpty() && runtimeState.acceptedPoints == 0) {
                val stats = TripMath.stats(acceptedSamples)
                incrementalDistanceM = stats.distanceM
                incrementalMovingMs = stats.movingMs
                incrementalStopsCount = stats.stops.size
                stopAnchor = acceptedSamples.lastOrNull()
                stopCountedForAnchor = false
                runtimeState = runtimeState.copy(
                    distanceM = round(stats.distanceM).toLong(),
                    movingAvgSpeedMps = stats.movingAvgSpeedMps,
                    maxSpeedMps = stats.maxSpeedMps,
                    movingMs = stats.movingMs,
                    stopsCount = stats.stops.size,
                    lastAccuracyM = acceptedSamples.lastOrNull()?.accuracyM,
                    acceptedPoints = acceptedSamples.size,
                )
            } else {
                incrementalDistanceM = runtimeState.distanceM.toDouble()
                incrementalMovingMs = runtimeState.movingMs
                incrementalStopsCount = runtimeState.stopsCount
                stopAnchor = acceptedSamples.lastOrNull()
                stopCountedForAnchor = false
            }
            val trip = db.tripDao().getById(tripId)
            sessionContext = LiveTripNotification.loadSessionContext(
                db = db,
                vehicleId = session.vehicleId,
                tripId = tripId,
                trigger = session.trigger,
                tripStartLocal = trip?.startLocal,
            )
            hydratedTripId = tripId
        } else if (sessionContext == null) {
            val trip = db.tripDao().getById(tripId)
            sessionContext = LiveTripNotification.loadSessionContext(
                db = db,
                vehicleId = session.vehicleId,
                tripId = tripId,
                trigger = session.trigger,
                tripStartLocal = trip?.startLocal,
            )
        }
    }

    private suspend fun startRecording(vehicleId: String, trigger: String) = sampleMutex.withLock {
        synchronized(startsLock) { waitingStarts-- }
        val db = app.container.db
        val existing = db.tripDao().getActiveSession()
        if (existing != null) {
            ensureHydrated(existing)
            notifyLive(sessionStartedMs = existing.startedMs, paused = existing.status == "PAUSED", force = true)
            return@withLock
        }
        if (!hasLocationPermission()) {
            askToTryAgain(StartTripActivity.startIntent(this@TripTrackingService, trigger, vehicleId))
            stopSelf()
            return@withLock
        }

        val now = System.currentTimeMillis()
        val vehicle = db.vehicleDao().getById(vehicleId) ?: return@withLock stopUnlessStartedAgain()
        val zone = ZoneId.of(vehicle.timezone)
        val localStart = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        val tripId = UUID.randomUUID().toString()
        val sessionId = UUID.randomUUID().toString()
        val initialRuntime = TrackingSessionRuntimeState(accumulatedActiveMs = 0L, segmentStartedMs = now)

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
                    stateJson = LiveTripNotification.encodeRuntimeState(initialRuntime),
                )
            )
        }
        acceptedSamples.clear()
        seqCounter = 0
        incrementalDistanceM = 0.0
        incrementalMovingMs = 0L
        stopAnchor = null
        stopCountedForAnchor = false
        incrementalStopsCount = 0
        stillness.finish()
        runtimeState = initialRuntime
        hydratedTripId = tripId
        sessionContext = LiveTripNotification.loadSessionContext(db, vehicleId, tripId, trigger, localStart)
        TripPrompt.clear(this)
        beginLocationUpdates()
        notifyLive(sessionStartedMs = now, paused = false, force = true)
    }

    private suspend fun pauseRecording() = sampleMutex.withLock {
        val db = app.container.db
        val s = db.tripDao().getActiveSession() ?: return@withLock
        if (s.status != "RECORDING") return@withLock
        stopLocationUpdates()
        ensureHydrated(s)
        recordEndOfStop(s)
        val now = System.currentTimeMillis()
        val segElapsed = (now - (runtimeState.segmentStartedMs ?: s.lastCheckpointMs ?: s.startedMs)).coerceAtLeast(0L)
        runtimeState = runtimeState.copy(
            accumulatedActiveMs = runtimeState.accumulatedActiveMs + segElapsed,
            segmentStartedMs = null,
            currentSpeedMps = null,
        )
        db.tripDao().updateSession(
            s.copy(
                status = "PAUSED",
                lastCheckpointMs = now,
                stateJson = LiveTripNotification.encodeRuntimeState(runtimeState),
            )
        )
        notifyLive(sessionStartedMs = s.startedMs, paused = true, force = true)
    }

    private suspend fun resumeRecording() = sampleMutex.withLock {
        val db = app.container.db
        val s = db.tripDao().getActiveSession() ?: return@withLock stopUnlessStartedAgain()
        if (s.status != "PAUSED" && s.status != "RECOVERABLE") return@withLock
        ensureHydrated(s)
        val now = System.currentTimeMillis()
        runtimeState = runtimeState.copy(segmentStartedMs = now)
        db.tripDao().updateSession(
            s.copy(
                status = "RECORDING",
                segmentNo = s.segmentNo + 1,
                lastCheckpointMs = now,
                stateJson = LiveTripNotification.encodeRuntimeState(runtimeState),
            )
        )
        beginLocationUpdates()
        notifyLive(sessionStartedMs = s.startedMs, paused = false, force = true)
    }

    private suspend fun stopAndFinalize(discard: Boolean) = sampleMutex.withLock {
        stopLocationUpdates()
        val db = app.container.db
        val session = db.tripDao().getActiveSession()
        if (session == null || session.tripId == null) {
            clearCachedSessionState()
            stopUnlessStartedAgain()
            return@withLock
        }
        val tripId = session.tripId
        if (discard) {
            db.withTransaction {
                db.tripDao().updateSession(session.copy(status = "ENDED", lastCheckpointMs = System.currentTimeMillis()))
                db.tripDao().deleteById(tripId)
            }
            clearCachedSessionState()
            stopUnlessStartedAgain()
            return@withLock
        }

        recordEndOfStop(session)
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
            val stations = db.stationDao().getAll().filter { it.latitude != null && it.longitude != null }
            fun resolvePlaceLabel(lat: Double, lon: Double): String? {
                val pt = GeoPoint(lat, lon)
                val nearestStation = stations
                    .map { st -> st to Geo.haversine(pt, GeoPoint(st.latitude!!, st.longitude!!)) }
                    .filter { it.second <= 250.0 }
                    .minByOrNull { it.second }
                    ?.first
                return nearestStation?.let { "Near ${it.name}" }
            }
            val autoStartLabel = trip.startLabel ?: pts.firstOrNull()?.let { resolvePlaceLabel(it.lat, it.lon) }
            val autoEndLabel = trip.endLabel ?: pts.lastOrNull()?.let { resolvePlaceLabel(it.lat, it.lon) }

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
                        startLabel = autoStartLabel,
                        endLabel = autoEndLabel,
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
        clearCachedSessionState()
        stopUnlessStartedAgain()
    }

    /** A trip that was asked for while the last one was being saved must not be stopped along with it. */
    private fun stopUnlessStartedAgain() = synchronized(startsLock) {
        if (waitingStarts == 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            // Does nothing if Android has already queued a newer start.
            stopSelf(lastStartId)
        }
    }

    private fun clearCachedSessionState() {
        sessionContext = null
        hydratedTripId = null
        acceptedSamples.clear()
        seqCounter = 0
        incrementalDistanceM = 0.0
        incrementalMovingMs = 0L
        stopAnchor = null
        stopCountedForAnchor = false
        incrementalStopsCount = 0
        stillness.finish()
        runtimeState = TrackingSessionRuntimeState()
        lastNotifUpdateElapsedMs = 0L
    }

    private fun beginLocationUpdates() {
        val fine = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return
        try {
            val client = LocationServices.getFusedLocationProviderClient(this).also { fusedClient = it }
            // No minimum distance: a phone that stays put must still report, or its stop goes unnoticed.
            // StillnessFilter keeps those fixes from being written one by one.
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L).build()
            val cb = object : LocationCallback() {
                override fun onLocationResult(res: LocationResult) {
                    res.locations.forEach { onNewLocation(it) }
                }
            }.also { fusedCallback = it }
            client.requestLocationUpdates(req, cb, Looper.getMainLooper())
        } catch (_: SecurityException) {
            stopSelf()
        } catch (_: Throwable) {
            // Fallback to platform LocationManager
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            platformManager = lm
            val listener = LocationListener { loc -> onNewLocation(loc) }.also { platformListener = it }
            try {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5_000L, 0f, listener, Looper.getMainLooper())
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
            processLocationSample(loc)
        }
    }

    internal suspend fun processLocationSample(loc: Location) = sampleMutex.withLock {
        val db = app.container.db
        val s = db.tripDao().getActiveSession() ?: return@withLock
        if (s.status != "RECORDING" || s.tripId == null) return@withLock
        ensureHydrated(s)

        val elapsedMs = if (loc.elapsedRealtimeNanos > 0L) {
            loc.elapsedRealtimeNanos / 1_000_000L
        } else {
            SystemClock.elapsedRealtime()
        }
        val sample = GpsSample(
            epochMs = if (loc.time > 0) loc.time else System.currentTimeMillis(),
            elapsedMs = elapsedMs,
            lat = loc.latitude,
            lon = loc.longitude,
            accuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
            speedMps = if (loc.hasSpeed()) loc.speed else null,
            altitudeM = if (loc.hasAltitude()) loc.altitude else null,
            segment = s.segmentNo,
        )
        stillness.toRecord(sample).forEach { record(s, it) }
    }

    /** Recording is ending or pausing, so a stop that is under way ends here too. */
    private suspend fun recordEndOfStop(session: TrackingSessionEntity) {
        stillness.finish()?.let { record(session, it) }
    }

    private suspend fun record(s: TrackingSessionEntity, sample: GpsSample) {
        val tripId = s.tripId ?: return
        val db = app.container.db
        val filterCfg = FilterConfig()
        val prevSample = acceptedSamples.lastOrNull()
        var d = TripMath.filterSample(prevSample, sample, filterCfg)
        wrongStart.onDecision(acceptedSamples, d)?.let { trueStart ->
            replaceWrongStart(tripId, trueStart.dropLast(1), filterCfg)
            d = SampleDecision(sample, accepted = true, reason = null)
        }
        val instantSpeedMps = if (d.accepted) accept(sample, filterCfg) else null
        val seq = seqCounter++
        db.tripDao().insertPoints(
            listOf(
                TripPointEntity(
                    tripId = tripId,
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

        val movingAvg = if (incrementalMovingMs > 0L) incrementalDistanceM / (incrementalMovingMs / 1000.0) else null
        val now = System.currentTimeMillis()
        runtimeState = runtimeState.copy(
            distanceM = round(incrementalDistanceM).toLong(),
            currentSpeedMps = if (d.accepted) instantSpeedMps else runtimeState.currentSpeedMps,
            movingAvgSpeedMps = movingAvg,
            maxSpeedMps = listOfNotNull(
                runtimeState.maxSpeedMps,
                if (d.accepted) instantSpeedMps else null,
            ).maxOrNull(),
            movingMs = incrementalMovingMs,
            stopsCount = incrementalStopsCount,
            lastAccuracyM = sample.accuracyM ?: runtimeState.lastAccuracyM,
            acceptedPoints = acceptedSamples.size,
        )
        db.tripDao().updateSession(
            s.copy(
                lastCheckpointMs = now,
                stateJson = LiveTripNotification.encodeRuntimeState(runtimeState),
            )
        )
        notifyLive(sessionStartedMs = s.startedMs, paused = false, force = acceptedSamples.size <= 1)
    }

    /** Adds [sample] to the running totals and returns the speed there, if known. */
    private fun accept(sample: GpsSample, cfg: FilterConfig): Double? {
        var speedMps = sample.speedMps?.toDouble()
        val previous = acceptedSamples.lastOrNull()
        if (previous != null && previous.segment == sample.segment) {
            val dt = sample.elapsedMs - previous.elapsedMs
            if (dt in 1L..cfg.gapMs) {
                val distance = Geo.haversine(GeoPoint(previous.lat, previous.lon), GeoPoint(sample.lat, sample.lon))
                incrementalDistanceM += distance
                val v = distance / (dt / 1000.0)
                if (speedMps == null) speedMps = v
                if (v >= cfg.movingSpeedMps) incrementalMovingMs += dt
            }
        }
        val anchor = stopAnchor
        if (anchor == null ||
            sample.segment != anchor.segment ||
            Geo.haversine(GeoPoint(anchor.lat, anchor.lon), GeoPoint(sample.lat, sample.lon)) > cfg.stopRadiusM
        ) {
            stopAnchor = sample
            stopCountedForAnchor = false
        } else if (!stopCountedForAnchor && (sample.elapsedMs - anchor.elapsedMs) >= cfg.stopMinMs) {
            incrementalStopsCount++
            stopCountedForAnchor = true
        }
        acceptedSamples += sample
        return speedMps
    }

    /** Drops the segment's only accepted sample, which was wrong, and takes [trueStart] instead. */
    private suspend fun replaceWrongStart(tripId: String, trueStart: List<GpsSample>, cfg: FilterConfig) {
        val wrong = acceptedSamples.removeAt(acceptedSamples.lastIndex)
        if (acceptedSamples.isEmpty()) runtimeState = runtimeState.copy(maxSpeedMps = null)
        trueStart.forEach { accept(it, cfg) }
        app.container.db.withTransaction {
            val dao = app.container.db.tripDao()
            dao.reviewPoint(tripId, wrong.segment, wrong.elapsedMs * 1_000_000L, accepted = 0, reason = "WRONG_START")
            trueStart.forEach { dao.reviewPoint(tripId, it.segment, it.elapsedMs * 1_000_000L, accepted = 1, reason = null) }
        }
    }

    private fun hasLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Trip Recording", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private suspend fun notifyLive(sessionStartedMs: Long, paused: Boolean, force: Boolean) {
        val ctx = sessionContext ?: return
        val elapsedNow = SystemClock.elapsedRealtime()
        if (!force && lastNotifUpdateElapsedMs > 0L && (elapsedNow - lastNotifUpdateElapsedMs) < 1_000L) {
            return
        }
        lastNotifUpdateElapsedMs = elapsedNow
        val privacyMode = app.container.prefs.cachedOrNull()?.privacyMode ?: app.container.prefs.current().privacyMode
        val model = LiveTripNotification.buildModel(
            ctx = ctx,
            rt = runtimeState,
            paused = paused,
            nowEpochMs = System.currentTimeMillis(),
            sessionStartedMs = sessionStartedMs,
            privacyMode = privacyMode,
        )
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildLiveNotification(model))
    }

    private fun buildLiveNotification(model: LiveTripNotificationModel): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { data = android.net.Uri.parse("pvl://live-trip") },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stopAction = NotificationCompat.Action(
            R.drawable.ic_notif_stop,
            "Stop",
            PendingIntent.getService(this, 3, Intent(this, TripTrackingService::class.java).setAction(ACTION_STOP), flags),
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_trip)
            .setContentTitle(model.title)
            .setContentText(model.collapsedText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(model.expandedText)
                    .setBigContentTitle(model.title)
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(if (model.privacyMode) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setUsesChronometer(model.usesChronometer)
            .setShowWhen(model.usesChronometer)
            .setWhen(model.chronometerBaseEpochMs)

        if (model.paused) {
            val resumeAction = NotificationCompat.Action(
                R.drawable.ic_notif_play,
                "Resume",
                PendingIntent.getService(this, 1, Intent(this, TripTrackingService::class.java).setAction(ACTION_RESUME), flags),
            )
            val discardAction = NotificationCompat.Action(
                R.drawable.ic_notif_discard,
                "Discard",
                PendingIntent.getService(this, 4, Intent(this, TripTrackingService::class.java).setAction(ACTION_DISCARD), flags),
            )
            builder.addAction(resumeAction).addAction(stopAction).addAction(discardAction)
        } else {
            val pauseAction = NotificationCompat.Action(
                R.drawable.ic_notif_pause,
                "Pause",
                PendingIntent.getService(this, 2, Intent(this, TripTrackingService::class.java).setAction(ACTION_PAUSE), flags),
            )
            builder.addAction(pauseAction).addAction(stopAction)
        }
        return builder.build()
    }

    private fun buildBootstrapNotification(text: String, paused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { data = android.net.Uri.parse("pvl://live-trip") },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val toggleAction = if (paused) {
            NotificationCompat.Action(
                R.drawable.ic_notif_play,
                "Resume",
                PendingIntent.getService(this, 1, Intent(this, TripTrackingService::class.java).setAction(ACTION_RESUME), flags),
            )
        } else {
            NotificationCompat.Action(
                R.drawable.ic_notif_pause,
                "Pause",
                PendingIntent.getService(this, 2, Intent(this, TripTrackingService::class.java).setAction(ACTION_PAUSE), flags),
            )
        }
        val stopAction = NotificationCompat.Action(
            R.drawable.ic_notif_stop,
            "Stop",
            PendingIntent.getService(this, 3, Intent(this, TripTrackingService::class.java).setAction(ACTION_STOP), flags),
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_trip)
            .setContentTitle("MotoLedger")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(toggleAction)
            .addAction(stopAction)
            .build()
    }

    override fun onDestroy() {
        btDisconnectJob?.cancel()
        btDisconnectJob = null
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
        const val ACTION_BT_DISCONNECT_GRACE = "com.personal.vehicleledger.trip.BT_DISCONNECT_GRACE"
        const val ACTION_BT_RECONNECTED = "com.personal.vehicleledger.trip.BT_RECONNECTED"
        const val EXTRA_VEHICLE_ID = "vehicle_id"
        const val EXTRA_TRIGGER = "trigger"
        const val EXTRA_DISCONNECT_POLICY = "disconnect_policy"
        const val EXTRA_GRACE_SECONDS = "grace_seconds"

        fun startIntent(context: Context, vehicleId: String, trigger: String = "MANUAL") =
            Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_VEHICLE_ID, vehicleId)
                putExtra(EXTRA_TRIGGER, trigger)
            }
    }
}
