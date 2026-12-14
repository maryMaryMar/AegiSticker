package com.aegisticker.app.media

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aegisticker.app.validation.StickerSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * End-to-end check of the video pipeline on a device: MediaMetadataRetriever -> 512x512
 * frames -> pure-Kotlin animated WebP under 500 KB that the platform decoder accepts.
 */
@RunWith(AndroidJUnit4::class)
class VideoStickerEncoderInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun videoBecomesAValidAnimatedSticker() {
        val video = File(context.cacheDir, "sample_video.mp4")
        val testAssets = InstrumentationRegistry.getInstrumentation().context.assets
        testAssets.open("sample_video.mp4").use { input ->
            video.outputStream().use { output -> input.copyTo(output) }
        }

        val result = VideoStickerEncoder(context).encode(Uri.fromFile(video))

        assertTrue(result.frameCount >= 2)
        assertTrue(result.durationMs <= StickerSpec.MAX_ANIMATED_DURATION_MS)
        assertTrue(result.bytes.size <= StickerSpec.MAX_ANIMATED_BYTES)
        assertEquals(StickerSpec.STICKER_SIZE, result.width)
        assertEquals(StickerSpec.STICKER_SIZE, result.height)
        assertTrue(WebpChunks.isAnimated(result.bytes))
        assertArrayEquals(intArrayOf(512, 512), WebpChunks.imageDimensions(result.bytes))

        // The platform decoder must be able to read the first frame of the animation.
        val firstFrame = BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size)
        assertNotNull(firstFrame)
        firstFrame!!.use {
            assertEquals(512, it.width)
            assertEquals(512, it.height)
        }

        // Kept for manual inspection / external decoding.
        val exported = File(context.filesDir, "verification/video-sticker.webp")
        exported.parentFile?.mkdirs()
        exported.writeBytes(result.bytes)
        assertTrue(exported.isFile)
    }
}

private inline fun <T> android.graphics.Bitmap.use(block: (android.graphics.Bitmap) -> T): T {
    try {
        return block(this)
    } finally {
        recycle()
    }
}
