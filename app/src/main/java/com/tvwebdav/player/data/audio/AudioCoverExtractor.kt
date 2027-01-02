package com.tvwebdav.player.data.audio

/**
 * Zero-dependency binary parser that extracts embedded album cover art (JPEG/PNG/WebP)
 * from only the first few hundred kilobytes of large audio files (50MB-500MB FLAC/MP3/M4A/ALAC)
 * fetched via HTTP Range requests — eliminating full-file downloads when browsing music libraries.
 *
 * Supported embedded artwork containers:
 * - FLAC: METADATA_BLOCK_PICTURE (block type 6)
 * - MP3 / ID3v2: ID3v2.2 (PIC), ID3v2.3 & ID3v2.4 (APIC) including unsync & UTF-16 descriptions
 * - M4A / MP4 / ALAC: moov -> udta -> meta -> ilst -> covr -> data atom
 */
object AudioCoverExtractor {

    /**
     * Attempts to extract raw embedded image bytes (JPEG, PNG, or WebP) from [data][0..length).
     * Returns null safely if no complete cover image exists within the provided prefix.
     */
    fun extractCoverBytes(data: ByteArray, length: Int = data.size): ByteArray? {
        val len = minOf(length, data.size)
        if (len < 16) return null

        var flacStart = 0

        // 1. Check ID3v2 header (MP3, AAC, or ID3-wrapped FLAC)
        if (matchesAscii(data, 0, len, "ID3")) {
            val id3Cover = parseId3v2(data, len)
            if (id3Cover != null) return id3Cover
            if (len >= 10) {
                val tagSize = readSyncSafeInt(data, 6)
                flacStart = 10 + tagSize
            }
        }

        // 2. Check FLAC stream ("fLaC")
        if (flacStart + 8 <= len && matchesAscii(data, flacStart, len, "fLaC")) {
            val flacCover = parseFlac(data, flacStart + 4, len)
            if (flacCover != null) return flacCover
        }

        // 3. Check MP4 / M4A / ALAC ("ftyp" at offset 4)
        if (len >= 12 && matchesAscii(data, 4, len, "ftyp")) {
            val mp4Cover = parseMp4(data, 0, len, depth = 0)
            if (mp4Cover != null) return mp4Cover
        }

        return null
    }

    private fun parseFlac(data: ByteArray, startOffset: Int, len: Int): ByteArray? {
        var pos = startOffset
        var fallbackImage: ByteArray? = null

        while (pos + 4 <= len) {
            val header = data[pos].toInt() and 0xFF
            val isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val blockLength = readUInt24BE(data, pos + 1)
            val blockStart = pos + 4
            val blockEnd = blockStart + blockLength

            if (blockType == 6 && blockEnd <= len && blockLength > 32) {
                val parsed = parseFlacPictureBlock(data, blockStart, blockEnd)
                if (parsed != null) {
                    if (parsed.pictureType == 3) return parsed.bytes // Front Cover preferred
                    if (fallbackImage == null) fallbackImage = parsed.bytes
                }
            }

            if (isLast || blockEnd > len || blockLength < 0) break
            pos = blockEnd
        }

        return fallbackImage
    }

    private data class ParsedPicture(val pictureType: Int, val bytes: ByteArray)

    private fun parseFlacPictureBlock(data: ByteArray, start: Int, end: Int): ParsedPicture? {
        var pos = start
        if (pos + 8 > end) return null

        val pictureType = readUInt32BE(data, pos).toInt()
        pos += 4

        val mimeLen = readUInt32BE(data, pos).toInt()
        pos += 4
        if (mimeLen < 0 || pos + mimeLen + 4 > end) return null
        pos += mimeLen

        val descLen = readUInt32BE(data, pos).toInt()
        pos += 4
        if (descLen < 0 || pos + descLen + 20 > end) return null
        pos += descLen

        // Skip width (4), height (4), color depth (4), indexed colors (4)
        pos += 16
        val imageLen = readUInt32BE(data, pos).toInt()
        pos += 4

        if (imageLen <= 16 || pos + imageLen > end) return null
        if (!isSupportedImageHeader(data, pos, pos + imageLen)) return null

        return ParsedPicture(pictureType, data.copyOfRange(pos, pos + imageLen))
    }

