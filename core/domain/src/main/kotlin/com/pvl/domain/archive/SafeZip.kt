package com.pvl.domain.archive

import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.Geo
import com.pvl.domain.GeoPoint
import com.pvl.domain.csv.CsvParser
import com.pvl.domain.fuelio.FuelioCsvReader
import com.pvl.domain.fuelio.FuelioFile
import com.pvl.domain.fuelio.FuelioMapper
import com.pvl.domain.fuelio.MappingOptions
import com.pvl.domain.gpx.GpxCodec
import com.pvl.domain.gpx.GpxPoint
import com.pvl.domain.gpx.GpxTrack
import com.pvl.domain.importer.ImportNotice
import com.pvl.domain.importer.ImportQuestion
import com.pvl.domain.importer.ImportSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import kotlin.math.abs

data class ZipLimits(
    val maxInputBytes: Long = 1_073_741_824L,        // 1 GB
    val maxUncompressedBytes: Long = 1_073_741_824L, // 1 GB
    val maxMemberBytes: Long = 104_857_600L,         // 100 MB
    val maxEntries: Int = 50_000,
    val maxDepth: Int = 2,
    val maxCompressionRatio: Double = 200.0,
    val smallTextAllowlistBytes: Long = 65_536L,
)

/** Bytes unpacked so far. ZIPs inside a ZIP share one, so nesting can't get around [ZipLimits.maxUncompressedBytes]. */
class ZipBudget {
    var unpackedBytes = 0L
        internal set
}

data class SafeZipMember(
    val normalizedPath: String,
    val bytes: ByteArray,
    val sha256: String,
    val compressedSize: Long,
)

/**
 * Security-hardened ZIP reader (FR-22 §2):
 * - Validates ZIP magic bytes rather than filename/extension.
 * - Rejects path traversal (`..`), leading `/`, backslashes, Windows drive letters, NUL bytes,
 *   duplicate normalized case-folded names, executable files, zip bombs, and excessive nesting.
 */
object SafeZip {
    private val drivePrefix = Regex("^[A-Za-z]:.*")
    private val executableExtensions = setOf("apk", "dex", "so", "sh", "exe", "bat", "cmd", "jar", "js", "vbs", "ps1")

    fun isZipBytes(prefix: ByteArray): Boolean =
        prefix.size >= 4 &&
            prefix[0] == 0x50.toByte() &&
            prefix[1] == 0x4B.toByte() &&
            ((prefix[2] == 0x03.toByte() && prefix[3] == 0x04.toByte()) ||
                (prefix[2] == 0x05.toByte() && prefix[3] == 0x06.toByte()))

