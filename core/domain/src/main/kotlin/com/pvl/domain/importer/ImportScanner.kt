package com.pvl.domain.importer

import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.archive.FuelioArchiveScanner
import com.pvl.domain.archive.SafeZip
import com.pvl.domain.archive.SafeZipMember
import com.pvl.domain.archive.ScannedFuelioArchive
import com.pvl.domain.archive.ZipLimits
import com.pvl.domain.csv.CsvRecord
import com.pvl.domain.fuelio.FuelioFile
import com.pvl.domain.fuelio.MappingOptions
import java.io.ByteArrayInputStream

/**
 * Entry point for every import: recognises which app wrote a file from its contents, never from its
 * name, and stages it without touching live data.
 */
object ImportScanner {
    private val readers = linkedMapOf(
        ImportSource.ACAR to acarReader,
        ImportSource.ROAD_TRIP to roadTripReader,
        ImportSource.SIMPLY_AUTO to simplyAutoReader,
        ImportSource.FUELLY to fuellyReader,
        ImportSource.DRIVVO to drivvoReader,
        ImportSource.SPRITMONITOR to spritmonitorReader,
        ImportSource.GENERIC to genericReader,
    )
    private val fuelioSections = setOf("log", "vehicle", "costcategories", "costs", "favstations")
    private val delimiters = listOf(',', ';', '\t')

    private class Read(val source: ImportSource, val files: List<FuelioFile>, val context: ImportContext)

    fun scanBytes(
        fileName: String,
        bytes: ByteArray,
        options: MappingOptions = MappingOptions(),
        limits: ZipLimits = ZipLimits(),
    ): DomainResult<ScannedFuelioArchive> {
        if (bytes.size.toLong() > limits.maxInputBytes) {
            return DomainResult.Err(DomainError.CorruptArchive("Input exceeds ${limits.maxInputBytes} bytes"))
        }
        if (SafeZip.isZipBytes(bytes)) return scanZip(fileName, bytes, options, limits)
        val parsed = parse(bytes)
        if (isFuelio(parsed)) return FuelioArchiveScanner.scanBytes(fileName, bytes, options, limits)
        val read = read(fileName, parsed, ImportContext(options)) ?: return unrecognised()
        return DomainResult.Ok(result(bytes, isZip = false, listOf(read)))
    }

    /** A ZIP is a Fuelio backup unless all its CSV files are recognised as another app's. */
    private fun scanZip(fileName: String, bytes: ByteArray, options: MappingOptions, limits: ZipLimits): DomainResult<ScannedFuelioArchive> {
        val context = ImportContext(options)
        val reads = mutableListOf<Read>()
        val scan = SafeZip.readEntries(ByteArrayInputStream(bytes), limits) { m: SafeZipMember ->
            if (!m.normalizedPath.endsWith(".csv", ignoreCase = true)) return@readEntries DomainResult.Ok(Unit)
            val read = read(m.normalizedPath, parse(m.bytes).takeUnless(::isFuelio).orEmpty(), context)
                ?: return@readEntries DomainResult.Err(DomainError.Cancelled)
            reads += read
            DomainResult.Ok(Unit)
        }
        if (scan is DomainResult.Err || reads.isEmpty()) return FuelioArchiveScanner.scanBytes(fileName, bytes, options, limits)
        if (reads.map { it.source }.distinct().size > 1) {
            return DomainResult.Err(DomainError.Validation("Import", "MIXED_SOURCES", "This ZIP holds files from different apps. Import them one at a time."))
        }
        return DomainResult.Ok(result(bytes, isZip = true, reads))
    }

    private fun parse(bytes: ByteArray): Map<Char, List<CsvRecord>> {
        val text = ImportValues.decode(bytes)
        return buildMap { delimiters.forEach { d -> SourceTable.parse(text, d)?.takeIf { it.isNotEmpty() }?.let { put(d, it) } } }
    }

    private fun isFuelio(parsed: Map<Char, List<CsvRecord>>): Boolean = parsed.values.any { records ->
        records.any { r ->
            val first = r.fields.first().trim()
            first.startsWith("##") && ImportValues.fold(first.trimStart('#')).replace(" ", "") in fuelioSections
        }
    }

    private fun read(fileName: String, parsed: Map<Char, List<CsvRecord>>, shared: ImportContext): Read? {
        for ((source, reader) in readers) {
            for ((delimiter, records) in parsed) {
                val out = ExportFile(fileName, shared)
                if (reader.read(records, delimiter, out)) return Read(source, out.build(), shared)
            }
        }
        return null
    }

    private fun result(bytes: ByteArray, isZip: Boolean, reads: List<Read>): ScannedFuelioArchive {
        val context = reads.first().context
        return ScannedFuelioArchive(
            sourceHash = SafeZip.sha256(bytes), isZip = isZip, csvFiles = reads.flatMap { it.files }, mediaAssets = emptyList(),
            gpxCandidates = emptyList(), unknownMembers = emptyList(), source = reads.first().source,
            questions = context.questions, notices = context.notices, currency = context.currency,
        )
    }

    private fun unrecognised() = DomainResult.Err(
        DomainError.Validation(
            "Import", "UNRECOGNISED_EXPORT",
            "This file was not recognised. It needs a header row with date, odometer and fuel quantity columns. If it comes from an app set to another language, switch that app to English and export again.",
        )
    )
}