    private fun parseId3v2(data: ByteArray, len: Int): ByteArray? {
        if (len < 10) return null
        val majorVersion = data[3].toInt() and 0xFF
        if (majorVersion !in 2..4) return null

        val tagFlags = data[5].toInt() and 0xFF
        val tagUnsync = (tagFlags and 0x80) != 0
        val hasExtendedHeader = (tagFlags and 0x40) != 0
        val tagSize = readSyncSafeInt(data, 6)
        val tagEnd = minOf(10 + tagSize, len)

        var pos = 10
        if (hasExtendedHeader && majorVersion >= 3 && pos + 4 <= tagEnd) {
            val extSize = if (majorVersion == 4) readSyncSafeInt(data, pos) else readUInt32BE(data, pos).toInt()
            pos += if (majorVersion == 4) extSize else (4 + extSize)
        }

        var fallbackImage: ByteArray? = null

        while (pos < tagEnd) {
            if (majorVersion == 2) {
                if (pos + 6 > tagEnd) break
                if (data[pos].toInt() == 0) break
                val frameId = asciiString(data, pos, 3)
                val frameSize = readUInt24BE(data, pos + 3)
                val payloadStart = pos + 6
                val payloadEnd = payloadStart + frameSize
                if (frameSize <= 0 || payloadEnd > tagEnd) break

                if (frameId == "PIC") {
                    val parsed = parseId3v22Pic(data, payloadStart, payloadEnd, tagUnsync)
                    if (parsed != null) {
                        if (parsed.pictureType == 3) return parsed.bytes
                        if (fallbackImage == null) fallbackImage = parsed.bytes
                    }
                }
                pos = payloadEnd
            } else {
                if (pos + 10 > tagEnd) break
                if (data[pos].toInt() == 0) break
                val frameId = asciiString(data, pos, 4)
                val rawSize = if (majorVersion == 4) {
                    readSyncSafeInt(data, pos + 4)
                } else {
                    readUInt32BE(data, pos + 4).toInt()
                }
                val frameFlags = readUInt16BE(data, pos + 8)
                val payloadStart = pos + 10
                val payloadEnd = payloadStart + rawSize
                if (rawSize <= 0 || payloadEnd > tagEnd) break

                if (frameId == "APIC") {
                    val frameUnsync = majorVersion == 4 && (frameFlags and 0x0002) != 0
                    val hasDataLengthIndicator = majorVersion == 4 && (frameFlags and 0x0001) != 0
                    val effectiveStart = if (hasDataLengthIndicator) payloadStart + 4 else payloadStart
                    if (effectiveStart < payloadEnd) {
                        val parsed = parseId3Apic(
                            data = data,
                            start = effectiveStart,
                            end = payloadEnd,
                            unsync = tagUnsync || frameUnsync
                        )
                        if (parsed != null) {
                            if (parsed.pictureType == 3) return parsed.bytes
                            if (fallbackImage == null) fallbackImage = parsed.bytes
                        }
                    }
                }
                pos = payloadEnd
            }
        }

        return fallbackImage
    }

    private fun parseId3Apic(data: ByteArray, start: Int, end: Int, unsync: Boolean): ParsedPicture? {
        val frameBytes = if (unsync) removeUnsync(data, start, end) else data.copyOfRange(start, end)
        if (frameBytes.size < 16) return null

        val encoding = frameBytes[0].toInt() and 0xFF
        var idx = 1
        // Skip null-terminated MIME string
        while (idx < frameBytes.size && frameBytes[idx].toInt() != 0) idx++
        idx++ // consume null terminator
        if (idx >= frameBytes.size) return null

        val pictureType = frameBytes[idx].toInt() and 0xFF
        idx++

        // Skip null-terminated description based on text encoding
        idx = skipNullTerminatedString(frameBytes, idx, encoding)
        if (idx < 0 || idx + 16 > frameBytes.size) return null

        if (!isSupportedImageHeader(frameBytes, idx, frameBytes.size)) return null
        return ParsedPicture(pictureType, frameBytes.copyOfRange(idx, frameBytes.size))
    }

    private fun parseId3v22Pic(data: ByteArray, start: Int, end: Int, unsync: Boolean): ParsedPicture? {
        val frameBytes = if (unsync) removeUnsync(data, start, end) else data.copyOfRange(start, end)
        if (frameBytes.size < 16) return null

        val encoding = frameBytes[0].toInt() and 0xFF
        // 3 bytes image format ("JPG", "PNG"), 1 byte picture type
        if (frameBytes.size < 6) return null
        val pictureType = frameBytes[4].toInt() and 0xFF
        val idx = skipNullTerminatedString(frameBytes, 5, encoding)
        if (idx < 0 || idx + 16 > frameBytes.size) return null

        if (!isSupportedImageHeader(frameBytes, idx, frameBytes.size)) return null
        return ParsedPicture(pictureType, frameBytes.copyOfRange(idx, frameBytes.size))
    }