    fun validateEntryPath(rawName: String): DomainResult<String> {
        if (rawName.isBlank()) return DomainResult.Err(DomainError.CorruptArchive("Empty ZIP entry name"))
        if (rawName.indexOf('\u0000') >= 0) return DomainResult.Err(DomainError.CorruptArchive("NUL byte in ZIP entry: $rawName"))
        if (rawName.contains('\\')) return DomainResult.Err(DomainError.CorruptArchive("Backslash in ZIP entry: $rawName"))
        if (rawName.startsWith('/')) return DomainResult.Err(DomainError.CorruptArchive("Absolute ZIP entry path: $rawName"))
        if (drivePrefix.matches(rawName)) return DomainResult.Err(DomainError.CorruptArchive("Drive-letter ZIP entry path: $rawName"))
        val trimmed = rawName.trimEnd('/')
        val segments = trimmed.split('/')
        if (segments.any { it == ".." || it == "." || it.isEmpty() }) {
            return DomainResult.Err(DomainError.CorruptArchive("Path traversal or invalid segment in ZIP entry: $rawName"))
        }
        val ext = trimmed.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in executableExtensions) {
            return DomainResult.Err(DomainError.CorruptArchive("Executable ZIP entry forbidden: $rawName"))
        }
        return DomainResult.Ok(trimmed)
    }

    fun readEntries(
        input: InputStream,
        limits: ZipLimits = ZipLimits(),
        budget: ZipBudget = ZipBudget(),
        onEntry: (SafeZipMember) -> DomainResult<Unit>,
    ): DomainResult<Int> {
        val buffered = input.buffered()
        buffered.mark(8)
        val header = buffered.readUpTo(4)
        if (!isZipBytes(header)) {
            return DomainResult.Err(DomainError.CorruptArchive("Invalid ZIP magic bytes"))
        }
        buffered.reset()

        val seenNormalized = HashSet<String>()
        var count = 0
        val buf = ByteArray(16 * 1024)

        try {
            ZipInputStream(buffered).use { zis ->
                while (true) {
                    val entry: ZipEntry = zis.nextEntry ?: break
                    if (entry.isDirectory) { zis.closeEntry(); continue }
                    count++
                    if (count > limits.maxEntries) {
                        return DomainResult.Err(DomainError.CorruptArchive("ZIP entry count exceeds ${limits.maxEntries}"))
                    }
                    val pathRes = validateEntryPath(entry.name)
                    if (pathRes is DomainResult.Err) return pathRes
                    val normalized = (pathRes as DomainResult.Ok).value
                    if (!seenNormalized.add(normalized.lowercase(Locale.ROOT))) {
                        return DomainResult.Err(DomainError.CorruptArchive("Duplicate or colliding ZIP entry path: $normalized"))
                    }

                    val declared = entry.size
                    if (declared > limits.maxMemberBytes) {
                        return DomainResult.Err(DomainError.CorruptArchive("Entry $normalized exceeds max member size"))
                    }

                    val digest = MessageDigest.getInstance("SHA-256")
                    val baos = ByteArrayOutputStream()
                    var memberBytes = 0L
                    while (true) {
                        val read = zis.read(buf)
                        if (read <= 0) break
                        memberBytes += read
                        budget.unpackedBytes += read
                        if (memberBytes > limits.maxMemberBytes) {
                            return DomainResult.Err(DomainError.CorruptArchive("Entry $normalized exceeds ${limits.maxMemberBytes} bytes"))
                        }
                        if (budget.unpackedBytes > limits.maxUncompressedBytes) {
                            return DomainResult.Err(DomainError.CorruptArchive("Archive uncompressed bytes exceed ${limits.maxUncompressedBytes}"))
                        }
                        digest.update(buf, 0, read)
                        baos.write(buf, 0, read)
                    }
                    zis.closeEntry()

                    val compSize = entry.compressedSize
                    if (compSize > 0 && memberBytes > limits.smallTextAllowlistBytes) {
                        val ratio = memberBytes.toDouble() / compSize.toDouble()
                        if (ratio > limits.maxCompressionRatio) {
                            return DomainResult.Err(DomainError.CorruptArchive("Compression ratio ${"%.1f".format(ratio)}:1 exceeds safe limit for $normalized"))
                        }
                    }

                    val sha = digest.digest().joinToString("") { "%02x".format(it) }
                    val cb = onEntry(SafeZipMember(normalized, baos.toByteArray(), sha, compSize))
                    if (cb is DomainResult.Err) return cb
                }
            }
        } catch (e: Exception) {
            return DomainResult.Err(DomainError.CorruptArchive("Corrupt ZIP stream: ${e.message ?: "read error"}"))
        }
        return DomainResult.Ok(count)
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

data class StagedMediaAsset(
    val archivePath: String,
    val basename: String,
    val sha256: String,
    val byteLength: Long,
    val mimeType: String,
    val bytes: ByteArray,
)

data class StagedGpxCandidate(
    val archivePath: String,
    val sha256: String,
    val track: GpxTrack,
)

data class StagedRouteTrack(
    val archivePath: String,
    val routeId: String,
    val format: String, // TELEMETRY_CSV | POLYLINE
    val sha256: String,
    val track: GpxTrack,
)

data class UnknownArchiveMember(
    val archivePath: String,
    val sha256: String,
    val byteLength: Long,
    val reason: String,
)

data class ScannedFuelioArchive(
    val sourceHash: String,
    val isZip: Boolean,
    val csvFiles: List<FuelioFile>,
    val mediaAssets: List<StagedMediaAsset>,
    val gpxCandidates: List<StagedGpxCandidate>,
    val unknownMembers: List<UnknownArchiveMember>,
    val routeTracks: List<StagedRouteTrack> = emptyList(),
    val source: ImportSource = ImportSource.FUELIO,
    /** What the file leaves out and only the owner can answer. */
    val questions: Set<ImportQuestion> = emptySet(),
    val notices: Set<ImportNotice> = emptySet(),
    /** Currency code written in the file, when it has one. */
    val currency: String? = null,
)

/**
 * Inspects a Fuelio standalone CSV or full `.fuelio.zip` archive into staged records
 * without mutating live data.
 */
object FuelioArchiveScanner {
    fun scanBytes(
        sourceName: String,
        bytes: ByteArray,
        options: MappingOptions = MappingOptions(),
        limits: ZipLimits = ZipLimits(),
    ): DomainResult<ScannedFuelioArchive> {
        if (bytes.size.toLong() > limits.maxInputBytes) {
            return DomainResult.Err(DomainError.CorruptArchive("Input exceeds ${limits.maxInputBytes} bytes"))
        }
        val sourceHash = SafeZip.sha256(bytes)
        if (!SafeZip.isZipBytes(bytes)) {
            val csvText = decodeStrictUtf8OrNull(bytes)
                ?: return DomainResult.Err(DomainError.Validation("encoding", "INVALID_UTF8", "Unsupported or malformed character encoding"))
            val delimiter = CsvParser.detectDelimiter(csvText) ?: if (options.decimalComma) ';' else ','
            val mapped = FuelioMapper(options).map(sourceName, csvText.reader(), delimiter)
            return DomainResult.Ok(
                ScannedFuelioArchive(
                    sourceHash = sourceHash,
                    isZip = false,
                    csvFiles = listOf(mapped),
                    mediaAssets = emptyList(),
                    gpxCandidates = emptyList(),
                    unknownMembers = emptyList(),
                )
            )
        }

        val csvFiles = mutableListOf<FuelioFile>()
        val mediaAssets = mutableListOf<StagedMediaAsset>()
        val gpxCandidates = mutableListOf<StagedGpxCandidate>()
        val routeTracks = mutableListOf<StagedRouteTrack>()
        val unknownMembers = mutableListOf<UnknownArchiveMember>()

        val budget = ZipBudget()

        fun handleEntry(member: SafeZipMember, depth: Int): DomainResult<Unit> {
            val lower = member.normalizedPath.lowercase(Locale.ROOT)
            val basename = member.normalizedPath.substringAfterLast('/').substringAfterLast("::")
            return when {
                lower == "pictures.data" || lower == "routes.data" || lower.endsWith("-sync.csv.zip") -> {
                    if (depth >= limits.maxDepth) {
                        unknownMembers += UnknownArchiveMember(member.normalizedPath, member.sha256, member.bytes.size.toLong(), "NESTED_DEPTH_EXCEEDED")
                        DomainResult.Ok(Unit)
                    } else if (!SafeZip.isZipBytes(member.bytes)) {
                        unknownMembers += UnknownArchiveMember(member.normalizedPath, member.sha256, member.bytes.size.toLong(), "UNEXPECTED_NON_ZIP_NESTED")
                        DomainResult.Ok(Unit)
                    } else {
                        val nestedRes = SafeZip.readEntries(ByteArrayInputStream(member.bytes), limits, budget) { inner ->
                            handleEntry(inner.copy(normalizedPath = "${member.normalizedPath}::${inner.normalizedPath}"), depth + 1)
                        }
                        if (nestedRes is DomainResult.Err) nestedRes else DomainResult.Ok(Unit)
                    }
                }
                lower.startsWith("routes.data::") && lower.endsWith(".route") -> {
                    val routeId = basename.removePrefix("route-").removeSuffix(".route")
                    val text = decodeStrictUtf8OrNull(member.bytes)?.trim().orEmpty()
                    val track = decodeEncodedPolyline(text)
                    if (track != null && track.points.isNotEmpty()) {
                        routeTracks += StagedRouteTrack(member.normalizedPath, routeId, "POLYLINE", member.sha256, track)
                    } else {
                        unknownMembers += UnknownArchiveMember(member.normalizedPath, member.sha256, member.bytes.size.toLong(), "INVALID_ROUTE_POLYLINE")
                    }
                    DomainResult.Ok(Unit)
                }
                lower.startsWith("routes.data::") && lower.endsWith(".data") -> {
                    val routeId = basename.removePrefix("route-").removeSuffix(".data")
                    if (!SafeZip.isZipBytes(member.bytes)) {
                        unknownMembers += UnknownArchiveMember(member.normalizedPath, member.sha256, member.bytes.size.toLong(), "UNEXPECTED_NON_ZIP_ROUTE_DATA")
                        DomainResult.Ok(Unit)
                    } else {
                        var track: GpxTrack? = null
                        val innerRes = SafeZip.readEntries(ByteArrayInputStream(member.bytes), limits.copy(maxEntries = 4), budget) { inner ->
                            if (inner.normalizedPath.lowercase(Locale.ROOT).endsWith(".csv") && track == null) {
                                val text = decodeStrictUtf8OrNull(inner.bytes) ?: ""
                                track = parseRouteTelemetryCsv(text)
                            }
                            DomainResult.Ok(Unit)
                        }
                        when {
                            innerRes is DomainResult.Err -> innerRes
                            track != null && track!!.points.isNotEmpty() -> {
                                routeTracks += StagedRouteTrack(member.normalizedPath, routeId, "TELEMETRY_CSV", member.sha256, track!!)
                                DomainResult.Ok(Unit)
                            }
                            else -> {
                                unknownMembers += UnknownArchiveMember(member.normalizedPath, member.sha256, member.bytes.size.toLong(), "EMPTY_OR_INVALID_ROUTE_DATA")
                                DomainResult.Ok(Unit)
                            }
                        }
                    }
                }
                lower.endsWith(".csv") -> {
                    val text = decodeStrictUtf8OrNull(member.bytes)
                        ?: return DomainResult.Err(DomainError.Validation("encoding", "INVALID_UTF8", "Invalid UTF-8 in ${member.normalizedPath}"))
                    val delimiter = CsvParser.detectDelimiter(text) ?: if (options.decimalComma) ';' else ','
                    val sections = FuelioCsvReader.read(text.reader(), delimiter)
                    csvFiles += FuelioMapper(options).map(member.normalizedPath, sections)
                    DomainResult.Ok(Unit)
                }
                lower.endsWith(".gpx") -> {
                    when (val gpx = GpxCodec.parse(ByteArrayInputStream(member.bytes))) {
                        is DomainResult.Ok -> {
                            gpxCandidates += StagedGpxCandidate(member.normalizedPath, member.sha256, gpx.value)
                            DomainResult.Ok(Unit)
                        }
                        is DomainResult.Err -> gpx
                    }
                }
                detectImageMime(member.bytes) != null -> {
                    val mime = detectImageMime(member.bytes)!!
                    mediaAssets += StagedMediaAsset(member.normalizedPath, basename, member.sha256, member.bytes.size.toLong(), mime, member.bytes)
                    DomainResult.Ok(Unit)
                }
                lower.endsWith(".zip") -> {
                    unknownMembers += UnknownArchiveMember(member.normalizedPath, member.sha256, member.bytes.size.toLong(), "QUARANTINED_UNKNOWN_NESTED_ZIP")
                    DomainResult.Ok(Unit)
                }
                else -> {
                    unknownMembers += UnknownArchiveMember(member.normalizedPath, member.sha256, member.bytes.size.toLong(), "UNRECOGNIZED_ARCHIVE_MEMBER")
                    DomainResult.Ok(Unit)
                }
            }
        }

        val scanRes = SafeZip.readEntries(ByteArrayInputStream(bytes), limits, budget) { m -> handleEntry(m, depth = 1) }
        if (scanRes is DomainResult.Err) return scanRes

        return DomainResult.Ok(
            ScannedFuelioArchive(
                sourceHash = sourceHash,
                isZip = true,
                csvFiles = csvFiles,
                mediaAssets = mediaAssets,
                gpxCandidates = gpxCandidates,
                unknownMembers = unknownMembers,
                routeTracks = routeTracks,
            )
        )
    }

    /** Decodes Google Encoded Polyline into a synthetic [GpxTrack] (1e-5 degree precision). */
    fun decodeEncodedPolyline(encoded: String): GpxTrack? {
        if (encoded.isEmpty()) return null
        val points = mutableListOf<GpxPoint>()
        var index = 0
        var lat = 0
        var lon = 0
        try {
            while (index < encoded.length) {
                var shift = 0
                var result = 0
                var b: Int
                do {
                    if (index >= encoded.length) return null
                    b = encoded[index++].code - 63
                    if (b < 0) return null
                    result = result or ((b and 0x1f) shl shift)
                    shift += 5
                } while (b >= 0x20)
                val dLat = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
                lat += dLat

                shift = 0
                result = 0
                do {
                    if (index >= encoded.length) return null
                    b = encoded[index++].code - 63
                    if (b < 0) return null
                    result = result or ((b and 0x1f) shl shift)
                    shift += 5
                } while (b >= 0x20)
                val dLon = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
                lon += dLon

                val latDeg = lat / 1e5
                val lonDeg = lon / 1e5
                if (latDeg !in -90.0..90.0 || lonDeg !in -180.0..180.0) return null
                points += GpxPoint(0, latDeg, lonDeg, null, null)
            }
        } catch (_: Exception) {
            return null
        }
        if (points.isEmpty()) return null
        val distM = computeTrackDistanceM(points)
        return GpxTrack(name = null, points = points, segmentCount = 1, distanceM = distM, startTime = null, endTime = null, durationMs = null, hasMissingTimestamps = true)
    }

    /** Parses Fuelio per-route telemetry CSV (`epochMs,lat,lon,speed,bearing,alt,acc`). */
    fun parseRouteTelemetryCsv(csvText: String): GpxTrack? {
        val points = mutableListOf<GpxPoint>()
        for (line in csvText.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(',')
            if (parts.size < 3) continue
            val epochMs = parts[0].trim().toLongOrNull()
            val lat = parts[1].trim().toDoubleOrNull() ?: continue
            val lon = parts[2].trim().toDoubleOrNull() ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            if (abs(lat) < 1e-9 && abs(lon) < 1e-9) continue
            val alt = parts.getOrNull(5)?.trim()?.toDoubleOrNull()
            val time = epochMs?.takeIf { it > 0L }?.let { Instant.ofEpochMilli(it) }
            points += GpxPoint(0, lat, lon, alt, time)
        }
        if (points.isEmpty()) return null
        val times = points.mapNotNull { it.time }
        val start = times.minOrNull()
        val end = times.maxOrNull()
        val missingTimes = times.size < points.size
        val duration = if (start != null && end != null && !missingTimes) (end.toEpochMilli() - start.toEpochMilli()).coerceAtLeast(0L) else null
        return GpxTrack(
            name = null,
            points = points,
            segmentCount = 1,
            distanceM = computeTrackDistanceM(points),
            startTime = start,
            endTime = end,
            durationMs = duration,
            hasMissingTimestamps = missingTimes,
        )
    }

    private fun computeTrackDistanceM(points: List<GpxPoint>): Double {
        var dist = 0.0
        for (i in 0 until points.size - 1) {
            dist += Geo.haversine(GeoPoint(points[i].latitude, points[i].longitude), GeoPoint(points[i + 1].latitude, points[i + 1].longitude))
        }
        return dist
    }

    private fun decodeStrictUtf8OrNull(bytes: ByteArray): String? = try {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) {
        null
    }

    fun detectImageMime(bytes: ByteArray): String? = when {
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "image/png"
        bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "image/webp"
        bytes.size >= 6 &&
            bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() -> "image/gif"
        else -> null
    }
}
