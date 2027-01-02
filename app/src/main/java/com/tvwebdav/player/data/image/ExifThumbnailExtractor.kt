package com.tvwebdav.player.data.image

/**
 * Result of scanning a JPEG header's EXIF APP1 segment.
 *
 * @property thumbnailBytes Embedded EXIF JPEG thumbnail bytes (IFD1), if present and valid.
 * @property orientation EXIF orientation tag (1..8) from IFD0, defaulting to 1 (normal).
 */
data class ExifHeaderInfo(
    val thumbnailBytes: ByteArray?,
    val orientation: Int = 1
) {
    val rotationDegrees: Int
        get() = when (orientation) {
            6 -> 90
            3 -> 180
            8 -> 270
            else -> 0
        }
}

/**
 * Zero-dependency JPEG EXIF APP1 parser that extracts embedded IFD1 JPEG thumbnails
 * and IFD0 orientation directly from the first ~192KB of a 20MB-40MB camera photo.
 *
 * Avoids downloading tens of megabytes just to render a 360x202 Android TV poster card.
 */
object ExifThumbnailExtractor {

    private const val TAG_ORIENTATION = 0x0112
    private const val TAG_JPEG_INTERCHANGE_FORMAT = 0x0201
    private const val TAG_JPEG_INTERCHANGE_FORMAT_LENGTH = 0x0202

    fun extract(headerBytes: ByteArray, length: Int = headerBytes.size): ExifHeaderInfo {
        val size = length.coerceAtMost(headerBytes.size)
        if (size < 16) return ExifHeaderInfo(null, 1)

        // Must begin with JPEG SOI marker (0xFF 0xD8)
        if (u8(headerBytes, 0) != 0xFF || u8(headerBytes, 1) != 0xD8) {
            return ExifHeaderInfo(null, 1)
        }

        var pos = 2
        while (pos + 4 <= size) {
            // Find marker prefix 0xFF
            if (u8(headerBytes, pos) != 0xFF) break
            while (pos < size && u8(headerBytes, pos) == 0xFF) pos++
            if (pos >= size) break

            val marker = u8(headerBytes, pos++)
            // Stop at Start of Scan (0xDA) or End of Image (0xD9)
            if (marker == 0xDA || marker == 0xD9) break
            // Standalone markers without length
            if (marker == 0x01 || marker in 0xD0..0xD7) continue

            if (pos + 2 > size) break
            val segmentLength = u16BE(headerBytes, pos)
            if (segmentLength < 2) break

            val segmentPayloadStart = pos + 2
            val segmentEnd = pos + segmentLength

            // APP1 marker (0xE1) carrying "Exif\0\0"
            if (marker == 0xE1 && segmentPayloadStart + 14 <= size) {
                if (isExifHeader(headerBytes, segmentPayloadStart)) {
                    val tiffStart = segmentPayloadStart + 6
                    val availableEnd = segmentEnd.coerceAtMost(size)
                    return parseTiff(headerBytes, tiffStart, availableEnd)
                }
            }

            if (segmentEnd > size) break
            pos = segmentEnd
        }

        return ExifHeaderInfo(null, 1)
    }

    private fun isExifHeader(buf: ByteArray, offset: Int): Boolean {
        return buf[offset] == 'E'.code.toByte() &&
            buf[offset + 1] == 'x'.code.toByte() &&
            buf[offset + 2] == 'i'.code.toByte() &&
            buf[offset + 3] == 'f'.code.toByte() &&
            buf[offset + 4] == 0.toByte() &&
            buf[offset + 5] == 0.toByte()
    }

