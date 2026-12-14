package com.aegisticker.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.StickerPack
import com.aegisticker.app.validation.StickerSpec
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds a complete, valid demo pack from drawings rendered on this device: six static
 * stickers, one animated sticker (spinning ring) and a tray icon taken from sticker #1.
 * Handy to smoke-test the whole pipeline and the WhatsApp hand-off without any media.
 */
object SamplePackFactory {

    private const val CANVAS_SIZE = StickerSpec.STICKER_SIZE
    private const val ANIMATED_FRAME_COUNT = 8
    private const val ANIMATED_FRAME_DURATION_MS = 80

    private val EMOJIS = listOf("\uD83D\uDE00", "\uD83D\uDE0E", "\uD83E\uDD73", "\uD83D\uDE0D", "\uD83E\uDD29", "\uD83D\uDE07", "\u2728")

    private val PALETTES = listOf(
        intArrayOf(0xFF6C5CE7.toInt(), 0xFFB2A4FF.toInt(), 0xFFFFD93D.toInt()),
        intArrayOf(0xFF00A88F.toInt(), 0xFF7CE7D0.toInt(), 0xFFFF8C42.toInt()),
        intArrayOf(0xFFE84393.toInt(), 0xFFFFA6C9.toInt(), 0xFF6C5CE7.toInt()),
        intArrayOf(0xFFFF8C42.toInt(), 0xFFFFC89B.toInt(), 0xFF00A88F.toInt()),
        intArrayOf(0xFF3D7BFF.toInt(), 0xFF9CC4FF.toInt(), 0xFFFFD93D.toInt()),
        intArrayOf(0xFF9B51E0.toInt(), 0xFFD6B4FF.toInt(), 0xFF00E0B8.toInt()),
    )

