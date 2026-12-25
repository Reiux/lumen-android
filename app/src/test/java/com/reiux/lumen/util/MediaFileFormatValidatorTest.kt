package com.reiux.lumen.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaFileFormatValidatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun rejectsMisnamedNonMediaFilesBeforeUpload() {
        val fakePdf = File(tempFolder.root, "1767618692711.jpg").apply {
            writeBytes("%PDF-1.7\n%\u00E2\u00E3\u00CF\u00D3\n8 0 obj\n".toByteArray(Charsets.ISO_8859_1))
        }
        assertEquals("PDF document", MediaFileFormatValidator.detectNonMediaKind(fakePdf))

        assertEquals(
            "HTML web page",
            MediaFileFormatValidator.detectNonMediaKindFromHeader("  <!DOCTYPE html><html>".toByteArray())
        )
        assertEquals(
            "XML/SVG document",
            MediaFileFormatValidator.detectNonMediaKindFromHeader("<?xml version=\"1.0\"?><svg/>".toByteArray())
        )
        assertEquals(
            "ZIP/Office archive",
            MediaFileFormatValidator.detectNonMediaKindFromHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00))
        )
        assertEquals(
            "JSON/text file",
            MediaFileFormatValidator.detectNonMediaKindFromHeader("{\"error\":\"not an image\"}".toByteArray())
        )
        assertEquals(
            "audio file",
            MediaFileFormatValidator.detectNonMediaKindFromHeader("ID3\u0003\u0000\u0000\u0000".toByteArray())
        )
    }

    @Test
    fun allowsRealPhotoVideoAndRawHeadersThrough() {
        // JPEG
        assertNull(
            MediaFileFormatValidator.detectNonMediaKindFromHeader(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x00, 0x18)
            )
        )
        // PNG
        assertNull(
            MediaFileFormatValidator.detectNonMediaKindFromHeader(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            )
        )
        // MP4 / HEIC (ISO BMFF ftyp)
        assertNull(
            MediaFileFormatValidator.detectNonMediaKindFromHeader(
                byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x68, 0x65, 0x69, 0x63)
            )
        )
        // TIFF / DNG / CR2 RAW (little-endian II*\0)
        assertNull(
            MediaFileFormatValidator.detectNonMediaKindFromHeader(
                byteArrayOf(0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00)
            )
        )
        // WEBP (RIFF....WEBP)
        assertNull(
            MediaFileFormatValidator.detectNonMediaKindFromHeader("RIFF\u0024\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1))
        )
    }
}
