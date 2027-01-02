package com.pvl.domain

import java.math.BigDecimal

/** ALG-07 receipt & odometer text parsing. Produces ranked candidates that always require review. */
object ReceiptParser {
    /** The unit as printed. A bare "gallon" doesn't say which one, so the vehicle's unit decides. */
    enum class PrintedUnit {
        LITRE, GALLON, US_GALLON, UK_GALLON, KG, M3, KWH;

        fun toQuantityUnit(vehicleUnit: QuantityUnit): QuantityUnit = when (this) {
            LITRE -> QuantityUnit.L
            GALLON -> if (vehicleUnit == QuantityUnit.UK_GAL) QuantityUnit.UK_GAL else QuantityUnit.US_GAL
            US_GALLON -> QuantityUnit.US_GAL
            UK_GALLON -> QuantityUnit.UK_GAL
            KG -> QuantityUnit.KG
            M3 -> QuantityUnit.M3
            KWH -> QuantityUnit.KWH
        }
    }

    /** [unit] belongs to [quantity] and [unitPrice]. It is null when the receipt names none, or several. */
    data class Candidates(
        val quantity: BigDecimal?, val unitPrice: BigDecimal?, val total: BigDecimal?, val consistent: Boolean,
        val dateText: String?, val stationLine: String?, val allNumbers: List<BigDecimal>,
        val odometer: BigDecimal? = null, val unit: PrintedUnit? = null,
    )

    private val number = Regex("(?<![\\d/:-])(\\d{1,6}(?:[.,]\\d{1,3})?)(?![\\d:-]|[.,]\\d|/\\d)")
    private val unitWords = mapOf(
        PrintedUnit.US_GALLON to "us\\s*gal(?:lons?|s)?",
        PrintedUnit.UK_GALLON to "(?:uk|imp(?:erial)?\\.?)\\s*gal(?:lons?|s)?",
        PrintedUnit.GALLON to "gal(?:lons?|s)?|গ্যালন",
        PrintedUnit.LITRE to "ltrs?|lit(?:re|er)s?|lit|l|লিটার",
        PrintedUnit.KG to "kgs?|কেজি",
        PrintedUnit.M3 to "m3|m³|scm|ঘনমিটার",
        PrintedUnit.KWH to "kwh",
    )
    private val anyUnit = unitWords.values.joinToString("|")
    private const val NOT_IN_WORD = "(?![\\p{L}\\p{M}\\p{N}])"
    private val quantityHint = Regex("(?i)(\\d+[.,]\\d+|\\d+)\\s*($anyUnit)$NOT_IN_WORD")
    private val perUnit = Regex("(?i)(?:/|\\bper)\\s*($anyUnit)$NOT_IN_WORD")
    private val unitWord = Regex("(?i)(?<![\\p{L}\\p{M}\\p{N}/])($anyUnit)$NOT_IN_WORD")
    private val priceHint = Regex("(?i)(rate|price|/l|/kg|/m3|/kwh|/gal|per\\s*(?:l|kg|m3|kwh|gal)|unit|টাকা|দর|মূল্য)")
    private val totalHint = Regex("(?i)(total|amount|amt|net|paid|tk|bdt|৳|টাকা|মোট|সর্বমোট)")
    private val odoHint = Regex("(?i)(odo|odometer|mileage|km|mi|meter|মাইল|কিমি)")
    private val odoNum = Regex("\\b(\\d{1,7}(?:[.,]\\d{1})?)\\b")
    private val date = Regex("\\b(\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4})\\b")
    private val card = Regex("\\b\\d{4}[ -]?\\*{2,}|\\*{4}\\s?\\d{4}|\\b\\d{12,19}\\b")

    /** Translates Bengali Unicode digits (০–৯) into ASCII digits (0–9) before parsing. */
    fun normalizeDigits(text: String): String = buildString(text.length) {
        for (ch in text) {
            if (ch in '\u09E6'..'\u09EF') append(('0'.code + (ch.code - '\u09E6'.code)).toChar())
            else append(ch)
        }
    }

