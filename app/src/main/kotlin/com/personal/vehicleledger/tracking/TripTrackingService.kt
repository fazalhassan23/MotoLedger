package com.personal.vehicleledger.tracking

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.SystemClock
import androidx.core.app.ActivityCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import com.personal.vehicleledger.R
import com.personal.vehicleledger.VehicleLedgerApp
import com.personal.vehicleledger.data.db.TrackingSessionEntity
import com.personal.vehicleledger.data.db.TripEntity
import com.personal.vehicleledger.data.db.TripPointEntity
import com.personal.vehicleledger.data.db.TripStopEntity
import com.personal.vehicleledger.providers.DeviceServices
import com.pvl.domain.FilterConfig
import com.pvl.domain.Geo
import com.pvl.domain.GeoPoint
import com.pvl.domain.GpsSample
import com.pvl.domain.SampleDecision
import com.pvl.domain.StillnessFilter
import com.pvl.domain.TripMath
import com.pvl.domain.WorkRule
import com.pvl.domain.WrongStartDetector
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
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
 * and gets its positions from the build flavor, see [DeviceServices].
 */
class TripTrackingService : LifecycleService() {
    private val app by lazy { application as VehicleLedgerApp }
    private val locationUpdates by lazy { DeviceServices.locationUpdates(this, ::onNewLocation) }
    private val totals = LiveTripTotals()
    private val wrongStart = WrongStartDetector()
    private val stillness = StillnessFilter()
    private val notifications by lazy { TripNotifications(this) }
    private var seqCounter = 0
    private var sessionContext: LiveTripSessionContext? = null
    private var runtimeState = TrackingSessionRuntimeState()
    private var hydratedTripId: String? = null
    private var lastNotifUpdateElapsedMs = 0L
    private var btDisconnectJob: Job? = null
    private val sampleMutex = Mutex()
    private val startsLock = Any()
    private var lastStartId = 0
    private var waitingStarts = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        synchronized(startsLock) {
            lastStartId = startId
            if (intent?.action == ACTION_START && intent.hasExtra(EXTRA_VEHICLE_ID)) waitingStarts++
        }
        notifications.ensureChannel()
        when (intent?.action) {
            ACTION_START -> {
                cancelBluetoothStop()
                val vehicleId = intent.getStringExtra(EXTRA_VEHICLE_ID)
                val trigger = intent.getStringExtra(EXTRA_TRIGGER) ?: "MANUAL"
                if (vehicleId != null) {
                    if (!safeStartForeground("Starting trip…")) {
                        askToTryAgain(StartTripActivity.startIntent(this, trigger, vehicleId))
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    runInOrder { startRecording(vehicleId, trigger) }
                }
            }
            ACTION_PAUSE -> {
                cancelBluetoothStop()
                runInOrder { pauseRecording() }
            }
            ACTION_RESUME -> {
                cancelBluetoothStop()
                if (hydratedTripId == null && !safeStartForeground("Resuming trip…")) {
                    askToTryAgain(StartTripActivity.resumeIntent(this))
                    stopSelf()
                    return START_NOT_STICKY
                }
                runInOrder { resumeRecording() }
            }
            ACTION_BT_RECONNECTED -> cancelBluetoothStop()
            ACTION_BT_DISCONNECT_GRACE -> {
                val policy = intent.getStringExtra(EXTRA_DISCONNECT_POLICY) ?: "STOP"
                val graceSec = intent.getIntExtra(EXTRA_GRACE_SECONDS, 120).coerceAtLeast(0)
                cancelBluetoothStop()
                btDisconnectJob = lifecycleScope.launch(Dispatchers.IO) {
                    if (graceSec > 0) delay(graceSec * 1000L)
                    if (policy == "PAUSE") pauseRecording() else stopAndFinalize(discard = false)
                }
            }
            ACTION_STOP -> {
                cancelBluetoothStop()
                runInOrder { stopAndFinalize(discard = false) }
            }
            ACTION_DISCARD -> {
                cancelBluetoothStop()
                runInOrder { stopAndFinalize(discard = true) }
            }
        }
        return START_NOT_STICKY
    }

    private fun cancelBluetoothStop() {
        btDisconnectJob?.cancel()
        btDisconnectJob = null
    }

    /** Takes its place in the queue for [sampleMutex] at once, so a start right after a stop can't overtake it. */
    private fun runInOrder(command: suspend () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { command() }
    }

    private fun safeStartForeground(statusText: String): Boolean =
        runCatching { startForeground(NOTIF_ID, notifications.starting(statusText)) }.isSuccess

    /** A trip that can't be recorded must not fail unnoticed. */
    private fun askToTryAgain(onTap: Intent) = TripPrompt.show(
        this,
        getString(R.string.trip_not_recording_title),
        getString(R.string.trip_not_recording_text),
        onTap,
    )

