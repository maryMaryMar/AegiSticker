package com.aegisticker.app.media

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aegisticker.app.validation.StickerSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * Gallery import path on a real device: a MediaStore content Uri is decoded with
 * ImageDecoder (EXIF orientation included), cropped to 512x512 and encoded under 100 KB.
 */
@RunWith(AndroidJUnit4::class)
class StickerBitmapOpsInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver

    @Test
    fun nonSquarePngIsCroppedAndCompressedUnder100Kb() {
        val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 640f, 480f,
                intArrayOf(Color.MAGENTA, Color.CYAN, Color.YELLOW),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, 640f, 480f, paint)

        val uri = insertImage("aegi_test_gradient.png", "image/png") {
            val bytes = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
            bytes.toByteArray()
        }
        bitmap.recycle()

        try {
            val decoded = StickerBitmapOps.decodeSquareFromUri(context, uri)
            try {
                assertEquals(StickerSpec.STICKER_SIZE, decoded.width)
                assertEquals(StickerSpec.STICKER_SIZE, decoded.height)
                val webp = StickerBitmapOps.encodeStaticSticker(decoded)
                assertTrue(webp.size <= StickerSpec.MAX_STATIC_BYTES)
                assertTrue(WebpChunks.isWebp(webp))
                assertEquals(false, WebpChunks.isAnimated(webp))
            } finally {
                decoded.recycle()
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    @Test
    fun exifRotationIsAppliedBeforeCropping() {
        val jpegBytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("rotated_photo.jpg")
            .use { it.readBytes() }
        val uri = insertImage("aegi_test_rotated.jpg", "image/jpeg") { jpegBytes }

        try {
            val decoded = StickerBitmapOps.decodeSquareFromUri(context, uri)
            try {
                assertEquals(512, decoded.width)
                assertEquals(512, decoded.height)
                // The asset is stored 600x300 with EXIF orientation 6 (rotate 90 CW): the
                // red half must end up on top and the blue half at the bottom.
                val top = decoded.getPixel(256, 96)
                val bottom = decoded.getPixel(256, 416)
                assertTrue("top pixel should be red, was $top", Color.red(top) > 150 && Color.blue(top) < 120)
                assertTrue("bottom pixel should be blue, was $bottom", Color.blue(bottom) > 120 && Color.red(bottom) < 120)
            } finally {
                decoded.recycle()
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun insertImage(
        displayName: String,
        mimeType: String,
        writeBytes: () -> ByteArray,
    ): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        assertNotNull(uri)
        resolver.openOutputStream(uri!!)!!.use { it.write(writeBytes()) }
        return uri
    }
}
