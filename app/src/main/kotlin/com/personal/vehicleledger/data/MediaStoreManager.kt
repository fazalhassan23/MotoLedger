package com.personal.vehicleledger.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.personal.vehicleledger.data.db.MediaEntity
import com.pvl.domain.archive.SafeZip
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Manages durable app-private media storage (`filesDir/media/`), SHA-256 content addressing,
 * bounded thumbnails, and post-commit orphan cleanup.
 */
class MediaStoreManager(private val context: Context) {
    val mediaDir: File = File(context.filesDir, "media").apply { mkdirs() }
    val thumbDir: File = File(context.filesDir, "thumbs").apply { mkdirs() }
    val stagingDir: File = File(context.filesDir, "staging").apply { mkdirs() }

    /** Copies handed to other apps when the person shares a report or a picture. */
    val sharedDir: File = File(context.cacheDir, SHARED_DIR)
    private val thumbCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun resolveFile(relativePath: String): File {
        val safe = relativePath.substringAfterLast('/').substringAfterLast('\\')
        return File(mediaDir, safe)
    }

    fun writeMediaBytes(
        bytes: ByteArray,
        mimeType: String,
        originalFilename: String?,
        note: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): MediaEntity {
        val sha = SafeZip.sha256(bytes)
        val ext = when {
            mimeType.contains("png") -> "png"
            mimeType.contains("webp") -> "webp"
            mimeType.contains("gif") -> "gif"
            mimeType.contains("zip") -> "zip"
            else -> "jpg"
        }
        val id = UUID.randomUUID().toString()
        val rel = "$id.$ext"
        val dest = File(mediaDir, rel)
        FileOutputStream(dest).use { it.write(bytes) }
        return MediaEntity(
            id = id,
            relativePath = rel,
            sha256 = sha,
            byteLength = bytes.size.toLong(),
            mimeType = mimeType,
            originalFilename = originalFilename,
            note = note,
            createdMs = nowMs,
        )
    }

    fun importFromUri(uri: Uri, note: String? = null): MediaEntity? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val name = uri.lastPathSegment?.substringAfterLast('/')
        return writeMediaBytes(bytes, mime, name, note)
    }

    fun loadBoundedThumbnail(relativePath: String, maxDimPx: Int = 512): Bitmap? {
        val cacheKey = "$relativePath@$maxDimPx"
        thumbCache.get(cacheKey)?.let { return it }
        val file = resolveFile(relativePath)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (opts.outWidth / sample > maxDimPx || opts.outHeight / sample > maxDimPx) {
            sample *= 2
        }
        val loadOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, loadOpts)?.also { thumbCache.put(cacheKey, it) }
    }

    /** Scanned pictures and shared copies are only needed for a moment, but hold the same details as the records. */
    fun deleteTemporaryFiles(olderThanMs: Long = 0L) {
        val cutoff = System.currentTimeMillis() - olderThanMs
        listOf(stagingDir, sharedDir).flatMap { it.listFiles().orEmpty().toList() }
            .filter { it.lastModified() <= cutoff }
            .forEach { it.deleteRecursively() }
    }

    fun deleteFileIfExists(relativePath: String) {
        thumbCache.snapshot().keys.filter { it.startsWith("$relativePath@") }.forEach { thumbCache.remove(it) }
        val f = resolveFile(relativePath)
        if (f.exists()) f.delete()
    }

    companion object {
        /** Also named in res/xml/file_paths.xml. */
        const val SHARED_DIR = "shared"
    }
}
