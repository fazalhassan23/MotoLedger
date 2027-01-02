package com.pvl.domain.archive

import com.pvl.domain.DomainError
import com.pvl.domain.DomainResult
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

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