    fun create(repository: PackRepository, packName: String = "Aegi Sample Pack"): StickerPack {
        val pack = repository.createPack(packName)
        try {
            for (index in 0 until PALETTES.size) {
                val bitmap = drawSticker(index)
                try {
                    val webp = StickerBitmapOps.encodeStaticSticker(bitmap)
                    repository.addSticker(
                        identifier = pack.identifier,
                        webpBytes = webp,
                        animated = false,
                        emojis = listOf(EMOJIS[index % EMOJIS.size]),
                    )
                } finally {
                    bitmap.recycle()
                }
            }

            val (animatedBytes, durationMs) = buildAnimatedSticker()
            repository.addSticker(
                identifier = pack.identifier,
                webpBytes = animatedBytes,
                animated = true,
                durationMs = durationMs,
                emojis = listOf(EMOJIS.last()),
            )

            repository.getPack(pack.identifier)?.let { updated ->
                updated.stickers.firstOrNull()?.let { first ->
                    repository.stickerFile(updated.identifier, first.fileName)?.let { file ->
                        BitmapFactory.decodeFile(file.absolutePath)?.let { bitmap ->
                            try {
                                repository.writeTrayIcon(
                                    updated.identifier,
                                    TrayIconGenerator.fromBitmap(bitmap),
                                )
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
            return repository.getPack(pack.identifier) ?: error("The sample pack disappeared")
        } catch (failure: Throwable) {
            repository.deletePack(pack.identifier)
            throw failure
        }
    }

    private fun drawSticker(index: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(CANVAS_SIZE, CANVAS_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val palette = PALETTES[index % PALETTES.size]
        drawBody(canvas, palette)
        drawFace(canvas, palette, expression = index, scale = 1f)
        return bitmap
    }

    private fun drawBody(canvas: Canvas, palette: IntArray, scale: Float = 1f) {
        val center = CANVAS_SIZE / 2f
        val radius = CANVAS_SIZE / 2f - 14f
        canvas.save()
        canvas.scale(scale, scale, center, center)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(center, center, radius, border)

        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                center - 60f,
                center - 80f,
                radius * 1.5f,
                intArrayOf(palette[1], palette[0]),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(center, center, radius - 14f, body)

        val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                center - 120f,
                center - 170f,
                center,
                center - 20f,
                (Color.WHITE and 0x00FFFFFF) or 0x66000000,
                0x00000000,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(center - 40f, center - 90f, radius * 0.42f, gloss)
        canvas.restore()
    }

    private fun drawFace(canvas: Canvas, palette: IntArray, expression: Int, scale: Float) {
        val center = CANVAS_SIZE / 2f
        canvas.save()
        canvas.scale(scale, scale, center, center)

        val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF232030.toInt() }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF232030.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 16f
            strokeCap = Paint.Cap.ROUND
        }
        val blushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44FF5C8A }
        val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF2B2538.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 16f
            strokeCap = Paint.Cap.ROUND
        }

        val leftEyeX = center - 72f
        val rightEyeX = center + 72f
        val eyeY = center - 34f
        val lookX = ((expression % 5) - 2) * 6f
        val closedEyes = expression % 4 == 2

        if (closedEyes) {
            canvas.drawArc(RectF(leftEyeX - 34f, eyeY - 8f, leftEyeX + 34f, eyeY + 42f), 200f, 140f, false, linePaint)
            canvas.drawArc(RectF(rightEyeX - 34f, eyeY - 8f, rightEyeX + 34f, eyeY + 42f), 200f, 140f, false, linePaint)
        } else {
            canvas.drawCircle(leftEyeX, eyeY, 34f, eyePaint)
            canvas.drawCircle(rightEyeX, eyeY, 34f, eyePaint)
            canvas.drawCircle(leftEyeX + lookX, eyeY + 6f, 16f, pupilPaint)
            canvas.drawCircle(rightEyeX + lookX, eyeY + 6f, 16f, pupilPaint)
            val sparkle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            canvas.drawCircle(leftEyeX + lookX - 6f, eyeY - 2f, 5f, sparkle)
            canvas.drawCircle(rightEyeX + lookX - 6f, eyeY - 2f, 5f, sparkle)
        }

        if (expression % 3 == 1) {
            // Open happy mouth.
            val mouth = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A1020.toInt() }
            canvas.drawOval(RectF(center - 58f, center + 52f, center + 58f, center + 132f), mouth)
            val tongue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF7A9B.toInt() }
            canvas.drawOval(RectF(center - 34f, center + 96f, center + 34f, center + 136f), tongue)
        } else {
            canvas.drawArc(
                RectF(center - 62f, center + 20f, center + 62f, center + 120f),
                25f,
                130f,
                false,
                mouthPaint,
            )
        }

        canvas.drawCircle(center - 132f, center + 44f, 22f, blushPaint)
        canvas.drawCircle(center + 132f, center + 44f, 22f, blushPaint)

        val star = Path()
        val starCenterX = center + 96f
        val starCenterY = center - 132f
        star.moveTo(starCenterX, starCenterY - 24f)
        star.lineTo(starCenterX + 8f, starCenterY - 8f)
        star.lineTo(starCenterX + 26f, starCenterY - 6f)
        star.lineTo(starCenterX + 12f, starCenterY + 6f)
        star.lineTo(starCenterX + 16f, starCenterY + 24f)
        star.lineTo(starCenterX, starCenterY + 14f)
        star.lineTo(starCenterX - 16f, starCenterY + 24f)
        star.lineTo(starCenterX - 12f, starCenterY + 6f)
        star.lineTo(starCenterX - 26f, starCenterY - 6f)
        star.lineTo(starCenterX - 8f, starCenterY - 8f)
        star.close()
        canvas.drawPath(star, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

        canvas.restore()
    }

    private fun buildAnimatedSticker(): Pair<ByteArray, Int> {
        val encoder = AnimatedWebpEncoder(CANVAS_SIZE, CANVAS_SIZE)
        val palette = PALETTES.first()
        val frames = ArrayList<AnimatedWebpEncoder.Frame>(ANIMATED_FRAME_COUNT)

        for (index in 0 until ANIMATED_FRAME_COUNT) {
            val bitmap = Bitmap.createBitmap(CANVAS_SIZE, CANVAS_SIZE, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                drawSpinRing(canvas, palette, index.toFloat() / ANIMATED_FRAME_COUNT)
                drawBody(canvas, palette, scale = 0.66f)
                drawFace(canvas, palette, expression = 1, scale = 0.62f)
                val webp = StickerBitmapOps.compressToWebp(bitmap, 80)
                frames += AnimatedWebpEncoder.Frame(
                    imageChunks = WebpChunks.extractImageChunks(webp),
                    durationMs = ANIMATED_FRAME_DURATION_MS,
                )
            } finally {
                bitmap.recycle()
            }
        }

        val bytes = encoder.encode(frames)
        require(bytes.size <= StickerSpec.MAX_ANIMATED_BYTES) {
            "Generated animation is ${bytes.size} bytes"
        }
        return bytes to ANIMATED_FRAME_COUNT * ANIMATED_FRAME_DURATION_MS
    }

    private fun drawSpinRing(canvas: Canvas, palette: IntArray, progress: Float) {
        val center = CANVAS_SIZE / 2f
        val inset = 42f
        val bounds = RectF(inset, inset, CANVAS_SIZE - inset, CANVAS_SIZE - inset)
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 26f
            strokeCap = Paint.Cap.ROUND
        }
        val startAngle = progress * 360f
        for (index in 0 until 3) {
            ringPaint.color = palette[index % palette.size]
            canvas.drawArc(bounds, startAngle + index * 120f, 68f, false, ringPaint)
        }

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette[2] }
        for (index in 0 until 6) {
            val angle = Math.toRadians((startAngle + index * 60f).toDouble())
            val radius = CANVAS_SIZE / 2f - 12f
            canvas.drawCircle(
                (center + radius * cos(angle)).toFloat(),
                (center + radius * sin(angle)).toFloat(),
                7f,
                dotPaint,
            )
        }
    }
}
