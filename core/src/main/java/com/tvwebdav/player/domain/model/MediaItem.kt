package com.tvwebdav.player.domain.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MediaType {
    FOLDER,
    VIDEO,
    AUDIO,
    IMAGE,
    OTHER
}

data class MediaItem(
    val path: String,
    val fullUrl: String,
    val name: String,
    val type: MediaType,
    val sizeBytes: Long = 0L,
    val lastModifiedMillis: Long = 0L,
    val mimeType: String? = null
) {
    val extension: String
        get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    val displayNameWithoutExt: String
        get() = if (type == MediaType.FOLDER) name else name.substringBeforeLast('.', name)

    val isLosslessAudio: Boolean
        get() = type == MediaType.AUDIO && extension in LOSSLESS_AUDIO_EXTENSIONS

    companion object {
        private val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm",
            "m4v", "ts", "m2ts", "mts", "3gp", "mpg", "mpeg", "rmvb", "ogv"
        )

        private val AUDIO_EXTENSIONS = setOf(
            // Common formats
            "mp3", "aac", "m4a", "ogg", "oga", "opus", "amr", "mp2", "weba", "mka",
            // Common lossless / hi-res & surround audio formats
            "flac", "wav", "alac", "ac3", "eac3", "dts"
        )

        private val LOSSLESS_AUDIO_EXTENSIONS = setOf(
            "flac", "wav", "alac"
        )

        private val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif", "avif"
        )

        fun detectType(name: String, isCollection: Boolean, mimeType: String?): MediaType {
            if (isCollection) return MediaType.FOLDER
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext in VIDEO_EXTENSIONS) return MediaType.VIDEO
            if (ext in AUDIO_EXTENSIONS) return MediaType.AUDIO
            if (ext in IMAGE_EXTENSIONS) return MediaType.IMAGE
            val mime = mimeType?.lowercase(Locale.ROOT).orEmpty()
            return when {
                mime.startsWith("video/") -> MediaType.VIDEO
                mime.startsWith("audio/") -> MediaType.AUDIO
                mime.startsWith("image/") -> MediaType.IMAGE
                else -> MediaType.OTHER
            }
        }
    }
}

data class WatchProgress(
    val serverId: Long,
    val itemPath: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMillis: Long
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val isNearlyFinished: Boolean
        get() = durationMs > 0L && (durationMs - positionMs) <= 15_000L && progressFraction >= 0.95f
}

object MediaFormatters {
    private val dateFormatter = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "--"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatDateTime(epochMillis: Long): String {
        if (epochMillis <= 0L) return "--"
        return dateFormatter.get()?.format(Date(epochMillis)) ?: "--"
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "00:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
