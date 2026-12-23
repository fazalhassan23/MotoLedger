package com.pvl.domain.importer

import com.pvl.domain.csv.CsvException
import com.pvl.domain.csv.CsvParser
import com.pvl.domain.csv.CsvRecord

/** One table of an export: a header row and its data rows, with columns found by name. */
class SourceTable(val name: String, val header: List<String>, val rows: List<Row>) {
    private val keys = header.map(::columnKey)
    private val folded = header.map(ImportValues::fold)

    /** Index of the first column whose name, with or without its unit, is one of [names]. */
    fun column(vararg names: String): Int? =
        names.firstNotNullOfOrNull { n -> folded.indexOf(n).takeIf { it >= 0 } ?: keys.indexOf(n).takeIf { it >= 0 } }

    fun has(vararg names: String) = column(*names) != null
    fun hasAll(vararg names: String) = names.all { has(it) }

    /** Text in the column's trailing parentheses: "Odometer (km)" gives "km". */
    fun unitOf(index: Int?): String? =
        index?.let { unitSuffix.find(folded[it])?.groupValues?.get(1)?.trim(' ', '.') }

    fun cells(index: Int?): Sequence<String?> =
        if (index == null) emptySequence() else rows.asSequence().map { it.cells.getOrNull(index) }

    fun raw(row: Row): Map<String, String> = buildMap {
        row.cells.forEachIndexed { i, v ->
            val title = header.getOrNull(i)?.trim()?.trim('"')?.ifEmpty { null } ?: "#col${i + 1}"
            put(if (title in this) "$title #${i + 1}" else title, v)
        }
    }

    class Row(val recordNo: Int, val cells: List<String>) {
        operator fun get(index: Int?): String? = index?.let { ImportValues.text(cells.getOrNull(it)) }
    }

    companion object {
        private val unitSuffix = Regex("\\(([^)]*)\\)\\s*$")

        private fun columnKey(header: String) = ImportValues.fold(header).replace(unitSuffix, "").trim()

        /** Null when the text cannot be read with this [delimiter]. */
        fun parse(text: String, delimiter: Char): List<CsvRecord>? = try {
            CsvParser(delimiter).parseAll(text).filter { r -> r.fields.any { it.isNotBlank() } }
        } catch (_: CsvException) {
            null
        }

        fun of(name: String, records: List<CsvRecord>): SourceTable =
            SourceTable(name, records.firstOrNull()?.fields.orEmpty(), records.drop(1).map { Row(it.recordNo, it.fields) })

        /** Splits a file into the tables that follow each title line; [title] returns a line's title, or null for other lines. */
        fun split(records: List<CsvRecord>, title: (String) -> String?): List<SourceTable> {
            val tables = mutableListOf<Pair<String, MutableList<CsvRecord>>>()
            records.forEach { r ->
                val first = r.fields.first().trim()
                val name = if (r.fields.drop(1).all { it.isBlank() }) title(first) else null
                if (name != null) tables += name to mutableListOf() else tables.lastOrNull()?.second?.add(r)
            }
            return tables.map { (name, rows) -> of(name, rows) }
        }
    }
}
