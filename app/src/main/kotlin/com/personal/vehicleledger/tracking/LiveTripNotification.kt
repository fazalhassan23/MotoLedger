package com.personal.vehicleledger.tracking

import com.personal.vehicleledger.data.db.VehicleLedgerDatabase
import com.personal.vehicleledger.ui.components.formatDistance
import com.pvl.domain.DistanceUnit
import com.pvl.domain.DomainResult
import com.pvl.domain.Economy
import com.pvl.domain.EconomyUnit
import com.pvl.domain.MC
import com.pvl.domain.OdoPoint
import com.pvl.domain.Odometer
import com.pvl.domain.PriceMath
import com.pvl.domain.QuantityUnit
import com.pvl.domain.TripCalculator
import com.pvl.domain.WorkRule
import com.pvl.domain.convertQuantity
import com.pvl.domain.plain
import com.pvl.domain.toDecimalOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import kotlin.math.roundToInt

/**
 * Runtime GPS telemetry persisted into the existing `tracking_session.state_json` column
 * so live notification stats and active-session UI survive pause/resume and service restarts
 * with zero Room schema changes.
 */
@Serializable
data class TrackingSessionRuntimeState(
    val accumulatedActiveMs: Long = 0L,
    val segmentStartedMs: Long? = null,
    val distanceM: Long = 0L,
    val currentSpeedMps: Double? = null,
    val movingAvgSpeedMps: Double? = null,
    val maxSpeedMps: Double? = null,
    val movingMs: Long = 0L,
    val stopsCount: Int = 0,
    val lastAccuracyM: Float? = null,
    val acceptedPoints: Int = 0,
) {
    fun activeElapsedMs(nowMs: Long, fallbackStartedMs: Long, paused: Boolean): Long =
        if (paused) {
            if (accumulatedActiveMs > 0L || segmentStartedMs == null) {
                accumulatedActiveMs.coerceAtLeast(0L)
            } else {
                (nowMs - fallbackStartedMs).coerceAtLeast(0L)
            }
        } else {
            (accumulatedActiveMs + (nowMs - (segmentStartedMs ?: fallbackStartedMs)).coerceAtLeast(0L))
                .coerceAtLeast(0L)
        }
}

internal data class LiveTripSessionContext(
    val tripId: String,
    val vehicleId: String,
    val vehicleName: String,
    val currency: String,
    val distanceUnit: DistanceUnit,
    val canonicalQuantityUnit: QuantityUnit,
    val displayQuantityUnit: QuantityUnit,
    val economyUnit: EconomyUnit,
    val weightedEconomy: BigDecimal?,
    val latestPricePerCanonical: BigDecimal?,
    val baseOdoM: Long?,
    val matchedCategoryName: String?,
    val trigger: String,
)

internal data class LiveTripEstimates(
    val fuelDisplayQuantity: BigDecimal?,
    val fuelText: String?,
    val cost: BigDecimal?,
    val costText: String?,
    val projectedOdoM: Long?,
    val projectedOdoText: String?,
)

internal data class LiveTripNotificationModel(
    val title: String,
    val collapsedText: String,
    val expandedText: String,
    val paused: Boolean,
    val usesChronometer: Boolean,
    val chronometerBaseEpochMs: Long,
    val privacyMode: Boolean,
)

internal object LiveTripNotification {
    private val json = Json { ignoreUnknownKeys = true }
    private val MPS_TO_KMH = BigDecimal("3.6")
    private val KM_PER_MILE = BigDecimal("1.609344")
    private val THOUSAND = BigDecimal(1000)

    fun encodeRuntimeState(state: TrackingSessionRuntimeState): String = json.encodeToString(state)

