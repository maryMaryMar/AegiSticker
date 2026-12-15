package com.aegisticker.app.validation

/**
 * Sticker pack rules required by WhatsApp, expressed as plain constants and free of any
 * Android dependency so they can be unit tested on the JVM.
 */
object StickerSpec {

    /** Every sticker, animated or not, is a 512x512 WebP. */
    const val STICKER_SIZE = 512

    /** A pack must contain at least this many stickers to be accepted by WhatsApp. */
    const val MIN_STICKERS_PER_PACK = 3

    /** And it can never contain more than this. */
    const val MAX_STICKERS_PER_PACK = 30

    /** Static sticker file size limit: 100 KB. */
    const val MAX_STATIC_BYTES = 100 * 1024

    /** Animated sticker file size limit: 500 KB. */
    const val MAX_ANIMATED_BYTES = 500 * 1024

    /** Tray icon is a 96x96 PNG. */
    const val TRAY_ICON_SIZE = 96

    /** Animated stickers are capped at 5 seconds, which is 50 frames at [ANIMATED_FPS]. */
    const val MAX_ANIMATED_DURATION_MS = 5_000

    /**
     * Target frame rate for animated stickers. 10 fps still looks smooth on WhatsApp and
     * needs a third fewer frames (and `Bitmap.compress` calls) than 15 fps.
     */
    const val ANIMATED_FPS = 10

    /** Frame duration used by the animated encoder at [ANIMATED_FPS]. */
    const val FRAME_DURATION_MS = 1_000 / ANIMATED_FPS

    /**
     * Shortest frame WhatsApp accepts in an animated WebP. Anything below 8-10 ms is
     * rejected, so every ANMF duration is clamped to at least this value.
     */
    const val MIN_ANIMATED_FRAME_DURATION_MS = 16

    /** A static sticker promoted to animation holds still for this long... */
    const val STATIC_FRAME_DURATION_MS = 500

    /** ...and is repeated this many times, so 2 x 500 ms = a 1000 ms "animation". */
    const val STATIC_FRAME_COUNT = 2

    /** Total duration of a static sticker wrapped as an animated WebP. */
    const val STATIC_ANIMATION_DURATION_MS = STATIC_FRAME_DURATION_MS * STATIC_FRAME_COUNT

    const val MAX_PACK_NAME_LENGTH = 128
    const val MAX_IDENTIFIER_LENGTH = 128

    private val IDENTIFIER_REGEX = Regex("^[a-zA-Z0-9._]+$")

    fun isValidIdentifier(value: String): Boolean =
        value.isNotEmpty() && value.length <= MAX_IDENTIFIER_LENGTH && IDENTIFIER_REGEX.matches(value)

    fun isValidPackName(value: String): Boolean =
        value.isNotBlank() && value.length <= MAX_PACK_NAME_LENGTH
}
