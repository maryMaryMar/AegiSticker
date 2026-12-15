package com.aegisticker.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.aegisticker.app.validation.StickerSpec
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Turns a video into a 512x512 animated WebP sticker, entirely on device.
 *
 * Frames are sampled with [MediaMetadataRetriever] at [StickerSpec.ANIMATED_FPS] (max 5 s
 * and 50 frames) already scaled down to 512x512, and encoded through `Bitmap.compress`.
 * The muxer is the pure-Kotlin [AnimatedWebpEncoder]. Quality is adapted per frame so the
 * final file stays under 500 KB; if that is not enough the frame rate is halved (and halved
 * again) while keeping the original duration.
 */
class VideoStickerEncoder(private val context: Context) {

    data class Result(
        val bytes: ByteArray,
        val frameCount: Int,
        val durationMs: Int,
        val width: Int = StickerSpec.STICKER_SIZE,
        val height: Int = StickerSpec.STICKER_SIZE,
    )

    fun encode(uri: Uri, maxBytes: Int = StickerSpec.MAX_ANIMATED_BYTES): Result {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val sourceDuration = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            require(sourceDuration > 0L) { "The video has no readable duration" }

            val clipMs = min(sourceDuration, StickerSpec.MAX_ANIMATED_DURATION_MS.toLong()).toInt()
            val rotation = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val encodedWidth = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val encodedHeight = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0

            val frameCount = max(MIN_FRAMES, clipMs * StickerSpec.ANIMATED_FPS / 1000)
            val frameDurationMs = (clipMs / frameCount).coerceAtLeast(1)
            val overhead = 64 + 24 * frameCount
            val budgetPerFrame = ((maxBytes - overhead) / frameCount).coerceAtLeast(768)

            var quality = if (budgetPerFrame < LOW_BUDGET_THRESHOLD_BYTES) {
                LOW_START_QUALITY
            } else {
                START_QUALITY
            }
            val chunks = ArrayList<ByteArray>(frameCount)
            for (index in 0 until frameCount) {
                val timeUs = index * clipMs * 1000L / frameCount
                val raw = retrieveFrame(retriever, timeUs) ?: continue
                val frame = prepareFrame(raw, rotation, encodedWidth, encodedHeight)
                try {
                    val compressed = compressFrameWithinBudget(frame, budgetPerFrame, quality)
                    quality = compressed.quality
                    chunks += compressed.chunks
                } finally {
                    frame.recycle()
                }
            }
            require(chunks.size >= MIN_FRAMES) { "The video did not yield enough frames" }

            return muxWithinBudget(chunks, clipMs, frameDurationMs, maxBytes)
        } finally {
            retriever.release()
        }
    }

    /**
     * Decodes a frame already scaled to sticker size. Without this the retriever materialises
     * a full 1080p/4K bitmap for every single frame, which is what made encoding slow and
     * memory hungry. Older decoders may return null, so the full-size call is the fallback.
     */
    private fun retrieveFrame(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? {
        val scaled = runCatching {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST,
                StickerSpec.STICKER_SIZE,
                StickerSpec.STICKER_SIZE,
            )
        }.getOrNull()
        return scaled ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
    }


    /**
     * Returns a single live 512x512 bitmap. The frame from the retriever is always recycled
     * here, and only one bitmap is handed to the caller.
     */
    private fun prepareFrame(raw: Bitmap, rotation: Int, encodedWidth: Int, encodedHeight: Int): Bitmap {
        val frameRotation = resolveFrameRotation(raw, rotation, encodedWidth, encodedHeight)
        val oriented = if (frameRotation % 360 != 0) {
            val matrix = Matrix().apply { postRotate(frameRotation.toFloat()) }
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        } else {
            raw
        }
        if (oriented !== raw) raw.recycle()

        val square = StickerBitmapOps.centerCropSquare(oriented)
        if (square !== oriented) oriented.recycle()
        return square
    }

    /**
     * Some Android releases already return display-oriented frames; rotating them again
     * would tilt the sticker. The frame aspect ratio tells us which case we are in.
     */
    private fun resolveFrameRotation(
        frame: Bitmap,
        rotation: Int,
        encodedWidth: Int,
        encodedHeight: Int,
    ): Int {
        if (rotation % 360 == 0) return 0
        if (encodedWidth <= 0 || encodedHeight <= 0 || frame.height == 0) return rotation
        val frameRatio = frame.width.toFloat() / frame.height
        val encodedRatio = encodedWidth.toFloat() / encodedHeight
        val alreadyUpright = abs(frameRatio - encodedRatio) > 0.05f
        return if (alreadyUpright) 0 else rotation
    }

    /**
     * Compresses [bitmap] starting at [startQuality] instead of walking the whole ladder on
     * every frame. Only when the result overruns the per-frame budget by more than
     * [BUDGET_TOLERANCE] does it step down, which is what keeps the number of
     * `Bitmap.compress` calls near one per frame. The quality that produced the returned
     * chunks is handed back so the next frame can start from it.
     */
    private fun compressFrameWithinBudget(
        bitmap: Bitmap,
        budgetBytes: Int,
        startQuality: Int,
    ): CompressedFrame {
        val limit = (budgetBytes * BUDGET_TOLERANCE).toInt()
        var quality = startQuality
        var smallest = ByteArray(0)
        var smallestQuality = quality
        while (true) {
            val chunks = WebpChunks.extractImageChunks(
                StickerBitmapOps.compressToWebp(bitmap, quality),
            )
            if (chunks.size <= limit) return CompressedFrame(chunks, quality)
            if (smallest.isEmpty() || chunks.size < smallest.size) {
                smallest = chunks
                smallestQuality = quality
            }
            quality = FRAME_QUALITY_LADDER.firstOrNull { candidate -> candidate < quality }
                ?: return CompressedFrame(smallest, smallestQuality)
        }
    }

    private class CompressedFrame(val chunks: ByteArray, val quality: Int)

    private fun muxWithinBudget(
        chunks: List<ByteArray>,
        clipMs: Int,
        frameDurationMs: Int,
        maxBytes: Int,
    ): Result {
        val encoder = AnimatedWebpEncoder(StickerSpec.STICKER_SIZE, StickerSpec.STICKER_SIZE)
        var stride = 1
        var fallback: Result? = null

        while (stride <= chunks.size) {
            val selected = chunks.filterIndexed { index, _ -> index % stride == 0 }
            if (selected.size < MIN_FRAMES) break

            // WhatsApp drops animated stickers whose frames run faster than ~8-10 ms, so no
            // ANMF duration may ever fall below MIN_ANIMATED_FRAME_DURATION_MS.
            val perFrame = (frameDurationMs * stride)
                .coerceAtLeast(StickerSpec.MIN_ANIMATED_FRAME_DURATION_MS)
            val lastDuration = (clipMs - perFrame * (selected.size - 1))
                .coerceIn(StickerSpec.MIN_ANIMATED_FRAME_DURATION_MS, perFrame)
            val frames = selected.mapIndexed { index, chunk ->
                val duration = if (index == selected.lastIndex) lastDuration else perFrame
                AnimatedWebpEncoder.Frame(chunk, duration)
            }
            val bytes = encoder.encode(frames)
            val result = Result(
                bytes = bytes,
                frameCount = frames.size,
                durationMs = frames.sumOf { it.durationMs },
            )
            if (bytes.size <= maxBytes) return result
            if (fallback == null || bytes.size < fallback.bytes.size) fallback = result
            stride *= 2
        }
        return fallback ?: error("Could not mux the animated sticker")
    }

    private companion object {
        const val MIN_FRAMES = 2
        const val START_QUALITY = 70
        const val LOW_START_QUALITY = 55
        const val LOW_BUDGET_THRESHOLD_BYTES = 8_000
        const val BUDGET_TOLERANCE = 1.15
        val FRAME_QUALITY_LADDER = intArrayOf(70, 60, 50, 42, 34, 26, 18, 12)
    }
}
