package com.personal.vehicleledger.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import com.pvl.domain.DistanceUnit
import com.pvl.domain.QuantityUnit
import com.pvl.domain.plain
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** The language chosen in Settings, which can differ from the device locale. */
@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** Rounds to [maxDecimals] and adds thousands separators. Trailing zeros are dropped. */
fun formatNumber(value: BigDecimal, maxDecimals: Int = 2): String =
    groupedFormat("#,##0" + if (maxDecimals > 0) "." + "#".repeat(maxDecimals) else "").format(value)

fun formatMoney(amount: BigDecimal?, currency: String, privacyMode: Boolean = false): String {
    if (privacyMode) return "••• $currency"
    if (amount == null) return "Unknown"
    val rounded = amount.setScale(2, RoundingMode.HALF_EVEN)
    // Whole amounts stay short; anything with a fraction shows both decimals (612.50, not 612.5).
    val pattern = if (rounded.stripTrailingZeros().scale() > 0) "#,##0.00" else "#,##0"
    return "${groupedFormat(pattern).format(rounded)} $currency"
}

fun formatMoney(amount: String?, currency: String, privacyMode: Boolean = false): String =
    formatMoney(amount?.let(::BigDecimal), currency, privacyMode)

fun formatDistance(metres: Long, unit: DistanceUnit): String =
    "${formatNumber(unit.fromMetres(metres), maxDecimals = 1)} ${unit.label}"

/** Distance without thousands separators, for CSV and PDF exports. */
fun formatDistancePlain(metres: Long, unit: DistanceUnit): String =
    "${unit.fromMetres(metres).setScale(1, RoundingMode.HALF_EVEN).plain()} ${unit.label}"

/** "22 Dec", or "22 Dec 2025" outside the current year. Unparseable input is returned as is. */
fun formatDay(iso: String, locale: Locale, today: LocalDate = LocalDate.now()): String {
    val date = runCatching { LocalDate.parse(iso.take(ISO_DATE_LENGTH)) }.getOrNull() ?: return iso
    return date.format(dateFormatter(dayPattern(date.year, today), locale))
}

/** "22 Dec, 09:12", with the year added outside the current year. */
fun formatDayTime(iso: String, locale: Locale, today: LocalDate = LocalDate.now()): String {
    val dateTime = runCatching { LocalDateTime.parse(iso) }.getOrNull() ?: return formatDay(iso, locale, today)
    return dateTime.format(dateFormatter("${dayPattern(dateTime.year, today)}, HH:mm", locale))
}

/** A stored UTC instant as local "22 Dec, 09:12". */
fun formatInstant(iso: String, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
    runCatching { formatDayTime(LocalDateTime.ofInstant(Instant.parse(iso), zone).toString(), locale) }.getOrDefault(iso)

fun formatMonth(month: YearMonth, locale: Locale): String =
    month.format(dateFormatter("MMM yyyy", locale))

/** Turns a stored code such as "PETROL" or "NOT_SET" into "Petrol" or "Not set". */
fun humanizeCode(raw: String): String =
    raw.lowercase(Locale.ROOT).replace('_', ' ').replaceFirstChar { it.uppercase(Locale.ROOT) }

/** Fuel and energy names keep their acronyms: "CNG", but "Petrol". */
fun humanizeFuel(raw: String): String = if (raw.length <= MAX_ACRONYM_LENGTH) raw else humanizeCode(raw)

/** An amount as typed, with a readable unit: "10 US gal", not "10 US_GAL". */
fun formatQuantity(quantity: String, unitCode: String): String =
    "$quantity ${runCatching { QuantityUnit.valueOf(unitCode).label }.getOrDefault(unitCode)}"

private const val ISO_DATE_LENGTH = 10
private const val MAX_ACRONYM_LENGTH = 3

private fun dayPattern(year: Int, today: LocalDate) = if (year == today.year) "d MMM" else "d MMM yyyy"

// Formatters are slow to create, and lists format several values per row. There are only a handful of patterns.
private val dateFormatters = ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

private fun dateFormatter(pattern: String, locale: Locale): DateTimeFormatter =
    dateFormatters.getOrPut(pattern to locale) { DateTimeFormatter.ofPattern(pattern, locale) }

// DecimalFormat is not thread-safe, so each thread keeps its own.
private val groupedFormats = object : ThreadLocal<HashMap<String, DecimalFormat>>() {
    override fun initialValue() = HashMap<String, DecimalFormat>()
}

private fun groupedFormat(pattern: String): DecimalFormat =
    groupedFormats.get()!!.getOrPut(pattern) {
        DecimalFormat(pattern, DecimalFormatSymbols(Locale.ROOT)).apply { roundingMode = RoundingMode.HALF_EVEN }
    }
