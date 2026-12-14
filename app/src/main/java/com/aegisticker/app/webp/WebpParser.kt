package com.aegisticker.app.webp

import java.io.ByteArrayOutputStream

/**
 * A single chunk inside a RIFF/WEBP container. [data] holds the raw payload
 * (without the 4-byte fourcc, 4-byte size, or padding byte).
 */
data class WebpChunk(
    val fourcc: String,
    val data: ByteArray
)

/**
 * Pure-Kotlin helpers for reading and writing the WebP container format.
 * No Android classes, so these are fully unit-testable on the JVM.
 */
object WebpParser {

    fun readUInt32LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    fun writeUInt32LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 24) and 0xFF)
    }

    fun readUInt24LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)

    fun writeUInt24LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
    }

    fun isWebp(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(Charsets.US_ASCII)) &&
            bytes.copyOfRange(8, 12).contentEquals("WEBP".toByteArray(Charsets.US_ASCII))
    }

    fun isPng(bytes: ByteArray): Boolean {
        val magic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        return bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(magic)
    }

    /**
     * Parse all top-level chunks from a WebP container (skipping the RIFF
     * header). Chunk payloads are copied out; padding bytes are skipped.
     */
    fun parseChunks(bytes: ByteArray): List<WebpChunk> {
        require(isWebp(bytes)) { "Not a valid WebP file" }
        val chunks = mutableListOf<WebpChunk>()
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val fourcc = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = readUInt32LE(bytes, offset + 4)
            val dataStart = offset + 8
            if (dataStart + size > bytes.size) break
            chunks.add(WebpChunk(fourcc, bytes.copyOfRange(dataStart, dataStart + size)))
            offset = dataStart + size + (size and 1) // RIFF chunks are padded to even
        }
        return chunks
    }

    fun chunkData(chunks: List<WebpChunk>, fourcc: String): ByteArray? =
        chunks.firstOrNull { it.fourcc == fourcc }?.data

    /** True if the WebP contains an animation (ANIM + ANMF chunks). */
    fun isAnimated(bytes: ByteArray): Boolean {
        if (!isWebp(bytes)) return false
        return parseChunks(bytes).any { it.fourcc == "ANIM" || it.fourcc == "ANMF" }
    }

    /**
     * Best-effort extraction of the canvas/frame dimensions. Supports VP8X
     * (extended canvas), VP8 (lossy frame) and VP8L (lossless frame) headers.
     */
    fun dimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (!isWebp(bytes)) return null
        val chunks = parseChunks(bytes)

        chunkData(chunks, "VP8X")?.let { vp8x ->
            if (vp8x.size >= 10) {
                return readUInt24LE(vp8x, 4) + 1 to readUInt24LE(vp8x, 7) + 1
            }
        }
        chunkData(chunks, "VP8 ")?.let { vp8 ->
            if (vp8.size >= 10) {
                val w = (vp8[6].toInt() and 0xFF) or ((vp8[7].toInt() and 0x3F) shl 8)
                val h = (vp8[8].toInt() and 0xFF) or ((vp8[9].toInt() and 0x3F) shl 8)
                return w to h
            }
        }
        chunkData(chunks, "VP8L")?.let { vp8l ->
            if (vp8l.size >= 5) {
                val value = (vp8l[1].toInt() and 0xFF) or
                    ((vp8l[2].toInt() and 0xFF) shl 8) or
                    ((vp8l[3].toInt() and 0xFF) shl 16) or
                    ((vp8l[4].toInt() and 0xFF) shl 24)
                return (value and 0x3FFF) + 1 to ((value shr 14) and 0x3FFF) + 1
            }
        }
        return null
    }
}
