package com.aegisticker.app.media

import com.aegisticker.app.validation.StickerSpec
import java.io.ByteArrayOutputStream

private const val MAX_UINT24 = 0xFFFFFF
private const val MAX_DIMENSION = 0x10000
private const val DEFAULT_CANVAS_SIZE = 512

/**
 * Pure-Kotlin animated WebP muxer (RIFF / VP8X / ANIM / ANMF).
 *
 * Each [Frame] carries already encoded image chunks (VP8 or VP8L, optionally preceded by
 * ALPH) that usually come from `Bitmap.compress`. The muxer only builds the container:
 * the animation flag in VP8X, the ANIM loop header and one ANMF chunk per frame with its
 * offset, size, duration and blending/disposal flags. No native library, no server.
 */
class AnimatedWebpEncoder(
    private val canvasWidth: Int = DEFAULT_CANVAS_SIZE,
    private val canvasHeight: Int = DEFAULT_CANVAS_SIZE,
) {

    init {
        require(canvasWidth in 1..MAX_DIMENSION) { "Invalid canvas width: $canvasWidth" }
        require(canvasHeight in 1..MAX_DIMENSION) { "Invalid canvas height: $canvasHeight" }
    }

    /**
     * One animation frame.
     *
     * @param imageChunks encoded VP8/VP8L (+ optional ALPH) chunks, headers included.
     * @param durationMs how long the frame stays on screen, in milliseconds.
     * @param width frame width, 0 means "full canvas".
     * @param height frame height, 0 means "full canvas".
     * @param blendAlpha true to alpha-blend the frame over the previous one, false to overwrite.
     * @param disposeToBackground true to clear the frame area after it is shown.
     */
    class Frame(
        val imageChunks: ByteArray,
        val durationMs: Int,
        val offsetX: Int = 0,
        val offsetY: Int = 0,
        val width: Int = 0,
        val height: Int = 0,
        val blendAlpha: Boolean = false,
        val disposeToBackground: Boolean = false,
    ) {
        init {
            require(imageChunks.isNotEmpty()) { "A frame needs encoded image chunks" }
            require(durationMs in 1..MAX_UINT24) { "Frame duration out of range: $durationMs" }
            require(offsetX >= 0 && offsetY >= 0) { "Frame offsets must not be negative" }
            require(offsetX % 2 == 0 && offsetY % 2 == 0) { "Frame offsets must be even" }
            require(width >= 0 && height >= 0) { "Frame size must not be negative" }
        }
    }

    /** Frame geometry resolved against the canvas. */
    private class ResolvedFrame(
        val frame: Frame,
        val width: Int,
        val height: Int,
        val hasAlpha: Boolean,
    )

    fun encode(frames: List<Frame>, loopCount: Int = 0, backgroundColor: Int = 0): ByteArray {
        require(frames.isNotEmpty()) { "An animated WebP needs at least one frame" }
        require(loopCount in 0..0xFFFF) { "Loop count out of range: $loopCount" }

        val resolved = frames.map { resolve(it) }
        val hasAlpha = resolved.any { it.hasAlpha }

        val chunks = ArrayList<ByteArray>(resolved.size + 2)
        chunks += buildChunk(
            WebpChunks.CHUNK_VP8X,
            buildVp8xPayload(animated = true, alpha = hasAlpha),
        )
        chunks += buildChunk(WebpChunks.CHUNK_ANIM, buildAnimPayload(loopCount, backgroundColor))
        for (item in resolved) {
            chunks += buildChunk(WebpChunks.CHUNK_ANMF, buildAnmfPayload(item))
        }

        val chunkBytes = chunks.sumOf { it.size.toLong() }
        val riffSize = 4L + chunkBytes // "WEBP" + all chunks
        require(riffSize <= 0xFFFFFFFFL) { "Animated WebP would exceed the RIFF 4 GB limit" }

        val out = ByteArrayOutputStream((riffSize + 8).toInt())
        out.writeAscii("RIFF")
        out.writeUInt32Le(riffSize.toInt())
        out.writeAscii("WEBP")
        for (chunk in chunks) {
            out.write(chunk)
        }
        return out.toByteArray()
    }

    private fun resolve(frame: Frame): ResolvedFrame {
        val width = if (frame.width == 0) canvasWidth else frame.width
        val height = if (frame.height == 0) canvasHeight else frame.height
        require(width in 1..canvasWidth && height in 1..canvasHeight) {
            "Frame ${width}x$height does not fit the ${canvasWidth}x$canvasHeight canvas"
        }
        require(frame.offsetX + width <= canvasWidth && frame.offsetY + height <= canvasHeight) {
            "Frame at (${frame.offsetX}, ${frame.offsetY}) with size ${width}x$height exceeds the canvas"
        }

        // The image chunk headers must describe the same rectangle as the ANMF header.
        val declared = WebpChunks.imageDimensions(
            WebpChunks.wrapImageChunksAsStaticWebp(frame.imageChunks),
        )
        require(declared == null || (declared[0] == width && declared[1] == height)) {
            "Image chunks are ${declared?.joinToString("x")} but the frame header says ${width}x$height"
        }

        val hasAlpha = WebpChunks.containsAlpha(
            WebpChunks.wrapImageChunksAsStaticWebp(frame.imageChunks),
        )
        return ResolvedFrame(frame, width, height, hasAlpha)
    }

    private fun buildVp8xPayload(animated: Boolean, alpha: Boolean): ByteArray {
        var flags = 0
        if (animated) flags = flags or WebpChunks.FLAG_ANIMATION
        if (alpha) flags = flags or WebpChunks.FLAG_ALPHA

        val payload = ByteArrayOutputStream(10)
        payload.write(flags)
        payload.write(0) // reserved
        payload.write(0)
        payload.write(0)
        payload.writeUInt24Le(canvasWidth - 1)
        payload.writeUInt24Le(canvasHeight - 1)
        return payload.toByteArray()
    }

    private fun buildAnimPayload(loopCount: Int, backgroundColor: Int): ByteArray {
        val payload = ByteArrayOutputStream(6)
        // Background colour is stored as BGRA.
        payload.write(backgroundColor and 0xFF)
        payload.write((backgroundColor ushr 8) and 0xFF)
        payload.write((backgroundColor ushr 16) and 0xFF)
        payload.write((backgroundColor ushr 24) and 0xFF)
        payload.write(loopCount and 0xFF)
        payload.write((loopCount ushr 8) and 0xFF)
        return payload.toByteArray()
    }

    private fun buildAnmfPayload(item: ResolvedFrame): ByteArray {
        val frame = item.frame
        val payload = ByteArrayOutputStream(16 + frame.imageChunks.size)
        payload.writeUInt24Le(frame.offsetX / 2)
        payload.writeUInt24Le(frame.offsetY / 2)
        payload.writeUInt24Le(item.width - 1)
        payload.writeUInt24Le(item.height - 1)
        payload.writeUInt24Le(frame.durationMs)
        var flags = 0
        if (!frame.blendAlpha) flags = flags or 0x02 // do not blend: overwrite
        if (frame.disposeToBackground) flags = flags or 0x01
        payload.write(flags)
        payload.write(frame.imageChunks)
        return payload.toByteArray()
    }

    private fun buildChunk(fourCC: String, payload: ByteArray): ByteArray {
        require(fourCC.length == 4) { "Chunk id must be 4 characters: $fourCC" }
        val out = ByteArrayOutputStream(8 + payload.size + 1)
        out.writeAscii(fourCC)
        out.writeUInt32Le(payload.size)
        out.write(payload)
        if (payload.size and 1 == 1) out.write(0)
        return out.toByteArray()
    }

    companion object {

        /**
         * Wraps a static WebP into a valid animated WebP that shows the same picture for
         * [frameCount] frames of [frameDurationMs].
         *
         * WhatsApp rejects a pack flagged as `animated_sticker_pack=1` as soon as one of its
         * stickers is static, so a mixed pack must be made homogeneous. Re-using the already
         * encoded image chunks keeps this cheap: no re-compression, only a new container.
         */
        fun wrapStaticAsAnimated(
            staticWebp: ByteArray,
            frameDurationMs: Int = StickerSpec.STATIC_FRAME_DURATION_MS,
            frameCount: Int = StickerSpec.STATIC_FRAME_COUNT,
        ): ByteArray {
            require(WebpChunks.isWebp(staticWebp)) { "Not a RIFF/WEBP file" }
            require(!WebpChunks.isAnimated(staticWebp)) { "The WebP file is already animated" }
            val dimensions = WebpChunks.imageDimensions(staticWebp)
                ?: error("Cannot read the dimensions of the static WebP file")
            val imageChunks = WebpChunks.extractImageChunks(staticWebp)
            val duration = frameDurationMs.coerceAtLeast(StickerSpec.MIN_ANIMATED_FRAME_DURATION_MS)
            val frames = List(frameCount.coerceAtLeast(2)) {
                Frame(imageChunks = imageChunks, durationMs = duration)
            }
            return AnimatedWebpEncoder(dimensions[0], dimensions[1]).encode(frames)
        }
    }
}
