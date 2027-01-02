package com.pvl.domain.backup

import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import com.pvl.domain.archive.SafeZip
import com.pvl.domain.archive.ZipLimits
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.SCrypt
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

const val NATIVE_SCHEMA_VERSION = 1

@Serializable
data class ArchiveEntryMeta(
    val path: String,
    val sha256: String,
    val byteLength: Long,
)

@Serializable
data class NativeManifest(
    val schemaVersion: Int = NATIVE_SCHEMA_VERSION,
    val appVersion: String,
    val exportedAt: String,
    val algorithmVersion: Int,
    val encrypted: Boolean,
    val counts: Map<String, Int>,
    val entries: List<ArchiveEntryMeta>,
)

/**
 * Authenticated encryption envelope for `.pvl.zip` backups (NFR-14 / SRS §7).
 * Uses BouncyCastle SCrypt (N=16384, r=8, p=5, dkLen=32) + JCA AES-256-GCM with random
 * 16-byte salt and 12-byte IV; the 36-byte header is bound as GCM AAD.
 */
object BackupCrypto {
    private val MAGIC = byteArrayOf('P'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val HEADER_LEN = 5 + SALT_LEN + IV_LEN + 3 // 36 bytes
    private const val SCRYPT_N = 16384
    private const val SCRYPT_R = 8
    private const val SCRYPT_P = 5 // Older backups have 1. The header says which.
    private const val MAX_SCRYPT_BYTES = 64L * 1024 * 1024
    private const val KEY_LEN = 32
    private const val TAG_BITS = 128

    fun encrypt(plaintext: ByteArray, password: String): ByteArray {
        val rng = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { rng.nextBytes(it) }
        val header = ByteBuffer.allocate(HEADER_LEN)
            .put(MAGIC)
            .put(salt)
            .put(iv)
            .put(14.toByte()) // log2(16384)
            .put(SCRYPT_R.toByte())
            .put(SCRYPT_P.toByte())
            .array()

        val key = SCrypt.generate(password.toByteArray(Charsets.UTF_8), salt, SCRYPT_N, SCRYPT_R, SCRYPT_P, KEY_LEN)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            val ct = cipher.doFinal(plaintext)
            return header + ct
        } finally {
            key.fill(0)
        }
    }

    fun decrypt(envelope: ByteArray, password: String): DomainResult<ByteArray> {
        if (envelope.size <= HEADER_LEN + 16) {
            return DomainResult.Err(DomainError.CorruptArchive("Encrypted payload is truncated"))
        }
        for (i in MAGIC.indices) {
            if (envelope[i] != MAGIC[i]) {
                return DomainResult.Err(DomainError.CorruptArchive("Unsupported encrypted backup header"))
            }
        }
        val header = envelope.copyOfRange(0, HEADER_LEN)
        val salt = envelope.copyOfRange(5, 5 + SALT_LEN)
        val iv = envelope.copyOfRange(5 + SALT_LEN, 5 + SALT_LEN + IV_LEN)
        val nLog2 = envelope[5 + SALT_LEN + IV_LEN].toInt() and 0xFF
        val r = envelope[5 + SALT_LEN + IV_LEN + 1].toInt() and 0xFF
        val p = envelope[5 + SALT_LEN + IV_LEN + 2].toInt() and 0xFF
        if (nLog2 !in 10..20 || r !in 1..32 || p !in 1..16) {
            return DomainResult.Err(DomainError.CorruptArchive("Unsupported KDF parameters"))
        }
        val n = 1 shl nLog2
        // The header comes from the file, and nothing vouches for it before the key exists.
        if (128L * n * r > MAX_SCRYPT_BYTES) {
            return DomainResult.Err(DomainError.CorruptArchive("Unsupported KDF parameters"))
        }
        val key = SCrypt.generate(password.toByteArray(Charsets.UTF_8), salt, n, r, p, KEY_LEN)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            DomainResult.Ok(cipher.doFinal(envelope, HEADER_LEN, envelope.size - HEADER_LEN))
        } catch (_: AEADBadTagException) {
            DomainResult.Err(DomainError.CorruptArchive("Wrong password or tampered encrypted backup"))
        } catch (e: Exception) {
            DomainResult.Err(DomainError.CorruptArchive("Decryption failed: ${e.message ?: "error"}"))
        } finally {
            key.fill(0)
        }
    }
}

data class NativeArchiveInspection(
    val manifest: NativeManifest,
    val isEncrypted: Boolean,
)

data class NativeArchiveContents(
    val manifest: NativeManifest,
    val files: Map<String, ByteArray>,
)

/**
 * `.pvl.zip` native archive codec (SRS §7 / FR-23):
 * - Unencrypted archives store `manifest.json` plus `data/` JSONL, `preferences.json`, and `media/` entries.
 * - Encrypted archives store an outer unencrypted `manifest.json` (`encrypted = true`, counts/hashes)
 *   plus `payload.enc` encrypted with [BackupCrypto] (wrapping the complete inner archive).
 */
