package com.aegisticker.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.aegisticker.app.validation.StickerSpec
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.min

/**
 * Builds the 96x96 PNG tray icon WhatsApp shows inside a pack, drawn locally with Canvas.
 */
object TrayIconGenerator {

    val SIZE: Int get() = StickerSpec.TRAY_ICON_SIZE

    fun generate(initial: String, accentColor: Int = DEFAULT_ACCENT): ByteArray {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        try {
            val rect = RectF(2f, 2f, SIZE - 2f, SIZE - 2f)
            val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    SIZE.toFloat(),
                    SIZE.toFloat(),
                    accentColor,
                    darken(accentColor, 0.62f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRoundRect(rect, SIZE * 0.28f, SIZE * 0.28f, background)

            val letter = initial.trim().take(1).uppercase(Locale.ROOT).ifEmpty { "A" }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = SIZE * 0.56f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val metrics = textPaint.fontMetrics
            val baseline = SIZE / 2f - (metrics.ascent + metrics.descent) / 2f
            canvas.drawText(letter, SIZE / 2f, baseline, textPaint)

            return compressPng(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /** Scales an existing sticker bitmap down to the tray size (keeps its alpha). */
    fun fromBitmap(source: Bitmap): ByteArray {
        val target = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        try {
            val scale = min(SIZE.toFloat() / source.width, SIZE.toFloat() / source.height)
            val drawWidth = (source.width * scale).toInt().coerceAtLeast(1)
            val drawHeight = (source.height * scale).toInt().coerceAtLeast(1)
            val left = (SIZE - drawWidth) / 2
            val top = (SIZE - drawHeight) / 2
            canvas.drawBitmap(
                source,
                Rect(0, 0, source.width, source.height),
                Rect(left, top, left + drawWidth, top + drawHeight),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
            )
            return compressPng(target)
        } finally {
            target.recycle()
        }
    }

    fun compressPng(bitmap: Bitmap): ByteArray {
        val output = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG compression failed" }
        return output.toByteArray()
    }

    fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255),
    )

    private const val DEFAULT_ACCENT = 0xFF5B4BE0.toInt()
}
