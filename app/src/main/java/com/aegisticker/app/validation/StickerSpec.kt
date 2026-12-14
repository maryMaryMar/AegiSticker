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

    /** Animated stickers are capped around 6 seconds. */
    const val MAX_ANIMATED_DURATION_MS = 6_000

    /** Target frame rate for animated stickers. */
    const val ANIMATED_FPS = 15

    /** Frame duration used by the animated encoder at 15 fps. */
    const val FRAME_DURATION_MS = 1_000 / ANIMATED_FPS

    const val MAX_PACK_NAME_LENGTH = 128
    const val MAX_IDENTIFIER_LENGTH = 128

    private val IDENTIFIER_REGEX = Regex("^[a-zA-Z0-9._]+$")

    fun isValidIdentifier(value: String): Boolean =
        value.isNotEmpty() && value.length <= MAX_IDENTIFIER_LENGTH && IDENTIFIER_REGEX.matches(value)

    fun isValidPackName(value: String): Boolean =
        value.isNotBlank() && value.length <= MAX_PACK_NAME_LENGTH
}
