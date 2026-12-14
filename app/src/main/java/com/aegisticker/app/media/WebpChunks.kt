package com.aegisticker.app.media

import java.io.ByteArrayOutputStream

/**
 * Minimal WebP/RIFF container reader written in pure Kotlin (no Android, no native code).
 *
 * It is used to pull the encoded image chunks (VP8 / VP8L / ALPH) out of a static WebP
 * produced by `Bitmap.compress`, so that those chunks can be re-muxed into an animated
 * WebP by [AnimatedWebpEncoder]. It also exposes small helpers used by the pack validator.
 */
object WebpChunks {

    const val CHUNK_ALPH = "ALPH"
    const val CHUNK_VP8 = "VP8 "
    const val CHUNK_VP8L = "VP8L"
    const val CHUNK_VP8X = "VP8X"
    const val CHUNK_ANIM = "ANIM"
    const val CHUNK_ANMF = "ANMF"

    const val FLAG_ANIMATION = 0x02
    const val FLAG_ALPHA = 0x10

    private val IMAGE_CHUNK_IDS = setOf(CHUNK_ALPH, CHUNK_VP8, CHUNK_VP8L)

    class Chunk(val fourCC: String, val offset: Int, val payloadOffset: Int, val size: Int) {
        val payloadEnd: Int get() = payloadOffset + size
    }

    fun isWebp(data: ByteArray): Boolean =
        data.size >= 12 &&
            fourCC(data, 0) == "RIFF" &&
            fourCC(data, 8) == "WEBP"

    fun chunkList(data: ByteArray): List<Chunk> {
        if (!isWebp(data)) return emptyList()
        val chunks = ArrayList<Chunk>()
        var offset = 12
        while (offset + 8 <= data.size) {
            val size = readUInt32Le(data, offset + 4)
            if (size < 0 || offset + 8L + size > data.size) break
            chunks += Chunk(fourCC(data, offset), offset, offset + 8, size.toInt())
            offset += 8 + size.toInt() + (size.toInt() and 1)
        }
        return chunks
    }

    fun findChunk(data: ByteArray, id: String): Chunk? = chunkList(data).firstOrNull { it.fourCC == id }

    fun hasChunk(data: ByteArray, id: String): Boolean = findChunk(data, id) != null

    fun isAnimated(data: ByteArray): Boolean {
        val chunks = chunkList(data)
        if (chunks.any { it.fourCC == CHUNK_ANIM || it.fourCC == CHUNK_ANMF }) return true
        val vp8x = chunks.firstOrNull { it.fourCC == CHUNK_VP8X } ?: return false
        return vp8x.size >= 1 && (data[vp8x.payloadOffset].toInt() and FLAG_ANIMATION) != 0
    }

    fun containsAlpha(data: ByteArray): Boolean {
        val chunks = chunkList(data)
        if (chunks.any { it.fourCC == CHUNK_ALPH }) return true
        chunks.firstOrNull { it.fourCC == CHUNK_VP8X }?.let { vp8x ->
            if (vp8x.size >= 1) return (data[vp8x.payloadOffset].toInt() and FLAG_ALPHA) != 0
        }
        chunks.firstOrNull { it.fourCC == CHUNK_VP8L }?.let { vp8l ->
            if (vp8l.size >= 5) {
                // Byte 4 of the VP8L header holds the alpha hint in bit 4.
                return (data[vp8l.payloadOffset + 4].toInt() and 0x10) != 0
            }
        }
        return false
    }

    /**
     * Returns every VP8/VP8L/ALPH chunk of a static WebP, chunk headers and padding included.
     * Those bytes are exactly what an ANMF frame payload must contain.
     */
    fun extractImageChunks(staticWebp: ByteArray): ByteArray {
        require(isWebp(staticWebp)) { "Not a RIFF/WEBP file" }
        val out = ByteArrayOutputStream(staticWebp.size)
        var found = false
        for (chunk in chunkList(staticWebp)) {
            if (chunk.fourCC !in IMAGE_CHUNK_IDS) continue
            out.write(staticWebp, chunk.offset, 8 + chunk.size)
            if (chunk.size and 1 == 1) out.write(0)
            found = true
        }
        require(found) { "No VP8/VP8L image chunk found in the WebP file" }
        return out.toByteArray()
    }

