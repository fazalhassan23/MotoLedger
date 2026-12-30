package com.pvl.domain.importer

import com.pvl.domain.Dimension
import com.pvl.domain.FuelFamily
import com.pvl.domain.QuantityUnit
import com.pvl.domain.fuelio.DateOrder
import com.pvl.domain.fuelio.TimePrecision
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/** Decimal mark used by a file. A cell such as "1,234" can only be read once this is known. */
enum class NumberStyle { DOT, COMMA }

/** Value parsing shared by the importers. Unreadable input returns null and is reported by the caller. */
object ImportValues {
    private val unicodeEscape = Regex("%u([0-9A-Fa-f]{4})")
    private val numberNoise = Regex("[^0-9.,+-]")
    private val grouped = Regex("^[+-]?\\d{1,3}(,\\d{2,3})*,\\d{3}(\\.\\d+)?$")
    private val groupedByDot = Regex("^[+-]?\\d{1,3}(\\.\\d{3})+(,\\d+)?$")
    private val surelyCommaDecimal = Regex("^[+-]?(\\d*,(\\d{1,2}|\\d{4,})|0,\\d+|\\d{4,},\\d+|\\d{1,3}(\\.\\d{3})+,\\d+)$")
    private val surelyDotDecimal = Regex("^[+-]?(\\d*\\.(\\d{1,2}|\\d{4,})|0\\.\\d+|\\d{4,}\\.\\d+|\\d{1,3}(,\\d{2,3})*,\\d{3}\\.\\d+)$")
    private val isoDate = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(.*)$")
    private val numericDate = Regex("^(\\d{1,2})([-/.])(\\d{1,2})\\2(\\d{4}|\\d{2})(\\D.*)?$")
    private val dayNamedMonth = Regex("^(\\d{1,2})[ -]([A-Za-z]{3,9})\\.?,?[ -](\\d{4}|\\d{2})(\\D.*)?$")
    private val namedMonthDay = Regex("^([A-Za-z]{3,9})\\.? (\\d{1,2}),? (\\d{4})(\\D.*)?$")
    private val timeOfDay = Regex("^(\\d{1,2}):(\\d{2})(?::(\\d{2})(?:\\.\\d+)?)? ?([AaPp])?\\.?[Mm]?\\.?(?: ?(?:Z|UTC|[+-]\\d{2}:?\\d{2}))?$")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** UTF-8 or UTF-16 by content, otherwise Windows-1252, which older exports still use. */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            if (a == 0xFF && b == 0xFE || a == 0xFE && b == 0xFF) return bytes.toString(Charsets.UTF_16)
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            bytes.toString(Charset.forName("windows-1252"))
        }
    }

    /** Trimmed text, or null for blanks and the literal "null". Decodes the %uXXXX escapes of Drivvo's web export. */
    fun text(raw: String?): String? {
        val t = raw?.trim()?.replace(unicodeEscape) { it.groupValues[1].toInt(16).toChar().toString() } ?: return null
        return t.takeUnless { it.isEmpty() || it.equals("null", ignoreCase = true) }
    }

    /** Lower case without accents, quotes or repeated spaces, for comparing headers and names. */
    fun fold(raw: String): String =
        Normalizer.normalize(raw.lowercase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").replace("\"", "").replace(Regex("\\s+"), " ").trim()

    private fun numeric(raw: String?): String? =
        raw?.replace(numberNoise, "")?.trimEnd('.', ',')?.takeIf { s -> s.any { it.isDigit() } }

    /**
     * Finds the decimal mark from cells that can be read only one way ("45,5", "1,234.50").
     * [commaHint] settles files where every cell is ambiguous.
     */
    fun detectStyle(cells: Sequence<String?>, commaHint: Boolean): NumberStyle {
        var comma = 0
        var dot = 0
        var ambiguousComma = 0
        cells.mapNotNull(::numeric).forEach {
            when {
                surelyCommaDecimal.matches(it) -> comma++
                surelyDotDecimal.matches(it) -> dot++
                ',' in it -> ambiguousComma++
            }
        }
        return when {
            comma != dot -> if (comma > dot) NumberStyle.COMMA else NumberStyle.DOT
            commaHint && ambiguousComma > 0 -> NumberStyle.COMMA
            else -> NumberStyle.DOT
        }
    }

    /** Reads "1,234.50", "1.234,50", "$1.274" or "-$311.67". Null when blank or not a number. */
    fun number(raw: String?, style: NumberStyle): BigDecimal? {
        val s = numeric(raw) ?: return null
        val plain = when {
            surelyCommaDecimal.matches(s) -> s.replace(".", "").replace(',', '.')
            surelyDotDecimal.matches(s) -> s.replace(",", "")
            style == NumberStyle.COMMA && groupedByDot.matches(s) -> s.replace(".", "").replace(',', '.')
            style == NumberStyle.COMMA -> s.replace(',', '.')
            grouped.matches(s) -> s.replace(",", "")
            else -> s
        }
        return plain.toBigDecimalOrNull()
    }

    data class OrderGuess(val order: DateOrder, val certain: Boolean)

    /** Finds whether the day or the month comes first, using every date in the file. */
    fun detectDateOrder(cells: Sequence<String?>): OrderGuess {
        var day = 0
        var month = 0
        var open = 0
        cells.mapNotNull(::text).forEach { t ->
            val m = numericDate.find(t) ?: return@forEach
            val first = m.groupValues[1].toInt()
            val second = m.groupValues[3].toInt()
            when {
                m.groupValues[2] == "." -> day++
                first > 12 && second <= 12 -> day++
                second > 12 && first <= 12 -> month++
                first != second -> open++
            }
        }
        val order = if (month > day) DateOrder.MONTH_FIRST else DateOrder.DAY_FIRST
        return OrderGuess(order, certain = open == 0 || day != month)
    }

    fun dateTime(raw: String?, order: DateOrder): Pair<LocalDateTime, TimePrecision>? {
        val t = text(raw) ?: return null
        val (date, rest) = try {
            splitDate(t, order) ?: return null
        } catch (_: DateTimeException) {
            return null
        }
        val timeText = rest.trimStart('T', ' ', ',', '-').trim()
        if (timeText.isEmpty()) return date.atStartOfDay() to TimePrecision.DATE
        val (time, precision) = time(timeText) ?: return null
        return date.atTime(time) to precision
    }

    private fun splitDate(t: String, order: DateOrder): Pair<LocalDate, String>? {
        isoDate.find(t)?.destructured?.let { (y, m, d, rest) ->
            return LocalDate.of(y.toInt(), m.toInt(), d.toInt()) to rest
        }
        numericDate.find(t)?.destructured?.let { (first, _, second, y, rest) ->
            val (d, m) = if (order == DateOrder.DAY_FIRST) first to second else second to first
            return LocalDate.of(year(y), m.toInt(), d.toInt()) to rest
        }
        dayNamedMonth.find(t)?.destructured?.let { (d, m, y, rest) -> return LocalDate.of(year(y), month(m), d.toInt()) to rest }
        namedMonthDay.find(t)?.destructured?.let { (m, d, y, rest) -> return LocalDate.of(y.toInt(), month(m), d.toInt()) to rest }
        return null
    }

    fun time(raw: String?): Pair<LocalTime, TimePrecision>? {
        val m = timeOfDay.find(text(raw) ?: return null) ?: return null
        val (h, min, sec, half) = m.destructured
        var hour = h.toInt()
        if (half.isNotEmpty()) {
            if (hour !in 1..12) return null
            hour = hour % 12 + if (half.lowercase(Locale.ROOT) == "p") 12 else 0
        }
        return try {
            LocalTime.of(hour, min.toInt(), sec.ifEmpty { "0" }.toInt()) to if (sec.isEmpty()) TimePrecision.MINUTE else TimePrecision.SECOND
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun year(y: String) = if (y.length == 2) 2000 + y.toInt() else y.toInt()

    private fun month(name: String): Int {
        val i = months.indexOf(name.take(3).lowercase(Locale.ROOT))
        if (i < 0) throw DateTimeException("Unknown month")
        return i + 1
    }

    fun flag(raw: String?): Boolean? = when (text(raw)?.let(::fold)) {
        "1", "true", "yes", "y", "x", "full", "partial", "sim", "ja", "si", "oui" -> true
        "0", "false", "no", "n", "nao", "nein", "non" -> false
        else -> null
    }

    fun fuelFamily(raw: String?): FuelFamily? {
        val t = text(raw)?.let(::fold) ?: return null
        fun has(vararg words: String) = words.any { it in t }
        return when {
            has("diesel", "gasoleo", "gasoil", "gazole") -> FuelFamily.DIESEL
            has("electric", "eletric", "elektr", "strom", "kwh") -> FuelFamily.ELECTRIC
            has("cng", "gnv", "natural gas", "metano", "erdgas") -> FuelFamily.CNG
            has("lpg", "glp", "gpl", "autogas") -> FuelFamily.LPG
            has("hydrogen", "hidrogenio", "wasserstoff") -> FuelFamily.HYDROGEN
            has("e85", "ethanol", "etanol", "alcool") -> FuelFamily.ETHANOL
            t == "octane" -> FuelFamily.OCTANE
            has("petrol", "gasolin", "benzin", "octane", "super", "unleaded", "e10") -> FuelFamily.PETROL
            else -> null
        }
    }

    /** The unit a fuel is sold in: [volume] for liquids, and the usual one for gas and electricity. */
    fun unitFor(family: FuelFamily, volume: QuantityUnit): QuantityUnit = when (family.dimension) {
        Dimension.VOLUME -> volume
        Dimension.GAS_VOLUME -> QuantityUnit.M3
        Dimension.MASS -> QuantityUnit.KG
        Dimension.ENERGY -> QuantityUnit.KWH
    }

    /** The app's own category for a cost type named by another app, or null when none fits. */
    fun costCategory(raw: String?): String? {
        val t = text(raw)?.let(::fold) ?: return null
        fun has(vararg words: String) = words.any { it in t }
        return when {
            has("insurance", "seguro", "versicherung") -> "Insurance"
            has("registration", "licens", "licenc") -> "Registration"
            has("parking", "estacionamento") -> "Parking"
            has("toll", "pedagio") -> "Toll"
            Regex("\\btax(es)?\\b").containsMatchIn(t) -> "Tax"
            has("wash", "lavagem") || t == "care" -> "Wash"
            has("financ", "loan", "leasing") -> "Finance"
            has("accessor", "tuning", "acessorio") -> "Accessories"
            has("tire", "tyre", "pneu", "reifen") -> "Tyres"
            Regex("\\b(oil|oleo)\\b").containsMatchIn(t) -> "Oil"
            has("repair", "reparo", "reparatur") -> "Repairs"
            has("service", "maintenance", "manutencao", "inspection", "wartung") -> "Service"
            t in setOf("other", "others", "misc", "miscellaneous", "outros", "expense") -> "Other"
            else -> null
        }
    }
}
