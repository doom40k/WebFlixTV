package com.tvwebdav.player.data.image

import com.tvwebdav.player.domain.model.WebDavServer
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Strongly-typed Coil model carrying server credentials context and decoding policy.
 */
data class WebDavImageModel(
    val server: WebDavServer,
    val url: String,
    val lastModifiedMillis: Long,
    val isThumbnail: Boolean,
    val targetWidthPx: Int = if (isThumbnail) 360 else 1920,
    val targetHeightPx: Int = if (isThumbnail) 202 else 1080
) {
    fun cacheKey(): String {
        val mode = if (isThumbnail) "thumb" else "full"
        return "${server.id}|$mode|${targetWidthPx}x${targetHeightPx}|$lastModifiedMillis|$url"
    }
}

/**
 * Manages compact downsampled JPEG thumbnails on disk (20-40KB each) so browsing
 * thousands of 10MB+ WebDAV originals uses minimal TV flash storage and zero redundant downloads.
 */
class ThumbnailDiskCacheManager(
    cacheDir: File,
    private val maxBytes: Long = 256L * 1024L * 1024L
) {
    private val rootDir = File(cacheDir, "tv_thumbs").apply { mkdirs() }
    private val trimLock = ReentrantLock()
    @Volatile
    private var writesSinceLastTrim = 0

    fun getFile(cacheKey: String): File {
        return File(rootDir, "${sha256(cacheKey)}.jpg")
    }

    fun touch(file: File) {
        runCatching { file.setLastModified(System.currentTimeMillis()) }
    }

    fun recordWriteAndMaybeTrim() {
        val count = ++writesSinceLastTrim
        if (count >= 40) {
            writesSinceLastTrim = 0
            trimIfNeeded()
        }
    }

    fun trimIfNeeded() {
        trimLock.withLock {
            val files = rootDir.listFiles()?.filter { it.isFile } ?: return
            var totalSize = files.sumOf { it.length() }
            if (totalSize <= maxBytes) return

            // Evict least-recently-used thumbnails down to 80% of cap
            val targetSize = (maxBytes * 0.8).toLong()
            val sortedOldestFirst = files.sortedBy { it.lastModified() }
            for (file in sortedOldestFirst) {
                if (totalSize <= targetSize) break
                val size = file.length()
                if (file.delete()) {
                    totalSize -= size
                }
            }
        }
    }

    fun clearAll() {
        trimLock.withLock {
            rootDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