object NativeArchiveCodec {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    fun write(
        output: OutputStream,
        appVersion: String,
        exportedAt: String,
        algorithmVersion: Int,
        counts: Map<String, Int>,
        files: Map<String, ByteArray>,
        password: String? = null,
    ): NativeManifest {
        val sortedFiles = files.toSortedMap()
        val innerEntries = sortedFiles.map { (path, data) ->
            ArchiveEntryMeta(path, SafeZip.sha256(data), data.size.toLong())
        }
        val innerManifest = NativeManifest(
            schemaVersion = NATIVE_SCHEMA_VERSION,
            appVersion = appVersion,
            exportedAt = exportedAt,
            algorithmVersion = algorithmVersion,
            encrypted = password != null,
            counts = counts,
            entries = innerEntries,
        )

        if (password == null) {
            writeZip(output, innerManifest, sortedFiles)
            return innerManifest
        }

        val innerBytes = ByteArrayOutputStream().use { baos ->
            writeZip(baos, innerManifest, sortedFiles)
            baos.toByteArray()
        }
        val encryptedBytes = BackupCrypto.encrypt(innerBytes, password)
        val outerManifest = NativeManifest(
            schemaVersion = NATIVE_SCHEMA_VERSION,
            appVersion = appVersion,
            exportedAt = exportedAt,
            algorithmVersion = algorithmVersion,
            encrypted = true,
            counts = counts,
            entries = listOf(ArchiveEntryMeta("payload.enc", SafeZip.sha256(encryptedBytes), encryptedBytes.size.toLong())),
        )
        writeZip(output, outerManifest, mapOf("payload.enc" to encryptedBytes))
        return outerManifest
    }

    private fun writeZip(output: OutputStream, manifest: NativeManifest, files: Map<String, ByteArray>) {
        val zos = ZipOutputStream(output)
        zos.putNextEntry(ZipEntry("manifest.json"))
        zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
        zos.closeEntry()
        for ((path, data) in files) {
            zos.putNextEntry(ZipEntry(path))
            zos.write(data)
            zos.closeEntry()
        }
        zos.finish()
        zos.flush()
    }

    fun inspect(input: InputStream, limits: ZipLimits = ZipLimits()): DomainResult<NativeArchiveInspection> {
        val parsed = readRawVerifiedZip(input, limits)
        if (parsed is DomainResult.Err) return parsed
        val (manifest, _) = (parsed as DomainResult.Ok).value
        return DomainResult.Ok(NativeArchiveInspection(manifest, manifest.encrypted))
    }

    fun read(input: InputStream, password: String? = null, limits: ZipLimits = ZipLimits()): DomainResult<NativeArchiveContents> {
        val outerRes = readRawVerifiedZip(input, limits)
        if (outerRes is DomainResult.Err) return outerRes
        val (outerManifest, outerFiles) = (outerRes as DomainResult.Ok).value
        if (!outerManifest.encrypted) {
            return DomainResult.Ok(NativeArchiveContents(outerManifest, outerFiles))
        }
        if (password.isNullOrEmpty()) {
            return DomainResult.Err(DomainError.Validation("password", "PASSWORD_REQUIRED", "Backup is encrypted"))
        }
        val enc = outerFiles["payload.enc"]
            ?: return DomainResult.Err(DomainError.CorruptArchive("Missing encrypted payload.enc"))
        val decRes = BackupCrypto.decrypt(enc, password)
        if (decRes is DomainResult.Err) return decRes
        val innerRes = readRawVerifiedZip(ByteArrayInputStream((decRes as DomainResult.Ok).value), limits)
        if (innerRes is DomainResult.Err) return innerRes
        val (innerManifest, innerFiles) = (innerRes as DomainResult.Ok).value
        return DomainResult.Ok(NativeArchiveContents(innerManifest, innerFiles))
    }

    private fun readRawVerifiedZip(
        input: InputStream,
        limits: ZipLimits,
    ): DomainResult<Pair<NativeManifest, Map<String, ByteArray>>> {
        val entries = LinkedHashMap<String, Pair<ByteArray, String>>()
        val readRes = SafeZip.readEntries(input, limits) { m ->
            entries[m.normalizedPath] = m.bytes to m.sha256
            DomainResult.Ok(Unit)
        }
        if (readRes is DomainResult.Err) return readRes

        val manifestPair = entries["manifest.json"]
            ?: return DomainResult.Err(DomainError.CorruptArchive("Missing manifest.json in .pvl.zip"))
        val manifest = try {
            json.decodeFromString<NativeManifest>(manifestPair.first.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            return DomainResult.Err(DomainError.CorruptArchive("Invalid manifest.json: ${e.message ?: "parse error"}"))
        }

        if (manifest.schemaVersion > NATIVE_SCHEMA_VERSION) {
            return DomainResult.Err(
                DomainError.UnsupportedCapability(
                    "Backup schema version ${manifest.schemaVersion} is newer than supported version $NATIVE_SCHEMA_VERSION"
                )
            )
        }
        if (manifest.schemaVersion < 1) {
            return DomainResult.Err(DomainError.CorruptArchive("Invalid schema version ${manifest.schemaVersion}"))
        }

        for (expected in manifest.entries) {
            val actual = entries[expected.path]
                ?: return DomainResult.Err(DomainError.CorruptArchive("Missing manifest entry: ${expected.path}"))
            if (actual.first.size.toLong() != expected.byteLength || actual.second != expected.sha256) {
                return DomainResult.Err(DomainError.CorruptArchive("Checksum mismatch for ${expected.path}"))
            }
        }

        val payloadFiles = entries.filterKeys { it != "manifest.json" }.mapValues { it.value.first }
        return DomainResult.Ok(manifest to payloadFiles)
    }
}
