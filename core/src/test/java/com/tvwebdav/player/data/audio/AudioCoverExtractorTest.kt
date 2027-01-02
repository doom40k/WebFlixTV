package com.tvwebdav.player.data.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class AudioCoverExtractorTest {

    private val fakeJpeg = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
        0x11, 0x22, 0x33, 0x44, 0xFF.toByte(), 0xD9.toByte()
    )

    private val fakePng = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52, 0xAA.toByte(), 0xBB.toByte()
    )

    @Test
    fun extractsEmbeddedFlacPictureBlock() {
        val flac = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.US_ASCII))
            // Block 0: STREAMINFO (type 0, length 4)
            write(0x00)
            write(byteArrayOf(0x00, 0x00, 0x04))
            write(byteArrayOf(1, 2, 3, 4))

            // Block 1 (last): PICTURE (type 6, isLast = 0x86)
            val picBlock = ByteArrayOutputStream().apply {
                writeUInt32BE(3) // Front Cover
                val mime = "image/jpeg".toByteArray(Charsets.US_ASCII)
                writeUInt32BE(mime.size)
                write(mime)
                writeUInt32BE(0) // empty description
                writeUInt32BE(500) // width
                writeUInt32BE(500) // height
                writeUInt32BE(24) // depth
                writeUInt32BE(0) // indexed colors
                writeUInt32BE(fakeJpeg.size)
                write(fakeJpeg)
            }.toByteArray()

            write(0x86)
            write(byteArrayOf((picBlock.size shr 16).toByte(), (picBlock.size shr 8).toByte(), picBlock.size.toByte()))
            write(picBlock)
        }.toByteArray()

        val extracted = AudioCoverExtractor.extractCoverBytes(flac)
        assertNotNull(extracted)
        assertArrayEquals(fakeJpeg, extracted)
    }

    @Test
    fun extractsId3v23ApicFrame() {
        val apicPayload = ByteArrayOutputStream().apply {
            write(0x00) // ISO-8859-1
            write("image/png".toByteArray(Charsets.US_ASCII))
            write(0x00) // null terminator
            write(0x03) // Front Cover
            write("Cover".toByteArray(Charsets.US_ASCII))
            write(0x00) // description terminator
            write(fakePng)
        }.toByteArray()

        val frame = ByteArrayOutputStream().apply {
            write("APIC".toByteArray(Charsets.US_ASCII))
            writeUInt32BE(apicPayload.size)
            write(byteArrayOf(0x00, 0x00)) // flags
            write(apicPayload)
        }.toByteArray()

        val mp3 = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.US_ASCII))
            write(byteArrayOf(0x03, 0x00, 0x00)) // v2.3, no flags
            writeSyncSafe(frame.size)
            write(frame)
            // Fake MP3 audio frames afterwards
            write(ByteArray(64))
        }.toByteArray()

        val extracted = AudioCoverExtractor.extractCoverBytes(mp3)
        assertNotNull(extracted)
        assertArrayEquals(fakePng, extracted)
    }

    @Test
    fun extractsMp4M4aCovrAtom() {
        val dataAtom = wrapBox("data", ByteArray(8) + fakeJpeg)
        val covrAtom = wrapBox("covr", dataAtom)
        val ilstAtom = wrapBox("ilst", covrAtom)
        val metaAtom = wrapBox("meta", ByteArray(4) + ilstAtom) // 4 bytes FullBox flags
        val udtaAtom = wrapBox("udta", metaAtom)
        val moovAtom = wrapBox("moov", udtaAtom)
        val ftypAtom = wrapBox("ftyp", "M4A ".toByteArray(Charsets.US_ASCII) + ByteArray(8))

        val m4a = ftypAtom + moovAtom + ByteArray(128)
        val extracted = AudioCoverExtractor.extractCoverBytes(m4a)
        assertNotNull(extracted)
        assertArrayEquals(fakeJpeg, extracted)
    }

    @Test
    fun returnsNullSafelyForPlainAudioWithoutArtwork() {
        val plainBytes = ByteArray(256) { it.toByte() }
        assertNull(AudioCoverExtractor.extractCoverBytes(plainBytes))
    }

    private fun wrapBox(type: String, content: ByteArray): ByteArray {
        val total = 8 + content.size
        return ByteArrayOutputStream(total).apply {
            writeUInt32BE(total)
            write(type.toByteArray(Charsets.US_ASCII))
            write(content)
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeUInt32BE(value: Int) {
        write((value ushr 24) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeSyncSafe(value: Int) {
        write((value ushr 21) and 0x7F)
        write((value ushr 14) and 0x7F)
        write((value ushr 7) and 0x7F)
        write(value and 0x7F)
    }
}
