package com.pvl.domain.gpx

import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.Geo
import com.pvl.domain.GeoPoint
import com.pvl.domain.archive.readUpTo
import com.pvl.domain.csv.CsvParser
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.Writer
import java.time.Instant
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class GpxPoint(
    val segmentNo: Int,
    val latitude: Double,
    val longitude: Double,
    val elevationM: Double?,
    val time: Instant?,
    val extensionsRaw: String? = null,
)

data class GpxTrack(
    val name: String?,
    val points: List<GpxPoint>,
    val segmentCount: Int,
    val distanceM: Double,
    val startTime: Instant?,
    val endTime: Instant?,
    val durationMs: Long?,
    val hasMissingTimestamps: Boolean,
)

/**
 * Safe GPX 1.1 parser and exporter (SRS §3/FR-14/FR-22).
 * Rejects DOCTYPE/ENTITY declarations before XML parsing and configures secure XML parser flags.
 */
object GpxCodec {
    private const val MAX_GPX_BYTES = 50 * 1024 * 1024 // 50 MB
    private val declaredEncoding = Regex("""<\?xml[^>]*?encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    /** Encodings that write "<!DOCTYPE" as plain letters. Others, such as UTF-7, could hide it. */
    private val asciiCompatible = Regex("(UTF-?(8|16|32)|(US-)?ASCII|ISO-?8859|windows-125).*", RegexOption.IGNORE_CASE)

    fun parse(input: InputStream, maxBytes: Int = MAX_GPX_BYTES): DomainResult<GpxTrack> {
        val raw = input.readUpTo(maxBytes + 1)
        if (raw.size > maxBytes) return DomainResult.Err(DomainError.CorruptArchive("GPX exceeds maximum size"))
        if (declaresEntities(raw)) {
            return DomainResult.Err(DomainError.CorruptArchive("GPX contains forbidden DOCTYPE or ENTITY declaration"))
        }

        val doc = try {
            val dbf = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                setFeatureSafe(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                setFeatureSafe("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeatureSafe("http://xml.org/sax/features/external-general-entities", false)
                setFeatureSafe("http://xml.org/sax/features/external-parameter-entities", false)
                setFeatureSafe("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            dbf.newDocumentBuilder().parse(ByteArrayInputStream(raw))
        } catch (e: Exception) {
            return DomainResult.Err(DomainError.CorruptArchive("Malformed GPX XML: ${e.message ?: "parse error"}"))
        }

        val root = doc.documentElement
        if (root == null || root.localName != "gpx" && root.nodeName != "gpx") {
            return DomainResult.Err(DomainError.CorruptArchive("Root element is not <gpx>"))
        }

        var trackName: String? = null
        val points = mutableListOf<GpxPoint>()
        var segmentNo = 0

        val trks = root.childElements("trk")
        for (trk in trks) {
            if (trackName == null) trackName = trk.firstChildText("name")?.trim()?.ifEmpty { null }
            val segs = trk.childElements("trkseg")
            for (seg in segs) {
                val pts = seg.childElements("trkpt")
                for (pt in pts) {
                    val lat = pt.getAttribute("lat").toDoubleOrNull()
                    val lon = pt.getAttribute("lon").toDoubleOrNull()
                    if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                        return DomainResult.Err(DomainError.CorruptArchive("Invalid GPX trackpoint coordinates"))
                    }
                    val ele = pt.firstChildText("ele")?.trim()?.toDoubleOrNull()
                    val timeRaw = pt.firstChildText("time")?.trim()?.ifEmpty { null }
                    val instant = if (timeRaw != null) {
                        try { Instant.parse(timeRaw) } catch (_: Exception) {
                            return DomainResult.Err(DomainError.CorruptArchive("Invalid GPX timestamp: $timeRaw"))
                        }
                    } else null
                    val ext = pt.childElements("extensions").firstOrNull()?.textContent?.trim()?.ifEmpty { null }
                    points += GpxPoint(segmentNo, lat, lon, ele, instant, ext)
                }
                segmentNo++
            }
        }

        // Compute distance only within each segment; never bridge across <trkseg> gaps.
        var distM = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            if (a.segmentNo == b.segmentNo) {
                distM += Geo.haversine(GeoPoint(a.latitude, a.longitude), GeoPoint(b.latitude, b.longitude))
            }
        }

        val times = points.mapNotNull { it.time }
        val missingTimes = points.isNotEmpty() && times.size < points.size
        val start = times.minOrNull()
        val end = times.maxOrNull()
        val duration = if (start != null && end != null && !missingTimes) (end.toEpochMilli() - start.toEpochMilli()).coerceAtLeast(0L) else null

        return DomainResult.Ok(
            GpxTrack(
                name = trackName,
                points = points,
                segmentCount = segmentNo,
                distanceM = distM,
                startTime = start,
                endTime = end,
                durationMs = duration,
                hasMissingTimestamps = missingTimes,
            )
        )
    }

    /**
     * Android's XML parser has no switch to refuse a DOCTYPE, and expanding its entities can use up all memory.
     * The NUL bytes are dropped because UTF-16 and UTF-32 put them between the letters, which would hide it.
     */
    private fun declaresEntities(raw: ByteArray): Boolean {
        val text = raw.toString(Charsets.ISO_8859_1).replace("\u0000", "")
        val encoding = declaredEncoding.find(text.take(200))?.groupValues?.get(1)
        if (encoding != null && !asciiCompatible.matches(encoding)) return true
        return text.contains("<!DOCTYPE", ignoreCase = true) || text.contains("<!ENTITY", ignoreCase = true)
    }

    fun write(name: String, points: List<GpxPoint>, writer: Writer) {
        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        writer.write("<gpx version=\"1.1\" creator=\"PersonalVehicleLedger\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        writer.write("  <trk>\n")
        writer.write("    <name>${escapeXml(name)}</name>\n")
        val grouped = points.groupBy { it.segmentNo }.toSortedMap()
        for ((_, segPts) in grouped) {
            writer.write("    <trkseg>\n")
            for (p in segPts) {
                writer.write("      <trkpt lat=\"${p.latitude}\" lon=\"${p.longitude}\">")
                if (p.elevationM != null) writer.write("<ele>${p.elevationM}</ele>")
                if (p.time != null) writer.write("<time>${p.time}</time>")
                writer.write("</trkpt>\n")
            }
            writer.write("    </trkseg>\n")
        }
        writer.write("  </trk>\n")
        writer.write("</gpx>\n")
        writer.flush()
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun DocumentBuilderFactory.setFeatureSafe(name: String, value: Boolean) {
        try { setFeature(name, value) } catch (_: Exception) { /* Android XML parser may omit Xerces-only flags */ }
    }

    private fun Element.childElements(localName: String): List<Element> {
        val list = mutableListOf<Element>()
        val children = childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val e = n as Element
                if (e.localName == localName || e.nodeName == localName) list += e
            }
        }
        return list
    }

    private fun Element.firstChildText(localName: String): String? =
        childElements(localName).firstOrNull()?.textContent

    /** Exports trip points as RFC 4180 CSV with safe quoting. */
    fun writePointsCsv(points: List<GpxPoint>, writer: Writer, spreadsheetSafe: Boolean = false) {
        writer.write(CsvParser.line(listOf("segment", "latitude", "longitude", "elevation_m", "time_utc"), spreadsheetSafe))
        for (p in points) {
            writer.write(
                CsvParser.line(
                    listOf(
                        p.segmentNo.toString(),
                        p.latitude.toString(),
                        p.longitude.toString(),
                        p.elevationM?.toString() ?: "",
                        p.time?.toString() ?: "",
                    ),
                    spreadsheetSafe
                )
            )
        }
        writer.flush()
    }
}