    /** Loads what this service needs to know about the trip, when Android restarted the service in the middle of one. */
    private suspend fun ensureHydrated(session: TrackingSessionEntity) {
        val tripId = session.tripId ?: return
        val db = app.container.db
        if (hydratedTripId != tripId) {
            val points = db.tripDao().getPoints(tripId)
            seqCounter = (points.maxOfOrNull { it.seq } ?: -1) + 1
            val samples = points.filter { it.accepted == 1 }.map { it.toGpsSample() }
            runtimeState = LiveTripNotification.parseRuntimeState(session.stateJson) ?: runtimeStateOf(session)
            if (samples.isNotEmpty() && runtimeState.acceptedPoints == 0) {
                val stats = TripMath.stats(samples)
                totals.restore(samples, stats.distanceM, stats.movingMs, stats.stops.size)
                runtimeState = runtimeState.copy(
                    distanceM = round(stats.distanceM).toLong(),
                    movingAvgSpeedMps = stats.movingAvgSpeedMps,
                    maxSpeedMps = stats.maxSpeedMps,
                    movingMs = stats.movingMs,
                    stopsCount = stats.stops.size,
                    lastAccuracyM = samples.last().accuracyM,
                    acceptedPoints = samples.size,
                )
            } else {
                totals.restore(samples, runtimeState.distanceM.toDouble(), runtimeState.movingMs, runtimeState.stopsCount)
            }
            sessionContext = null
        }
        if (sessionContext == null) {
            sessionContext = LiveTripNotification.loadSessionContext(
                db = db,
                vehicleId = session.vehicleId,
                tripId = tripId,
                trigger = session.trigger,
                tripStartLocal = db.tripDao().getById(tripId)?.startLocal,
            )
        }
        hydratedTripId = tripId
    }

