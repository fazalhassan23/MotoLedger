package com.pvl.domain

import com.pvl.domain.archive.FuelioArchiveScanner
import com.pvl.domain.archive.ZipLimits
import com.pvl.domain.backup.BackupCrypto
import com.pvl.domain.gpx.GpxCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Files made to harm the app, such as a backup or a track that someone was sent. */
class HostileFileTest {
    private val gpx = """<gpx><trk><trkseg><trkpt lat="23.7" lon="90.4"/></trkseg></trk></gpx>"""

    private fun parse(xml: String, charset: Charset = Charsets.UTF_8) = GpxCodec.parse(ByteArrayInputStream(xml.toByteArray(charset)))

    @Test fun `a track can't hide entity declarations behind its encoding`() {
        val doctype = """<!DOCTYPE gpx [<!ENTITY a "aaaa">]>"""
        listOf(Charsets.UTF_8, Charsets.UTF_16, Charsets.UTF_16LE, Charsets.UTF_16BE, Charsets.UTF_32).forEach { charset ->
            assertTrue("$charset", parse(doctype + gpx, charset).isForbidden())
        }
        assertTrue(parse("""<?xml version="1.0" encoding="UTF-7"?>$gpx""").isForbidden())
    }

    @Test fun `tracks in ordinary encodings are still read`() {
        listOf(Charsets.UTF_8, Charsets.UTF_16, Charsets.ISO_8859_1).forEach { charset ->
            val track = parse("""<?xml version="1.0" encoding="${charset.name()}"?>$gpx""", charset)
            assertEquals("$charset", 1, (track as DomainResult.Ok).value.points.size)
        }
    }

    private fun DomainResult<*>.isForbidden() = this is DomainResult.Err && error.describe().contains("forbidden")

    @Test fun `a backup can't ask for more memory than a phone has`() {
        val envelope = BackupCrypto.encrypt("records".toByteArray(), "password")
        envelope[COST_OFFSET] = 20
        envelope[COST_OFFSET + 1] = 32
        val result = BackupCrypto.decrypt(envelope, "password")
        assertEquals(DomainError.CorruptArchive("Unsupported KDF parameters"), (result as DomainResult.Err).error)
    }

    @Test fun `backups say how their key was made, so older ones still open`() {
        val envelope = BackupCrypto.encrypt("records".toByteArray(), "password")
        assertEquals(listOf<Byte>(14, 8, 5), envelope.slice(COST_OFFSET..COST_OFFSET + 2))
        assertArrayEquals("records".toByteArray(), (BackupCrypto.decrypt(envelope, "password") as DomainResult.Ok).value)
    }

    @Test fun `zips inside a zip count towards one size limit`() {
        val nested = zip("a.txt" to ByteArray(40_000), "b.txt" to ByteArray(40_000))
        val archive = zip("pictures.data" to nested, "routes.data" to nested)
        val limits = ZipLimits(maxUncompressedBytes = 100_000)
        assertTrue(FuelioArchiveScanner.scanBytes("x.zip", archive, limits = limits) is DomainResult.Err)
        assertTrue(FuelioArchiveScanner.scanBytes("x.zip", archive, limits = limits.copy(maxUncompressedBytes = 200_000)) is DomainResult.Ok)
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
            }
        }
        return out.toByteArray()
    }

    private companion object {
        /** Where the envelope has log2(N), r and p, after the magic, salt and IV. */
        const val COST_OFFSET = 5 + 16 + 12
    }
}