    private fun parseTiff(buf: ByteArray, tiffStart: Int, limit: Int): ExifHeaderInfo {
        if (tiffStart + 8 > limit) return ExifHeaderInfo(null, 1)

        val littleEndian = when {
            buf[tiffStart] == 'I'.code.toByte() && buf[tiffStart + 1] == 'I'.code.toByte() -> true
            buf[tiffStart] == 'M'.code.toByte() && buf[tiffStart + 1] == 'M'.code.toByte() -> false
            else -> return ExifHeaderInfo(null, 1)
        }

        val magic = u16(buf, tiffStart + 2, littleEndian)
        if (magic != 0x002A) return ExifHeaderInfo(null, 1)

        val ifd0Rel = u32(buf, tiffStart + 4, littleEndian)
        if (ifd0Rel < 8L || tiffStart + ifd0Rel + 2 > limit) {
            return ExifHeaderInfo(null, 1)
        }

        val ifd0Pos = (tiffStart + ifd0Rel).toInt()
        val ifd0Count = u16(buf, ifd0Pos, littleEndian)
        var orientation = 1

        for (i in 0 until ifd0Count) {
            val entry = ifd0Pos + 2 + i * 12
            if (entry + 12 > limit) break
            val tag = u16(buf, entry, littleEndian)
            if (tag == TAG_ORIENTATION) {
                val type = u16(buf, entry + 2, littleEndian)
                if (type == 3) { // SHORT
                    orientation = u16(buf, entry + 8, littleEndian)
                }
            }
        }

        val nextIfdOffsetPos = ifd0Pos + 2 + ifd0Count * 12
        if (nextIfdOffsetPos + 4 > limit) {
            return ExifHeaderInfo(null, orientation)
        }

        val ifd1Rel = u32(buf, nextIfdOffsetPos, littleEndian)
        if (ifd1Rel <= 0L || tiffStart + ifd1Rel + 2 > limit) {
            return ExifHeaderInfo(null, orientation)
        }

        val ifd1Pos = (tiffStart + ifd1Rel).toInt()
        val ifd1Count = u16(buf, ifd1Pos, littleEndian)
        var thumbOffset = -1L
        var thumbLength = -1L

        for (i in 0 until ifd1Count) {
            val entry = ifd1Pos + 2 + i * 12
            if (entry + 12 > limit) break
            val tag = u16(buf, entry, littleEndian)
            val type = u16(buf, entry + 2, littleEndian)
            when (tag) {
                TAG_JPEG_INTERCHANGE_FORMAT -> thumbOffset = readIntValue(buf, entry + 8, type, littleEndian)
                TAG_JPEG_INTERCHANGE_FORMAT_LENGTH -> thumbLength = readIntValue(buf, entry + 8, type, littleEndian)
            }
        }

        if (thumbOffset > 0L && thumbLength in 256L..(192L * 1024L)) {
            val start = tiffStart + thumbOffset
            val end = start + thumbLength
            if (start >= tiffStart && end <= limit) {
                val s = start.toInt()
                val len = thumbLength.toInt()
                // Validate embedded thumbnail is a genuine JPEG stream (starts with FF D8)
                if (len >= 4 && u8(buf, s) == 0xFF && u8(buf, s + 1) == 0xD8) {
                    val thumbBytes = buf.copyOfRange(s, s + len)
                    return ExifHeaderInfo(thumbBytes, orientation)
                }
            }
        }

        return ExifHeaderInfo(null, orientation)
    }

    private fun readIntValue(buf: ByteArray, offset: Int, type: Int, littleEndian: Boolean): Long {
        return when (type) {
            3 -> u16(buf, offset, littleEndian).toLong() // SHORT
            4 -> u32(buf, offset, littleEndian)          // LONG
            else -> u32(buf, offset, littleEndian)
        }
    }

    private fun u8(buf: ByteArray, offset: Int): Int = buf[offset].toInt() and 0xFF

    private fun u16BE(buf: ByteArray, offset: Int): Int {
        return (u8(buf, offset) shl 8) or u8(buf, offset + 1)
    }

    private fun u16(buf: ByteArray, offset: Int, littleEndian: Boolean): Int {
        return if (littleEndian) {
            u8(buf, offset) or (u8(buf, offset + 1) shl 8)
        } else {
            (u8(buf, offset) shl 8) or u8(buf, offset + 1)
        }
    }

    private fun u32(buf: ByteArray, offset: Int, littleEndian: Boolean): Long {
        return if (littleEndian) {
            (u8(buf, offset).toLong()) or
                (u8(buf, offset + 1).toLong() shl 8) or
                (u8(buf, offset + 2).toLong() shl 16) or
                (u8(buf, offset + 3).toLong() shl 24)
        } else {
            (u8(buf, offset).toLong() shl 24) or
                (u8(buf, offset + 1).toLong() shl 16) or
                (u8(buf, offset + 2).toLong() shl 8) or
                (u8(buf, offset + 3).toLong())
        }
    }
}
