package com.aegisticker.app.webp

import java.io.ByteArrayOutputStream

/**
 * One frame of an animated WebP. [chunks] are the image payload chunks that
 * must be embedded inside an ANMF chunk (ALPH + VP8 for lossy-with-alpha, or
 * VP8L for lossless).
 */
data class WebpFrame(
    val durationMs: Int,
    val chunks: List<WebpChunk>
)

/**
 * Pure-Kotlin animated WebP muxer. It wraps per-frame single-frame WebP
 * payloads (produced by `Bitmap.compress(WEBP, ...)`) into a standards
 * compliant RIFF/WEBP animation container with zero native code.
 *
 * Container layout produced:
 *   RIFF [size] WEBP
 *     VP8X  (animation flag, canvas size)
 *     ANIM  (background color, loop count)
 *     ANMF  (frame header + ALPH/VP8 sub-chunks)  [repeated per frame]
 */
object AnimatedWebpMuxer {

    const val FOURCC_RIFF = "RIFF"
    const val FOURCC_WEBP = "WEBP"
    const val FOURCC_VP8X = "VP8X"
    const val FOURCC_ANIM = "ANIM"
    const val FOURCC_ANMF = "ANMF"
    const val FOURCC_ALPH = "ALPH"
    const val FOURCC_VP8 = "VP8 "
    const val FOURCC_VP8L = "VP8L"

    private const val FLAG_ANIMATION = 0x02
    private const val FLAG_ALPHA = 0x10

    /** Chunks that carry actual image data for a single frame. */
    private val FRAME_CHUNKS = setOf(FOURCC_VP8, FOURCC_VP8L, FOURCC_ALPH)

    /**
     * Converts a complete single-frame WebP (the output of
     * `Bitmap.compress(Bitmap.CompressFormat.WEBP, ...)`) into a muxable
     * [WebpFrame], discarding the VP8X header and RIFF wrapper.
     */
    fun frameFromSingleFrameWebp(singleFrameWebp: ByteArray, durationMs: Int): WebpFrame {
        val chunks = WebpParser.parseChunks(singleFrameWebp)
            .filter { it.fourcc in FRAME_CHUNKS }
        require(chunks.isNotEmpty()) { "Single-frame WebP has no VP8/VP8L payload" }
        return WebpFrame(durationMs, chunks)
    }

    /**
     * Builds a complete animated WebP byte stream.
     *
     * @param canvasWidth  full canvas width (512 for stickers).
     * @param canvasHeight full canvas height.
     * @param loopCount    0 means loop forever.
     * @param frames       ordered animation frames.
     * @param backgroundColor 32-bit BGRA background used when disposing frames.
     */
    fun mux(
        canvasWidth: Int,
        canvasHeight: Int,
        loopCount: Int,
        frames: List<WebpFrame>,
        backgroundColor: Int = 0x00000000 // transparent BGRA
    ): ByteArray {
        require(frames.isNotEmpty()) { "At least one frame is required" }

        val body = ByteArrayOutputStream()

        // VP8X extended header (required for animation).
        var flags = FLAG_ANIMATION
        val hasAlpha = frames.any { f ->
            f.chunks.any { it.fourcc == FOURCC_ALPH || it.fourcc == FOURCC_VP8L }
        }
        if (hasAlpha) flags = flags or FLAG_ALPHA
        val vp8x = ByteArrayOutputStream()
        vp8x.write(flags)
        vp8x.write(0); vp8x.write(0); vp8x.write(0) // reserved
        WebpParser.writeUInt24LE(vp8x, canvasWidth - 1)
        WebpParser.writeUInt24LE(vp8x, canvasHeight - 1)
        writeChunk(body, FOURCC_VP8X, vp8x.toByteArray())

        // ANIM header.
        val anim = ByteArrayOutputStream()
        WebpParser.writeUInt32LE(anim, backgroundColor)
        anim.write(loopCount and 0xFF)
        anim.write((loopCount shr 8) and 0xFF)
        writeChunk(body, FOURCC_ANIM, anim.toByteArray())

        // One ANMF chunk per frame.
        for (frame in frames) {
            writeChunk(body, FOURCC_ANMF, buildAnmf(frame, canvasWidth, canvasHeight))
        }

        // Assemble RIFF wrapper.
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(FOURCC_RIFF.toByteArray(Charsets.US_ASCII))
        WebpParser.writeUInt32LE(out, bodyBytes.size + 4) // body + "WEBP"
        out.write(FOURCC_WEBP.toByteArray(Charsets.US_ASCII))
        out.write(bodyBytes)
        return out.toByteArray()
    }

    private fun buildAnmf(frame: WebpFrame, canvasWidth: Int, canvasHeight: Int): ByteArray {
        val out = ByteArrayOutputStream()
        WebpParser.writeUInt24LE(out, 0)                       // frame x
        WebpParser.writeUInt24LE(out, 0)                       // frame y
        WebpParser.writeUInt24LE(out, canvasWidth - 1)         // frame width - 1
        WebpParser.writeUInt24LE(out, canvasHeight - 1)        // frame height - 1
        WebpParser.writeUInt24LE(out, frame.durationMs)        // duration (ms)
        out.write(0x02) // dispose to background -> clean full-frame compositing
        for (chunk in frame.chunks) {
            writeChunk(out, chunk.fourcc, chunk.data)
        }
        return out.toByteArray()
    }

    private fun writeChunk(out: ByteArrayOutputStream, fourcc: String, data: ByteArray) {
        out.write(fourcc.toByteArray(Charsets.US_ASCII))
        WebpParser.writeUInt32LE(out, data.size)
        out.write(data)
        if (data.size and 1 == 1) out.write(0) // pad to even
    }
}