    fun parse(text: String): Candidates {
        val norm = normalizeDigits(text)
        val lines = norm.lines().map { it.trim() }.filter { it.isNotEmpty() }
        fun nums(line: String) = if (card.containsMatchIn(line) || date.containsMatchIn(line)) number.findAll(line.replace(date, "")).mapNotNull { it.value.replace(',', '.').toBigDecimalOrNull() }.toList()
            else number.findAll(line).mapNotNull { it.value.replace(',', '.').toBigDecimalOrNull() }.toList()
        val all = lines.filterNot { card.containsMatchIn(it) }.flatMap { nums(it) }.distinct()
        val qtyCandidates = lines.flatMap { l -> quantityHint.findAll(l).mapNotNull { it.groupValues[1].replace(',', '.').toBigDecimalOrNull() } }.ifEmpty { all }
        val priceCandidates = lines.filter { priceHint.containsMatchIn(it) }.flatMap { nums(it) }.ifEmpty { all }
        val totalCandidates = lines.filter { totalHint.containsMatchIn(it) }.flatMap { nums(it) }.ifEmpty { all }

        var best: Triple<BigDecimal, BigDecimal, BigDecimal>? = null; var bestErr = BigDecimal("1E9")
        for (q in qtyCandidates) for (p in priceCandidates) for (t in totalCandidates) {
            if (q.signum() <= 0 || p.signum() <= 0 || t.signum() <= 0 || q == t || p == t) continue
            val err = q.multiply(p).subtract(t).abs().divide(t, MC)
            if (err < bestErr) { bestErr = err; best = Triple(q, p, t) }
        }
        val consistent = best != null && bestErr <= BigDecimal("0.01")
        val stationLine = lines.firstOrNull { l -> l.any { it.isLetter() } && !totalHint.containsMatchIn(l) }
        val odoCandidate = lines.filter { odoHint.containsMatchIn(it) }
            .takeIf { it.isNotEmpty() }
            ?.let { parseOdometer(it.joinToString("\n")) }
        return if (consistent) Candidates(best!!.first, best.second, best.third, true, date.find(norm)?.value, stationLine, all, odoCandidate, unitOf(best.first, lines))
        else Candidates(null, null, totalCandidates.maxOrNull(), false, date.find(norm)?.value, stationLine, all, odoCandidate)
    }

    /** Looks beside the amount first ("12.5 L"), then at the price ("/L"), then along the line ("Litres: 12.5"). */
    private fun unitOf(quantity: BigDecimal, lines: List<String>): PrintedUnit? {
        fun isQuantity(text: String) = text.replace(',', '.').toBigDecimalOrNull()?.compareTo(quantity) == 0
        val beside = lines.flatMap { quantityHint.findAll(it) }.filter { isQuantity(it.groupValues[1]) }.map { it.groupValues[2] }
        val inPrice = lines.flatMap { perUnit.findAll(it) }.map { it.groupValues[1] }
        val onSameLine = lines.filter { line -> number.findAll(line).any { isQuantity(it.value) } }
            .flatMap { unitWord.findAll(it) }.map { it.groupValues[1] }
        return listOf(beside, inPrice, onSameLine).firstOrNull { it.isNotEmpty() }
            ?.mapNotNull(::printedUnit)?.distinct()?.singleOrNull()
    }

    private fun printedUnit(word: String): PrintedUnit? =
        unitWords.entries.firstOrNull { (_, pattern) -> Regex("(?i)(?:$pattern)").matches(word) }?.key

    /** Extracts a plausible instrument-cluster odometer reading from normalized OCR text. */
    fun parseOdometer(text: String): BigDecimal? {
        val norm = normalizeDigits(text)
        val lines = norm.lines().map { it.trim() }.filter { it.isNotEmpty() && !card.containsMatchIn(it) }
        val priorityLines = lines.filter { odoHint.containsMatchIn(it) }.ifEmpty { lines }
        val candidates = priorityLines.flatMap { l ->
            val cleaned = l.replace(date, "").replace(Regex("\\d{1,2}:\\d{2}"), "")
            odoNum.findAll(cleaned).mapNotNull { m ->
                m.groupValues[1].replace(',', '.').toBigDecimalOrNull()
            }.filter { v ->
                v >= BigDecimal.ONE && v <= BigDecimal("9999999")
            }.toList()
        }
        // Prefer integer or .1 cluster totals with more digits (e.g., 45231 over small trip/temp numbers)
        return candidates.maxByOrNull { v ->
            val intDigits = v.toBigInteger().toString().length
            intDigits * 1_000_000L + v.toLong()
        }
    }
}
