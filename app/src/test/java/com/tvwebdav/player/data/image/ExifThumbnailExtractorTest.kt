package com.tvwebdav.player.data.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class ExifThumbnailExtractorTest {

    @Test
    fun extractsLittleEndianExifThumbnailAndOrientation() {
        val fakeThumb = ByteArray(512) { idx ->
            when (idx) {
                0 -> 0xFF.toByte()
                1 -> 0xD8.toByte()
                510 -> 0xFF.toByte()
                511 -> 0xD9.toByte()
                else -> (idx and 0x7F).toByte()
            }
        }
        val jpegHeader = buildSyntheticExifJpeg(
            orientation = 6,
            thumbnail = fakeThumb
        )

        val info = ExifThumbnailExtractor.extract(jpegHeader)
        assertEquals(6, info.orientation)
        assertEquals(90, info.rotationDegrees)
        assertNotNull(info.thumbnailBytes)
        assertArrayEquals(fakeThumb, info.thumbnailBytes)
    }

    @Test
    fun returnsNullForNonJpegBytes() {
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val info = ExifThumbnailExtractor.extract(pngHeader)
        assertNull(info.thumbnailBytes)
        assertEquals(1, info.orientation)
    }

    private fun buildSyntheticExifJpeg(orientation: Int, thumbnail: ByteArray): ByteArray {
        val tiff = ByteArrayOutputStream()
        // TIFF Header (8 bytes): Little Endian "II", magic 42, IFD0 offset = 8
        tiff.write(byteArrayOf('I'.code.toByte(), 'I'.code.toByte()))
        writeU16LE(tiff, 0x002A)
        writeU32LE(tiff, 8)

        // IFD0 at offset 8: 1 entry (12 bytes) + count (2 bytes) + nextIFD (4 bytes) = 18 bytes -> IFD1 at 26
        writeU16LE(tiff, 1)
        writeU16LE(tiff, 0x0112) // Orientation
        writeU16LE(tiff, 3)      // SHORT
        writeU32LE(tiff, 1)
        writeU16LE(tiff, orientation)
        writeU16LE(tiff, 0)
        writeU32LE(tiff, 26)     // IFD1 offset

        // IFD1 at offset 26: 2 entries (24 bytes) + count (2 bytes) + nextIFD (4 bytes) = 30 bytes -> thumb at 56
        val thumbOffset = 56
        writeU16LE(tiff, 2)
        // Entry 1: JPEGInterchangeFormat (0x0201)
        writeU16LE(tiff, 0x0201)
        writeU16LE(tiff, 4) // LONG
        writeU32LE(tiff, 1)
        writeU32LE(tiff, thumbOffset)
        // Entry 2: JPEGInterchangeFormatLength (0x0202)
        writeU16LE(tiff, 0x0202)
        writeU16LE(tiff, 4) // LONG
        writeU32LE(tiff, 1)
        writeU32LE(tiff, thumbnail.size)
        writeU32LE(tiff, 0) // no next IFD

        // Thumbnail bytes at offset 56
        tiff.write(thumbnail)

        val tiffBytes = tiff.toByteArray()
        val app1Payload = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + tiffBytes

        val jpeg = ByteArrayOutputStream()
        // SOI
        jpeg.write(0xFF)
        jpeg.write(0xD8)
        // APP1
        jpeg.write(0xFF)
        jpeg.write(0xE1)
        val segLen = app1Payload.size + 2
        jpeg.write((segLen ushr 8) and 0xFF)
        jpeg.write(segLen and 0xFF)
        jpeg.write(app1Payload)
        // SOS
        jpeg.write(0xFF)
        jpeg.write(0xDA)
        return jpeg.toByteArray()
    }

    private fun writeU16LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun writeU32LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }
}
