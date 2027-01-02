package com.pvl.domain

import java.math.BigDecimal

/** ALG-07 receipt & odometer text parsing. Produces ranked candidates that always require review. */
object ReceiptParser {
    data class Candidates(
        val quantity: BigDecimal?, val unitPrice: BigDecimal?, val total: BigDecimal?, val consistent: Boolean,
        val dateText: String?, val stationLine: String?, val allNumbers: List<BigDecimal>,
        val odometer: BigDecimal? = null,
    )

    private val number = Regex("(?<![\\d/:-])(\\d{1,6}(?:[.,]\\d{1,3})?)(?![\\d/:-])")
    private val litreHint = Regex("(?i)(\\d+[.,]\\d+|\\d+)\\s*(?:l|ltr|litre|liter|lit|kg|m3|m³|scm|kwh|লিটার|কেজি|ঘনমিটার)\\b")
    private val priceHint = Regex("(?i)(rate|price|/l|/kg|/m3|/kwh|per\\s*(?:l|kg|m3|kwh)|unit|টাকা|দর|মূল্য)")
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
        val qtyCandidates = lines.flatMap { l -> litreHint.findAll(l).mapNotNull { it.groupValues[1].replace(',', '.').toBigDecimalOrNull() } }.ifEmpty { all }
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
        return if (consistent) Candidates(best!!.first, best.second, best.third, true, date.find(norm)?.value, stationLine, all, odoCandidate)
        else Candidates(null, null, totalCandidates.maxOrNull(), false, date.find(norm)?.value, stationLine, all, odoCandidate)
    }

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
