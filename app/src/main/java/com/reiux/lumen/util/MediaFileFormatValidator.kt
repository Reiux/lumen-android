package com.reiux.lumen.util

import java.io.File
import java.io.FileInputStream
import java.io.IOException

/** Thrown when Google Photos rejects a file at commit time as unsupported or corrupted media. */
class MediaRejectedException(message: String) : IOException(message)

/**
 * Fast, denylist-based magic-byte sniffer that catches common non-media files masquerading
 * under a photo/video extension (e.g. a PDF saved as `.jpg`) before uploading a single byte.
 * Uses a strict denylist so exotic RAW camera formats and container variants are never blocked.
 */
object MediaFileFormatValidator {
    private const val HEADER_READ_BYTES = 64

    fun detectNonMediaKind(file: File): String? {
        val header = readHeaderBytes(file) ?: return null
        return detectNonMediaKindFromHeader(header)
    }

    internal fun detectNonMediaKindFromHeader(header: ByteArray): String? {
        if (header.size < 4) return null
        detectBinarySignature(header)?.let { return it }
        return detectTextDocumentSignature(header)
    }

    private fun readHeaderBytes(file: File): ByteArray? = try {
        FileInputStream(file).use { input ->
            val buf = ByteArray(HEADER_READ_BYTES)
            val read = input.read(buf)
            if (read <= 0) null else buf.copyOf(read)
        }
    } catch (_: Exception) {
        null
    }

    private fun detectBinarySignature(b: ByteArray): String? = when {
        startsWithAscii(b, "%PDF-") -> "PDF document"
        matchesBytes(b, 0x50, 0x4B, 0x03, 0x04) || matchesBytes(b, 0x50, 0x4B, 0x05, 0x06) ->
            "ZIP/Office archive"
        matchesBytes(b, 0x7F, 0x45, 0x4C, 0x46) -> "binary executable"
        startsWithAscii(b, "dex\n") -> "Android DEX file"
        startsWithAscii(b, "SQLite format 3") -> "SQLite database"
        startsWithAscii(b, "Rar!") -> "RAR archive"
        matchesBytes(b, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> "7-Zip archive"
        startsWithAscii(b, "OggS") || startsWithAscii(b, "fLaC") || startsWithAscii(b, "ID3") ->
            "audio file"
        else -> null
    }

    private fun detectTextDocumentSignature(b: ByteArray): String? {
        var offset = if (matchesBytes(b, 0xEF, 0xBB, 0xBF)) 3 else 0
        while (offset < b.size && isAsciiWhitespace(b[offset].toInt() and 0xFF)) {
            offset++
        }
        if (offset >= b.size) return null
        val trimmed = String(b, offset, b.size - offset, Charsets.ISO_8859_1)
        val lower = trimmed.lowercase()
        val isJsonStart = trimmed.startsWith("{") || trimmed.startsWith("[")
        return when {
            lower.startsWith("<!doctype") || lower.startsWith("<html") -> "HTML web page"
            lower.startsWith("<?xml") || lower.startsWith("<svg") -> "XML/SVG document"
            isJsonStart && isPrintableAsciiSlice(b, offset) -> "JSON/text file"
            else -> null
        }
    }

    private fun startsWithAscii(bytes: ByteArray, prefix: String): Boolean {
        if (bytes.size < prefix.length) return false
        for (i in prefix.indices) {
            if ((bytes[i].toInt() and 0xFF) != prefix[i].code) return false
        }
        return true
    }

    private fun matchesBytes(bytes: ByteArray, vararg expected: Int): Boolean {
        if (bytes.size < expected.size) return false
        for (i in expected.indices) {
            if ((bytes[i].toInt() and 0xFF) != expected[i]) return false
        }
        return true
    }

    private fun isAsciiWhitespace(v: Int): Boolean = v == 0x20 || v == 0x09 || v == 0x0A || v == 0x0D

    private fun isPrintableAsciiSlice(bytes: ByteArray, start: Int): Boolean {
        for (i in start until bytes.size) {
            val v = bytes[i].toInt() and 0xFF
            if (!isAsciiWhitespace(v) && v !in 0x20..0x7E) return false
        }
        return true
    }
}
