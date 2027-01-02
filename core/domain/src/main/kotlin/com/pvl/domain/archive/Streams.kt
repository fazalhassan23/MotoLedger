package com.pvl.domain.archive

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Reads at most [limit] bytes. `InputStream.readNBytes` does this too, but Android only has it since 13. */
internal fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(minOf(limit, 16 * 1024))
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
