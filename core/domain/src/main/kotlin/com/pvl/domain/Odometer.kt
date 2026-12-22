package com.pvl.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** A reading on the vehicle's chronological odometer stream. */
data class OdoPoint(val id: String, val localDateTime: String, val ordinal: Int, val logicalM: Long)

/** A reset/replacement: readings at or after [startLocal] get [offsetM] added to raw metres. */
data class OdoSegmentDef(val id: String, val startLocal: String, val offsetM: Long)

object Odometer {
    fun logical(rawM: Long, localDateTime: String, segments: List<OdoSegmentDef>): Long {
        val seg = segments.filter { it.startLocal <= localDateTime }.maxByOrNull { it.startLocal }
        return rawM + (seg?.offsetM ?: 0)
    }

    sealed interface Check {
        data object Ok : Check
        data class LowerThanPrevious(val previous: OdoPoint) : Check
        data class HigherThanNext(val next: OdoPoint) : Check
    }

    data class JumpWarning(
        val previous: OdoPoint,
        val deltaM: Long,
        val maxPlausibleM: Long,
    )

    /**
     * FR-03 AC1: a reading must not be lower than the latest earlier reading nor higher than the
     * next later one. Equal readings are allowed (zero distance). [excludeId] skips the entry being edited.
     */
    fun check(stream: List<OdoPoint>, localDateTime: String, ordinal: Int, logicalM: Long, excludeId: String? = null): Check {
        val others = stream.filter { it.id != excludeId }
        val key = localDateTime to ordinal
        val prev = others.filter { (it.localDateTime to it.ordinal).cmp(key) <= 0 }.maxWithOrNull(compareBy({ it.localDateTime }, { it.ordinal }))
        val next = others.filter { (it.localDateTime to it.ordinal).cmp(key) > 0 }.minWithOrNull(compareBy({ it.localDateTime }, { it.ordinal }))
        if (prev != null && logicalM < prev.logicalM) return Check.LowerThanPrevious(prev)
        if (next != null && logicalM > next.logicalM) return Check.HigherThanNext(next)
        return Check.Ok
    }

    /**
     * Flags implausibly large forward odometer jumps so the UI can ask the user to confirm.
     * Rule: allows up to max(2,500 km, 2,000 km * elapsedDays) between consecutive readings.
     * Never blocks when the user explicitly confirms.
     */
    fun checkJump(
        stream: List<OdoPoint>,
        localDateTime: String,
        ordinal: Int,
        logicalM: Long,
        excludeId: String? = null,
    ): JumpWarning? {
        val others = stream.filter { it.id != excludeId }
        val key = localDateTime to ordinal
        val prev = others.filter { (it.localDateTime to it.ordinal).cmp(key) <= 0 }
            .maxWithOrNull(compareBy({ it.localDateTime }, { it.ordinal }))
            ?: return null
        val deltaM = logicalM - prev.logicalM
        if (deltaM <= 0L) return null
        val prevDate = runCatching { LocalDateTime.parse(prev.localDateTime).toLocalDate() }.getOrNull()
        val curDate = runCatching { LocalDateTime.parse(localDateTime).toLocalDate() }.getOrNull()
        val elapsedDays = if (prevDate != null && curDate != null) {
            maxOf(1L, ChronoUnit.DAYS.between(prevDate, curDate))
        } else 1L
        val maxPlausibleM = maxOf(2_500_000L, elapsedDays * 2_000_000L)
        return if (deltaM > maxPlausibleM) JumpWarning(prev, deltaM, maxPlausibleM) else null
    }

    private fun Pair<String, Int>.cmp(o: Pair<String, Int>): Int = compareValuesBy(this, o, { it.first }, { it.second })

    /** FR-03 AC2: latest timestamped valid reading, not the maximum raw value. */
    fun latest(stream: List<OdoPoint>): OdoPoint? = stream.maxWithOrNull(compareBy({ it.localDateTime }, { it.ordinal }))
}

enum class ReminderSeverity { NONE, UPCOMING, URGENT, DUE }

data class ReminderSpec(
    val dueDate: LocalDate?,
    val dueOdoM: Long?,
    val warningDays: Int,
    val warningDistanceM: Long,
    val anchorDate: LocalDate?,
    val anchorOdoM: Long?,
    val repeatMonths: Int?,
    val repeatDistanceM: Long?,
)

data class ReminderState(
    val severity: ReminderSeverity,
    val dateSeverity: ReminderSeverity?,
    val odoSeverity: ReminderSeverity?,
    val daysRemaining: Long?,
    val distanceRemainingM: Long?,
    val progress: Double?,
)