    /** Wraps raw image chunks into a minimal static WebP so their header can be parsed. */
    fun wrapImageChunksAsStaticWebp(imageChunks: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(12 + imageChunks.size)
        out.writeAscii("RIFF")
        out.writeUInt32Le(4 + imageChunks.size)
        out.writeAscii("WEBP")
        out.write(imageChunks)
        return out.toByteArray()
    }

    /** Canvas dimensions encoded in a WebP bitstream, or null when they cannot be read. */
    fun imageDimensions(data: ByteArray): IntArray? {
        val chunks = chunkList(data)
        chunks.firstOrNull { it.fourCC == CHUNK_VP8X }?.let { vp8x ->
            if (vp8x.size >= 10) {
                return intArrayOf(
                    readUInt24Le(data, vp8x.payloadOffset + 4) + 1,
                    readUInt24Le(data, vp8x.payloadOffset + 7) + 1,
                )
            }
        }
        chunks.firstOrNull { it.fourCC == CHUNK_VP8 }?.let { vp8 ->
            val p = vp8.payloadOffset
            if (vp8.size >= 10 &&
                (data[p + 3].toInt() and 0xFF) == 0x9D &&
                (data[p + 4].toInt() and 0xFF) == 0x01 &&
                (data[p + 5].toInt() and 0xFF) == 0x2A
            ) {
                val width = (data[p + 6].toInt() and 0xFF) or ((data[p + 7].toInt() and 0x3F) shl 8)
                val height = (data[p + 8].toInt() and 0xFF) or ((data[p + 9].toInt() and 0x3F) shl 8)
                return intArrayOf(width, height)
            }
        }
        chunks.firstOrNull { it.fourCC == CHUNK_VP8L }?.let { vp8l ->
            val p = vp8l.payloadOffset
            if (vp8l.size >= 5 && (data[p].toInt() and 0xFF) == 0x2F) {
                val b1 = data[p + 1].toInt() and 0xFF
                val b2 = data[p + 2].toInt() and 0xFF
                val b3 = data[p + 3].toInt() and 0xFF
                val b4 = data[p + 4].toInt() and 0xFF
                val width = 1 + (b1 or ((b2 and 0x3F) shl 8))
                val height = 1 + (((b2 and 0xC0) shr 6) or (b3 shl 2) or ((b4 and 0x0F) shl 10))
                return intArrayOf(width, height)
            }
        }
        return null
    }

    // ---- little endian primitives -------------------------------------------------------

    internal fun readUInt32Le(data: ByteArray, offset: Int): Long =
        (data[offset].toLong() and 0xFF) or
            ((data[offset + 1].toLong() and 0xFF) shl 8) or
            ((data[offset + 2].toLong() and 0xFF) shl 16) or
            ((data[offset + 3].toLong() and 0xFF) shl 24)

    internal fun readUInt24Le(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16)

    internal fun fourCC(data: ByteArray, offset: Int): String {
        if (offset + 4 > data.size) return ""
        return String(
            byteArrayOf(data[offset], data[offset + 1], data[offset + 2], data[offset + 3]),
            Charsets.US_ASCII,
        )
    }
}

internal fun ByteArrayOutputStream.writeAscii(value: String) {
    write(value.toByteArray(Charsets.US_ASCII))
}

internal fun ByteArrayOutputStream.writeUInt32Le(value: Int) {
    write(value and 0xFF)
    write((value ushr 8) and 0xFF)
    write((value ushr 16) and 0xFF)
    write((value ushr 24) and 0xFF)
}

internal fun ByteArrayOutputStream.writeUInt24Le(value: Int) {
    write(value and 0xFF)
    write((value ushr 8) and 0xFF)
    write((value ushr 16) and 0xFF)
}
