package com.pvl.domain.fuelio

import com.pvl.domain.csv.CsvParser
import com.pvl.domain.csv.CsvRecord
import java.io.Reader

/** A parsed `## Section` of a Fuelio-style multi-section CSV with original headers and rows preserved. */
data class SourceSection(
    val name: String,
    val headerRecordNo: Int?,
    val headers: List<String>,
    val rows: List<SourceRow>,
)

data class SourceRow(val recordNo: Int, val fields: List<String>, val headers: List<String>) {
    private val index: Map<String, Int> by lazy {
        val m = LinkedHashMap<String, Int>()
        headers.forEachIndexed { i, h -> m.putIfAbsent(FuelioHeaders.base(h), i) }
        m
    }

    /** Exact (normalized) base-name lookup; never substring matching. */
    fun get(vararg baseAliases: String): String? {
        for (a in baseAliases) { val i = index[a] ?: continue; return fields.getOrNull(i) }
        return null
    }

    fun headerFor(vararg baseAliases: String): String? {
        for (a in baseAliases) { val i = index[a] ?: continue; return headers.getOrNull(i) }
        return null
    }

    /** Original header -> value map in source order, including extra unnamed trailing values. */
    fun raw(): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        fields.forEachIndexed { i, v -> m[headers.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: "#col${i + 1}"] = v }
        return m
    }

    fun unknownColumns(known: Set<String>): Map<String, String> =
        headers.mapIndexedNotNull { i, h -> if (FuelioHeaders.base(h) !in known && i < fields.size && fields[i].isNotEmpty()) h to fields[i] else null }.toMap()
}

object FuelioHeaders {
    private val trailingParen = Regex("\\s*\\(([^)]*)\\)\\s*$")

    /** Lowercased, whitespace-collapsed header without a trailing "(unit)" suffix. */
    fun base(h: String): String = h.replace(trailingParen, "").trim().lowercase().replace(Regex("\\s+"), " ")

    /** Unit text inside the trailing parentheses, e.g. "Odo (km)" -> "km". */
    fun unitSuffix(h: String?): String? = h?.let { trailingParen.find(it)?.groupValues?.get(1)?.trim()?.lowercase() }
}

object FuelioCsvReader {
    fun isSectionMarker(r: CsvRecord): String? {
        val first = r.fields.firstOrNull()?.trim() ?: return null
        if (!first.startsWith("##")) return null
        if (r.fields.drop(1).any { it.isNotBlank() }) return null
        return first.removePrefix("##").trim()
    }

    /**
     * Splits into sections. Rows before any marker go to a synthetic "" section so they are still
     * accounted for. Header is the first non-blank record after the marker.
     */
    fun read(reader: Reader, delimiter: Char = ','): List<SourceSection> {
        data class Builder(val name: String, var headerNo: Int? = null, var headers: List<String> = emptyList(), val rows: MutableList<SourceRow> = mutableListOf())
        val sections = mutableListOf<Builder>()
        var current: Builder? = null
        CsvParser(delimiter).parse(reader) { rec ->
            val marker = isSectionMarker(rec)
            if (marker != null) { current = Builder(marker).also { sections += it }; return@parse }
            if (rec.fields.all { it.isBlank() }) return@parse
            val b = current ?: Builder("").also { sections += it; current = it }
            if (b.headerNo == null) { b.headerNo = rec.recordNo; b.headers = rec.fields.map { it.trim() } }
            else b.rows += SourceRow(rec.recordNo, rec.fields, b.headers)
        }
        return sections.map { SourceSection(it.name, it.headerNo, it.headers, it.rows) }
    }
}