    fun parseRuntimeState(raw: String?): TrackingSessionRuntimeState? =
        raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString<TrackingSessionRuntimeState>(it) }.getOrNull()
        }

    suspend fun loadSessionContext(
        db: VehicleLedgerDatabase,
        vehicleId: String,
        tripId: String,
        trigger: String,
        tripStartLocal: String?,
    ): LiveTripSessionContext? {
        val vehicle = db.vehicleDao().getById(vehicleId) ?: return null
        val tanks = db.vehicleDao().getTanks(vehicleId)
        val tank = tanks.firstOrNull { it.active == 1 } ?: tanks.firstOrNull()

        val distanceUnit = runCatching { DistanceUnit.valueOf(vehicle.distanceUnit) }.getOrDefault(DistanceUnit.KM)
        val canonicalQuantityUnit = tank?.canonicalUnit
            ?.let { runCatching { QuantityUnit.valueOf(it) }.getOrNull() }
            ?: QuantityUnit.L
        val displayQuantityUnit = tank?.displayUnit
            ?.let { runCatching { QuantityUnit.valueOf(it) }.getOrNull() }
            ?.takeIf { it.dimension == canonicalQuantityUnit.dimension }
            ?: canonicalQuantityUnit
        val economyUnit = tank?.economyUnit
            ?.let { runCatching { EconomyUnit.valueOf(it) }.getOrNull() }
            ?.takeIf { it.dimension == canonicalQuantityUnit.dimension }
            ?: EconomyUnit.defaultFor(canonicalQuantityUnit.dimension)

        val allSegments = db.fuelDao().getSegments(vehicleId)
            .filter { tank != null && it.tankId == tank.id && it.consumedDecimal != null && it.distanceM > 0L }
        val measuredSegments = allSegments.filter { it.quality == "MEASURED" }
        val usableSegments = if (measuredSegments.isNotEmpty()) {
            measuredSegments
        } else {
            allSegments.filter { it.quality == "MEASURED" || it.quality == "ESTIMATED" }
        }
        val totalDistM = usableSegments.sumOf { it.distanceM }
        val totalConsumed = usableSegments.fold(BigDecimal.ZERO) { acc, seg ->
            acc.add(seg.consumedDecimal?.toDecimalOrNull() ?: BigDecimal.ZERO, MC)
        }
        val weightedEconomy = Economy.compute(totalDistM, totalConsumed, economyUnit)

        val latestPricePerCanonical = db.fuelDao().getByVehicle(vehicleId)
            .asSequence()
            .filter { f ->
                (tank == null || f.tankId == tank.id) && f.currency == vehicle.currency
            }
            .mapNotNull { f ->
                val effective = PriceMath.effectiveUnitPrice(
                    f.paidDecimal?.toDecimalOrNull(),
                    f.quantityDecimal.toDecimalOrNull(),
                )
                (effective ?: f.unitPriceDecimal?.toDecimalOrNull())?.takeIf { it.signum() > 0 }
            }
            .firstOrNull()

        val validObs = db.odometerDao().getValidObservations(vehicleId).map {
            OdoPoint(it.id, it.localDatetime, it.sourceOrdinal, it.logicalM)
        }
        val baseOdoM = Odometer.latest(validObs)?.logicalM

        val startDt = tripStartLocal?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        val matchedCategoryName = if (startDt != null) {
            val matchedCatId = db.tripDao().getWorkSchedules()
                .filter { it.active == 1 && (it.vehicleId == null || it.vehicleId == vehicleId) }
                .firstOrNull { ws ->
                    WorkRule(WorkRule.daysOf(ws.dayMask), ws.startMinute, ws.endMinute).isWork(startDt)
                }?.categoryId
            matchedCatId?.let { catId ->
                db.tripDao().getCategories().firstOrNull { it.id == catId }?.name
            }
        } else {
            null
        }

        return LiveTripSessionContext(
            tripId = tripId,
            vehicleId = vehicleId,
            vehicleName = vehicle.name,
            currency = vehicle.currency,
            distanceUnit = distanceUnit,
            canonicalQuantityUnit = canonicalQuantityUnit,
            displayQuantityUnit = displayQuantityUnit,
            economyUnit = economyUnit,
            weightedEconomy = weightedEconomy,
            latestPricePerCanonical = latestPricePerCanonical,
            baseOdoM = baseOdoM,
            matchedCategoryName = matchedCategoryName,
            trigger = trigger,
        )
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatSpeed(mps: Double, unit: DistanceUnit): String {
        val safeMps = if (mps.isFinite() && mps >= 0.0) BigDecimal.valueOf(mps) else BigDecimal.ZERO
        val converted = when (unit) {
            DistanceUnit.KM -> safeMps.multiply(MPS_TO_KMH, MC)
            DistanceUnit.MI -> safeMps.multiply(MPS_TO_KMH, MC).divide(KM_PER_MILE, MC)
        }
        val rounded = converted.setScale(0, RoundingMode.HALF_EVEN).plain()
        val unitLabel = if (unit == DistanceUnit.MI) "mph" else "km/h"
        return "$rounded $unitLabel"
    }

    fun computeEstimates(
        ctx: LiveTripSessionContext,
        distanceM: Long,
        privacyMode: Boolean,
    ): LiveTripEstimates {
        val est = if (distanceM > 0L && ctx.weightedEconomy != null) {
            val distKm = BigDecimal(distanceM).divide(THOUSAND, MC)
            (TripCalculator.required(distKm, ctx.weightedEconomy, ctx.economyUnit, ctx.latestPricePerCanonical) as? DomainResult.Ok)?.value
        } else {
            null
        }
        val fuelDisplayQty = est?.let {
            (convertQuantity(it.quantity, ctx.canonicalQuantityUnit, ctx.displayQuantityUnit) as? DomainResult.Ok)?.value
        }
        val fuelText = fuelDisplayQty?.let { qty ->
            "~${qty.setScale(2, RoundingMode.HALF_EVEN).plain()} ${ctx.displayQuantityUnit.label}"
        }
        val costText = est?.cost?.let { cost ->
            if (privacyMode) {
                "••• ${ctx.currency}"
            } else {
                val scale = PriceMath.fractionDigits(ctx.currency).coerceAtMost(2)
                "~${cost.setScale(scale, RoundingMode.HALF_EVEN).plain()} ${ctx.currency}"
            }
        }
        val projectedOdoM = when {
            ctx.baseOdoM != null && distanceM > 0L -> ctx.baseOdoM + distanceM
            else -> ctx.baseOdoM
        }
        val projectedOdoText = if (ctx.baseOdoM != null && distanceM > 0L) {
            "Est. Odo: ${formatDistance(ctx.baseOdoM + distanceM, ctx.distanceUnit)}"
        } else {
            null
        }
        return LiveTripEstimates(
            fuelDisplayQuantity = fuelDisplayQty,
            fuelText = fuelText,
            cost = est?.cost,
            costText = costText,
            projectedOdoM = projectedOdoM,
            projectedOdoText = projectedOdoText,
        )
    }

    fun buildModel(
        ctx: LiveTripSessionContext,
        rt: TrackingSessionRuntimeState,
        paused: Boolean,
        nowEpochMs: Long,
        sessionStartedMs: Long,
        privacyMode: Boolean,
    ): LiveTripNotificationModel {
        val activeMs = rt.activeElapsedMs(nowEpochMs, sessionStartedMs, paused)
        val triggerSuffix = if (!ctx.trigger.equals("MANUAL", ignoreCase = true)) {
            " (${ctx.trigger.lowercase().replaceFirstChar { it.uppercase() }})"
        } else {
            ""
        }
        val statusLabel = if (paused) "Paused" else "Recording"
        val title = "${ctx.vehicleName} • $statusLabel$triggerSuffix"

        val estimates = computeEstimates(ctx, rt.distanceM, privacyMode)
        val fuelText = estimates.fuelText
        val costText = estimates.costText
        val odoText = estimates.projectedOdoText

        val waitingForGps = !paused && rt.acceptedPoints == 0
        val collapsedText = if (waitingForGps) {
            val accPart = rt.lastAccuracyM?.let { " (±${it.roundToInt()} m)" } ?: ""
            "Waiting for GPS lock…$accPart"
        } else {
            listOfNotNull(
                formatDistance(rt.distanceM, ctx.distanceUnit),
                if (paused) formatDuration(activeMs) else rt.currentSpeedMps?.let { formatSpeed(it, ctx.distanceUnit) },
                costText ?: fuelText,
            ).joinToString(" • ")
        }

        val expandedLines = if (waitingForGps) {
            val tagLine = listOfNotNull(
                ctx.matchedCategoryName,
                ctx.baseOdoM?.let { "Odo: ${formatDistance(it, ctx.distanceUnit)}" },
            ).joinToString(" • ")
            listOfNotNull(collapsedText, tagLine.ifEmpty { null })
        } else {
            val line1 = listOfNotNull(
                formatDistance(rt.distanceM, ctx.distanceUnit),
                if (paused) "Elapsed ${formatDuration(activeMs)}" else rt.currentSpeedMps?.let { formatSpeed(it, ctx.distanceUnit) },
                rt.movingAvgSpeedMps?.let { "Avg ${formatSpeed(it, ctx.distanceUnit)}" },
                rt.maxSpeedMps?.let { "Max ${formatSpeed(it, ctx.distanceUnit)}" },
            ).joinToString(" • ")

            val line2 = listOfNotNull(fuelText, costText, odoText).joinToString(" • ")

            val line3 = listOfNotNull(
                if (rt.movingMs > 0L) "Moving ${formatDuration(rt.movingMs)}" else null,
                if (rt.stopsCount > 0) "${rt.stopsCount} stop(s)" else null,
                rt.lastAccuracyM?.let { "GPS ±${it.roundToInt()} m" },
                ctx.matchedCategoryName,
            ).joinToString(" • ")

            listOfNotNull(
                line1.ifEmpty { null },
                line2.ifEmpty { null },
                line3.ifEmpty { null },
            )
        }

        val chronometerBase = (nowEpochMs - activeMs).coerceAtLeast(0L)
        return LiveTripNotificationModel(
            title = title,
            collapsedText = collapsedText,
            expandedText = expandedLines.joinToString("\n"),
            paused = paused,
            usesChronometer = !paused,
            chronometerBaseEpochMs = chronometerBase,
            privacyMode = privacyMode,
        )
    }
}