    /** For sessions written before the running totals were saved with them. */
    private fun runtimeStateOf(session: TrackingSessionEntity) = TrackingSessionRuntimeState(
        accumulatedActiveMs = if (session.status == "PAUSED") {
            ((session.lastCheckpointMs ?: session.startedMs) - session.startedMs).coerceAtLeast(0L)
        } else {
            0L
        },
        segmentStartedMs = if (session.status == "RECORDING") session.startedMs else null,
    )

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
        val localStart = localIso(now, ZoneId.of(vehicle.timezone))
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
        totals.clear()
        seqCounter = 0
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
        val session = app.container.db.tripDao().getActiveSession()
        val tripId = session?.tripId
        if (session != null && tripId != null) {
            if (discard) discardTrip(session, tripId) else saveTrip(session, tripId)
        }
        clearCachedSessionState()
        stopUnlessStartedAgain()
    }

    private suspend fun discardTrip(session: TrackingSessionEntity, tripId: String) {
        val db = app.container.db
        db.withTransaction {
            db.tripDao().updateSession(session.copy(status = "ENDED", lastCheckpointMs = System.currentTimeMillis()))
            db.tripDao().deleteById(tripId)
        }
    }

    private suspend fun saveTrip(session: TrackingSessionEntity, tripId: String) {
        val db = app.container.db
        recordEndOfStop(session)
        val samples = db.tripDao().getPoints(tripId).filter { it.accepted == 1 }.map { it.toGpsSample() }
        val stats = TripMath.stats(samples)
        val now = System.currentTimeMillis()
        val trip = db.tripDao().getById(tripId) ?: return
        val workCategoryId = workCategoryFor(trip)
        val distanceM = round(stats.distanceM).toLong()
        val startLabel = trip.startLabel ?: samples.firstOrNull()?.let { nearbyStationLabel(it) }
        val endLabel = trip.endLabel ?: samples.lastOrNull()?.let { nearbyStationLabel(it) }

        db.withTransaction {
            db.tripDao().upsert(
                trip.copy(
                    status = "SAVED",
                    endMs = now,
                    endLocal = localIso(now, ZoneId.of(trip.zone)),
                    distanceM = distanceM,
                    activeDurationMs = stats.activeMs,
                    movingDurationMs = stats.movingMs,
                    maxSpeedMps = stats.maxSpeedMps,
                    startLabel = startLabel,
                    endLabel = endLabel,
                    categoryId = workCategoryId ?: trip.categoryId,
                    classificationSource = if (workCategoryId != null) "WORK_RULE" else trip.classificationSource,
                    updatedMs = now,
                )
            )
            db.tripDao().deleteStops(tripId)
            db.tripDao().insertStops(
                stats.stops.map {
                    TripStopEntity(UUID.randomUUID().toString(), tripId, it.startEpochMs, it.endEpochMs, it.lat, it.lon, "DWELL_RADIUS")
                }
            )
            db.tripDao().updateSession(session.copy(status = "ENDED", lastCheckpointMs = now))
        }
        if (distanceM > 0L && app.container.prefs.current().autoOdoOnTrip) {
            app.container.repo.approveTripOdometerProposal(tripId)
        }
    }

    /** The category of the first active work schedule the trip started in. */
    private suspend fun workCategoryFor(trip: TripEntity): String? {
        val start = runCatching { LocalDateTime.parse(trip.startLocal) }.getOrNull() ?: return null
        return app.container.db.tripDao().getWorkSchedules()
            .filter { it.active == 1 && (it.vehicleId == null || it.vehicleId == trip.vehicleId) }
            .firstOrNull { WorkRule(WorkRule.daysOf(it.dayMask), it.startMinute, it.endMinute).isWork(start) }
            ?.categoryId
    }

    private suspend fun nearbyStationLabel(sample: GpsSample): String? {
        val here = GeoPoint(sample.lat, sample.lon)
        return app.container.db.stationDao().getAll()
            .mapNotNull { station ->
                val lat = station.latitude ?: return@mapNotNull null
                val lon = station.longitude ?: return@mapNotNull null
                station.name to Geo.haversine(here, GeoPoint(lat, lon))
            }
            .filter { (_, distanceM) -> distanceM <= STATION_LABEL_RADIUS_M }
            .minByOrNull { (_, distanceM) -> distanceM }
            ?.let { (name, _) -> "Near $name" }
    }

    private fun localIso(epochMs: Long, zone: ZoneId): String =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zone).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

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
        totals.clear()
        seqCounter = 0
        stillness.finish()
        runtimeState = TrackingSessionRuntimeState()
        lastNotifUpdateElapsedMs = 0L
    }

    private fun beginLocationUpdates() {
        if (!isGranted(Manifest.permission.ACCESS_FINE_LOCATION) && !isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)) return
        try {
            locationUpdates.start()
        } catch (_: SecurityException) {
            stopSelf()
        }
    }

    private fun stopLocationUpdates() = locationUpdates.stop()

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
        val prevSample = totals.lastSample
        var d = TripMath.filterSample(prevSample, sample, filterCfg)
        wrongStart.onDecision(totals.samples, d)?.let { trueStart ->
            replaceWrongStart(tripId, trueStart.dropLast(1), filterCfg)
            d = SampleDecision(sample, accepted = true, reason = null)
        }
        val instantSpeedMps = if (d.accepted) totals.add(sample, filterCfg) else null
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

        val now = System.currentTimeMillis()
        runtimeState = runtimeState.copy(
            distanceM = round(totals.distanceM).toLong(),
            currentSpeedMps = if (d.accepted) instantSpeedMps else runtimeState.currentSpeedMps,
            movingAvgSpeedMps = totals.movingAvgSpeedMps,
            maxSpeedMps = listOfNotNull(
                runtimeState.maxSpeedMps,
                if (d.accepted) instantSpeedMps else null,
            ).maxOrNull(),
            movingMs = totals.movingMs,
            stopsCount = totals.stops,
            lastAccuracyM = sample.accuracyM ?: runtimeState.lastAccuracyM,
            acceptedPoints = totals.samples.size,
        )
        db.tripDao().updateSession(
            s.copy(
                lastCheckpointMs = now,
                stateJson = LiveTripNotification.encodeRuntimeState(runtimeState),
            )
        )
        notifyLive(sessionStartedMs = s.startedMs, paused = false, force = totals.samples.size <= 1)
    }

    /** Drops the segment's only accepted sample, which was wrong, and takes [trueStart] instead. */
    private suspend fun replaceWrongStart(tripId: String, trueStart: List<GpsSample>, cfg: FilterConfig) {
        val wrong = totals.removeLastSample()
        if (totals.samples.isEmpty()) runtimeState = runtimeState.copy(maxSpeedMps = null)
        trueStart.forEach { totals.add(it, cfg) }
        app.container.db.withTransaction {
            val dao = app.container.db.tripDao()
            dao.reviewPoint(tripId, wrong.segment, wrong.elapsedMs * 1_000_000L, accepted = 0, reason = "WRONG_START")
            trueStart.forEach { dao.reviewPoint(tripId, it.segment, it.elapsedMs * 1_000_000L, accepted = 1, reason = null) }
        }
    }

    private fun hasLocationPermission(): Boolean = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun isGranted(permission: String) =
        ActivityCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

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
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notifications.live(model))
    }

    override fun onDestroy() {
        cancelBluetoothStop()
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
        private const val STATION_LABEL_RADIUS_M = 250.0

        fun startIntent(context: Context, vehicleId: String, trigger: String = "MANUAL") =
            Intent(context, TripTrackingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_VEHICLE_ID, vehicleId)
                putExtra(EXTRA_TRIGGER, trigger)
            }
    }
}
