package com.aegisticker.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.aegisticker.app.validation.StickerSpec
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bitmap helpers used for static stickers: square centre-crop, lossy WebP compression and
 * decoding an arbitrary gallery Uri into a 512x512 ready bitmap. Everything runs locally.
 */
object StickerBitmapOps {

    /** Quality ladder used to satisfy the 100 KB static sticker budget. */
    private val STATIC_QUALITY_LADDER = intArrayOf(92, 85, 78, 70, 62, 54, 46, 38, 30, 22, 14, 8)

    /** Decoding cap so a 108 MP photo cannot exhaust the heap. */
    private const val MAX_DECODE_EDGE = 2048

    /** `WEBP_LOSSY` only exists from API 30, `WEBP` is lossy on API 29. */
    private val webpLossyFormat: Bitmap.CompressFormat
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    /**
     * Scales [source] so its shortest side is at least [size] and crops the centre square.
     * The source bitmap is never recycled here.
     */
    fun centerCropSquare(source: Bitmap, size: Int = StickerSpec.STICKER_SIZE): Bitmap {
        if (source.width == size && source.height == size) return source

        val scale = size.toFloat() / min(source.width, source.height)
        val scaledWidth = max(size, (source.width * scale).roundToInt())
        val scaledHeight = max(size, (source.height * scale).roundToInt())

        val scaled = if (scaledWidth == source.width && scaledHeight == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        }

        val x = ((scaled.width - size) / 2).coerceAtLeast(0)
        val y = ((scaled.height - size) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(scaled, x, y, size, size)
        if (cropped !== scaled && scaled !== source) scaled.recycle()
        return cropped
    }

    fun compressToWebp(bitmap: Bitmap, quality: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val ok = bitmap.compress(webpLossyFormat, quality.coerceIn(0, 100), output)
        check(ok) { "Bitmap.compress(WEBP) returned false" }
        return output.toByteArray()
    }

    /**
     * Encodes [bitmap] as a 512x512 static WebP of at most [maxBytes] bytes.
     * Throws when even the lowest quality cannot fit (in practice: only for huge noise).
     */
    fun encodeStaticSticker(
        bitmap: Bitmap,
        maxBytes: Int = StickerSpec.MAX_STATIC_BYTES,
    ): ByteArray {
        val square = centerCropSquare(bitmap)
        try {
            var smallest = ByteArray(0)
            for (quality in STATIC_QUALITY_LADDER) {
                val bytes = compressToWebp(square, quality)
                if (bytes.size <= maxBytes) return bytes
                if (smallest.isEmpty() || bytes.size < smallest.size) smallest = bytes
            }
            error("Could not encode the sticker below ${maxBytes / 1024} KB")
        } finally {
            if (square !== bitmap) square.recycle()
        }
    }

    /**
     * Decodes an image Uri (JPEG, PNG, WebP, HEIF, GIF...) into a 512x512 square bitmap.
     * `ImageDecoder` honours the EXIF orientation, which plain `BitmapFactory` ignores.
     */
    fun decodeSquareFromUri(
        context: Context,
        uri: Uri,
        size: Int = StickerSpec.STICKER_SIZE,
    ): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val width = info.size.width
            val height = info.size.height
            val longestEdge = max(width, height)
            if (longestEdge > MAX_DECODE_EDGE) {
                val ratio = MAX_DECODE_EDGE.toFloat() / longestEdge
                decoder.setTargetSize(
                    max(1, (width * ratio).roundToInt()),
                    max(1, (height * ratio).roundToInt()),
                )
            }
        }
        return try {
            centerCropSquare(decoded, size)
        } finally {
            if (decoded.width != size || decoded.height != size) decoded.recycle()
        }
    }

    /** Reads only the header of an image file. Returns null when it is not decodable. */
    fun readBounds(filePath: String): IntArray? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        return intArrayOf(options.outWidth, options.outHeight)
    }
}