    private fun skipNullTerminatedString(buf: ByteArray, start: Int, encoding: Int): Int {
        var idx = start
        val isUtf16 = encoding == 1 || encoding == 2
        if (isUtf16) {
            while (idx + 1 < buf.size) {
                if (buf[idx].toInt() == 0 && buf[idx + 1].toInt() == 0) {
                    return idx + 2
                }
                idx += 2
            }
            return -1
        } else {
            while (idx < buf.size) {
                if (buf[idx].toInt() == 0) return idx + 1
                idx++
            }
            return -1
        }
    }

    private fun removeUnsync(data: ByteArray, start: Int, end: Int): ByteArray {
        val out = ByteArray(end - start)
        var write = 0
        var i = start
        while (i < end) {
            val b = data[i]
            out[write++] = b
            if ((b.toInt() and 0xFF) == 0xFF && i + 1 < end && data[i + 1].toInt() == 0x00) {
                i += 2
            } else {
                i++
            }
        }
        return out.copyOf(write)
    }

    private fun parseMp4(data: ByteArray, start: Int, end: Int, depth: Int): ByteArray? {
        if (depth > 8) return null
        var pos = start

        while (pos + 8 <= end) {
            val rawSize = readUInt32BE(data, pos)
            val boxType = asciiString(data, pos + 4, 4)
            var headerSize = 8
            val boxSize: Long = when (rawSize) {
                0L -> (end - pos).toLong()
                1L -> {
                    if (pos + 16 > end) return null
                    headerSize = 16
                    readUInt64BE(data, pos + 8)
                }
                else -> rawSize
            }
            if (boxSize < headerSize) break

            val contentStart = pos + headerSize
            val clampedEnd = minOf(end.toLong(), pos.toLong() + boxSize).toInt()
            val isComplete = pos.toLong() + boxSize <= end.toLong()

            when (boxType) {
                "moov", "udta", "ilst", "covr" -> {
                    val found = parseMp4(data, contentStart, clampedEnd, depth + 1)
                    if (found != null) return found
                }
                "meta" -> {
                    // MP4 "meta" box is a FullBox with 4 bytes version+flags before child atoms
                    val childStart = contentStart + 4
                    if (childStart < clampedEnd) {
                        val found = parseMp4(data, childStart, clampedEnd, depth + 1)
                        if (found != null) return found
                    }
                }
                "data" -> {
                    // Inside covr -> data: 8-byte header (4 bytes type + 4 bytes locale) then raw image
                    val imgStart = contentStart + 8
                    if (isComplete && imgStart + 16 <= clampedEnd &&
                        isSupportedImageHeader(data, imgStart, clampedEnd)
                    ) {
                        return data.copyOfRange(imgStart, clampedEnd)
                    }
                }
            }

            if (!isComplete) break
            pos = clampedEnd
        }

        return null
    }

    private fun isSupportedImageHeader(data: ByteArray, start: Int, end: Int): Boolean {
        val len = end - start
        if (len < 12) return false
        val b0 = data[start].toInt() and 0xFF
        val b1 = data[start + 1].toInt() and 0xFF
        val b2 = data[start + 2].toInt() and 0xFF
        val b3 = data[start + 3].toInt() and 0xFF

        // JPEG: FF D8 FF
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
        // PNG: 89 50 4E 47
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
        // WebP: RIFF....WEBP
        if (matchesAscii(data, start, end, "RIFF") && matchesAscii(data, start + 8, end, "WEBP")) return true
        return false
    }

    private fun matchesAscii(data: ByteArray, offset: Int, len: Int, text: String): Boolean {
        if (offset < 0 || offset + text.length > len) return false
        for (i in text.indices) {
            if ((data[offset + i].toInt() and 0xFF) != text[i].code) return false
        }
        return true
    }

    private fun asciiString(data: ByteArray, offset: Int, length: Int): String {
        val chars = CharArray(length)
        for (i in 0 until length) {
            chars[i] = (data[offset + i].toInt() and 0xFF).toChar()
        }
        return String(chars)
    }

    private fun readSyncSafeInt(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)
    }

    private fun readUInt16BE(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or
            (data[offset + 1].toInt() and 0xFF)
    }

    private fun readUInt24BE(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 16) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            (data[offset + 2].toInt() and 0xFF)
    }

    private fun readUInt32BE(data: ByteArray, offset: Int): Long {
        return ((data[offset].toLong() and 0xFF) shl 24) or
            ((data[offset + 1].toLong() and 0xFF) shl 16) or
            ((data[offset + 2].toLong() and 0xFF) shl 8) or
            (data[offset + 3].toLong() and 0xFF)
    }

    private fun readUInt64BE(data: ByteArray, offset: Int): Long {
        return (readUInt32BE(data, offset) shl 32) or readUInt32BE(data, offset + 4)
    }
}
