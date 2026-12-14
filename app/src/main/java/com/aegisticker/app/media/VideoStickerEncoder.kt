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
 * Frames are sampled with [MediaMetadataRetriever] at 15 fps (max ~6 s) and encoded through
 * `Bitmap.compress`, then muxed with the pure-Kotlin [AnimatedWebpEncoder]. The quality of
 * every frame is adapted so the final file stays under 500 KB; if that is not enough the
 * frame rate is halved (and halved again) while keeping the original duration.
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

            val chunks = ArrayList<ByteArray>(frameCount)
            for (index in 0 until frameCount) {
                val timeUs = index * clipMs * 1000L / frameCount
                val raw = retriever.getFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                ) ?: continue
                val frame = prepareFrame(raw, rotation, encodedWidth, encodedHeight)
                try {
                    chunks += compressFrameWithinBudget(frame, budgetPerFrame)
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

    private fun compressFrameWithinBudget(bitmap: Bitmap, budgetBytes: Int): ByteArray {
        var smallest = ByteArray(0)
        for (quality in FRAME_QUALITY_LADDER) {
            val webp = StickerBitmapOps.compressToWebp(bitmap, quality)
            val chunks = WebpChunks.extractImageChunks(webp)
            if (chunks.size <= budgetBytes) return chunks
            if (smallest.isEmpty() || chunks.size < smallest.size) smallest = chunks
        }
        return smallest
    }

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

            val perFrame = frameDurationMs * stride
            val lastDuration = (clipMs - perFrame * (selected.size - 1)).coerceIn(1, perFrame)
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
        val FRAME_QUALITY_LADDER = intArrayOf(70, 60, 50, 42, 34, 26, 18, 12)
    }
}
