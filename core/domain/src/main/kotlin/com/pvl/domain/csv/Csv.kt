package com.pvl.domain.csv

import java.io.BufferedReader
import java.io.Reader

data class CsvRecord(val recordNo: Int, val fields: List<String>)

class CsvException(message: String) : Exception(message)

/**
 * RFC 4180 parser: CRLF/LF/CR line endings, quoted separators and embedded newlines, doubled
 * quotes and UTF-8 BOM. Streams from a [Reader] with bounded field/record sizes.
 */
class CsvParser(
    private val delimiter: Char = ',',
    private val maxFieldChars: Int = 1_000_000,
    private val maxFields: Int = 2_000,
) {
    fun parse(reader: Reader, onRecord: (CsvRecord) -> Unit) {
        val r = if (reader is BufferedReader) reader else reader.buffered()
        val field = StringBuilder()
        val fields = ArrayList<String>()
        var inQuotes = false
        var afterQuote = false
        var recordNo = 0
        var first = true
        var sawAny = false

        fun endField() {
            if (fields.size >= maxFields) throw CsvException("Too many fields in record ${recordNo + 1}")
            fields += field.toString(); field.setLength(0); afterQuote = false
        }
        fun endRecord() {
            endField()
            recordNo++
            onRecord(CsvRecord(recordNo, fields.toList()))
            fields.clear(); sawAny = false
        }

        while (true) {
            val c = r.read()
            if (c == -1) break
            var ch = c.toChar()
            if (first) { first = false; if (ch == '\uFEFF') continue }
            if (inQuotes) {
                if (ch == '"') {
                    r.mark(1)
                    val n = r.read()
                    if (n == '"'.code) field.append('"') else { inQuotes = false; afterQuote = true; if (n != -1) r.reset() }
                } else field.append(ch)
            } else {
                when {
                    ch == '"' && field.isEmpty() && !afterQuote -> { inQuotes = true; sawAny = true }
                    ch == delimiter -> { endField(); sawAny = true }
                    ch == '\r' -> {
                        r.mark(1); val n = r.read(); if (n != '\n'.code && n != -1) r.reset()
                        if (sawAny || field.isNotEmpty() || fields.isNotEmpty()) endRecord() else { recordNo++ }
                    }
                    ch == '\n' -> if (sawAny || field.isNotEmpty() || fields.isNotEmpty()) endRecord() else { recordNo++ }
                    else -> { field.append(ch); sawAny = true }
                }
            }
            if (field.length > maxFieldChars) throw CsvException("Field exceeds $maxFieldChars characters near record ${recordNo + 1}")
        }
        if (inQuotes) throw CsvException("Unterminated quoted field at end of input")
        if (sawAny || field.isNotEmpty() || fields.isNotEmpty()) endRecord()
    }

    fun parseAll(text: String): List<CsvRecord> = buildList { parse(text.reader()) { add(it) } }

    companion object {
        /** Quote-aware dialect scoring over a sample; returns null when ambiguous (caller must ask). */
        fun detectDelimiter(sample: String): Char? {
            val candidates = listOf(',', ';', '\t')
            val scores = candidates.associateWith { d ->
                val recs = try { CsvParser(d).parseAll(sample).take(20) } catch (_: CsvException) { emptyList() }
                val multi = recs.filter { it.fields.size > 1 }
                multi.size * 10 + (multi.map { it.fields.size }.maxOrNull() ?: 0)
            }
            val best = scores.maxByOrNull { it.value } ?: return null
            if (best.value == 0) return ','
            val tied = scores.count { it.value == best.value }
            return if (tied > 1) null else best.key
        }

        /** Writes a field with RFC 4180 quoting. [spreadsheetSafe] prefixes formula triggers with an apostrophe. */
        fun quote(value: String?, spreadsheetSafe: Boolean = false): String {
            var v = value ?: ""
            if (spreadsheetSafe && v.isNotEmpty() && v[0] in "=+-@\t\r" && v.toBigDecimalOrNull() == null) v = "'$v"
            val needs = v.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || v.startsWith(' ') || v.endsWith(' ')
            return if (needs) "\"" + v.replace("\"", "\"\"") + "\"" else v
        }

        fun line(values: List<String?>, spreadsheetSafe: Boolean = false) = values.joinToString(",") { quote(it, spreadsheetSafe) } + "\r\n"
    }
}