/** ALG-04 reminders and recurrence. */
object Reminders {
    fun evaluate(spec: ReminderSpec, today: LocalDate, currentOdoM: Long?): ReminderState {
        val dateSev = spec.dueDate?.let { t ->
            when {
                !today.isBefore(t) -> ReminderSeverity.DUE
                !today.isBefore(t.minusDays(spec.warningDays.toLong())) -> ReminderSeverity.URGENT
                else -> ReminderSeverity.UPCOMING
            }
        }
        val odoSev = if (spec.dueOdoM != null && currentOdoM != null) when {
            currentOdoM >= spec.dueOdoM -> ReminderSeverity.DUE
            currentOdoM >= spec.dueOdoM - spec.warningDistanceM -> ReminderSeverity.URGENT
            else -> ReminderSeverity.UPCOMING
        } else null
        val severity = listOfNotNull(dateSev, odoSev).maxByOrNull { it.ordinal } ?: ReminderSeverity.NONE
        val days = spec.dueDate?.let { ChronoUnit.DAYS.between(today, it) }
        val dist = if (spec.dueOdoM != null && currentOdoM != null) spec.dueOdoM - currentOdoM else null
        val pDate = if (spec.dueDate != null && spec.anchorDate != null && spec.dueDate.isAfter(spec.anchorDate))
            ChronoUnit.DAYS.between(spec.anchorDate, today).toDouble() / ChronoUnit.DAYS.between(spec.anchorDate, spec.dueDate) else null
        val pOdo = if (spec.dueOdoM != null && spec.anchorOdoM != null && currentOdoM != null && spec.dueOdoM > spec.anchorOdoM)
            (currentOdoM - spec.anchorOdoM).toDouble() / (spec.dueOdoM - spec.anchorOdoM) else null
        val progress = listOfNotNull(pDate, pOdo).maxOrNull()?.coerceIn(0.0, 1.0)
        return ReminderState(severity, dateSev, odoSev, days, dist, progress)
    }

    data class NextSchedule(val dueDate: LocalDate?, val dueOdoM: Long?, val anchorDate: LocalDate, val anchorOdoM: Long?)

    /** Repeat from the actual completion date/odometer; null when the reminder does not repeat. */
    fun next(spec: ReminderSpec, completedOn: LocalDate, completedOdoM: Long?): NextSchedule? {
        if (spec.repeatMonths == null && spec.repeatDistanceM == null) return null
        val date = spec.repeatMonths?.let { completedOn.plusMonths(it.toLong()) }
        val odo = if (spec.repeatDistanceM != null && completedOdoM != null) completedOdoM + spec.repeatDistanceM else null
        return NextSchedule(date, odo, completedOn, completedOdoM)
    }
}

object Recurrence {
    /**
     * Monthly recurrence preserving the anchor day: Jan 31 -> Feb 28/29 -> Mar 31.
     * Occurrence n is always computed from the anchor, never from the previous clamped date.
     */
    fun occurrence(anchor: LocalDate, intervalMonths: Int?, intervalDays: Int?, n: Int): LocalDate = when {
        intervalMonths != null && intervalMonths > 0 -> anchor.plusMonths(intervalMonths.toLong() * n) // plusMonths clamps to month end
        intervalDays != null && intervalDays > 0 -> anchor.plusDays(intervalDays.toLong() * n)
        else -> anchor
    }

    /** First occurrence strictly after [after], computed from [anchor]. Returns null if non-repeating. */
    fun nextAfter(anchor: LocalDate, intervalMonths: Int?, intervalDays: Int?, after: LocalDate): LocalDate? {
        val m = intervalMonths?.takeIf { it > 0 }
        val d = intervalDays?.takeIf { it > 0 }
        if (m == null && d == null) return null
        var n = when {
            !after.isAfter(anchor) -> 0
            m != null -> maxOf(0L, ChronoUnit.MONTHS.between(anchor, after) / m - 1).toInt()
            else -> maxOf(0L, ChronoUnit.DAYS.between(anchor, after) / d!!).toInt()
        }
        var steps = 0
        while (steps < 10_000) {
            val candidate = occurrence(anchor, m, d, n)
            if (candidate.isAfter(after)) return candidate
            n++
            steps++
        }
        return null
    }

    /** First occurrence on or after [onOrAfter], computed from [anchor]. */
    fun nextOnOrAfter(anchor: LocalDate, intervalMonths: Int?, intervalDays: Int?, onOrAfter: LocalDate): LocalDate? {
        if (!anchor.isBefore(onOrAfter)) return anchor
        return nextAfter(anchor, intervalMonths, intervalDays, onOrAfter.minusDays(1))
    }

    /** Occurrences in [from, to] inclusive; bounded to [limit] to avoid unbounded catch-up. */
    fun occurrencesBetween(anchor: LocalDate, intervalMonths: Int?, intervalDays: Int?, from: LocalDate, to: LocalDate, limit: Int = 120): List<LocalDate> {
        if ((intervalMonths ?: 0) <= 0 && (intervalDays ?: 0) <= 0) return if (!anchor.isBefore(from) && !anchor.isAfter(to)) listOf(anchor) else emptyList()
        val out = mutableListOf<LocalDate>()
        var n = 0
        while (out.size < limit && n < 10_000) {
            val d = occurrence(anchor, intervalMonths, intervalDays, n)
            if (d.isAfter(to)) break
            if (!d.isBefore(from)) out += d
            n++
        }
        return out
    }

    /** Idempotency key for posting an occurrence. */
    fun key(templateId: String, occurrence: LocalDate) = "$templateId|$occurrence"
}
