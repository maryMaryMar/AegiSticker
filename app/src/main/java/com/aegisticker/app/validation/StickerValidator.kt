package com.aegisticker.app.validation

import kotlin.math.roundToInt

/**
 * Pure-Kotlin checks for sticker and tray-image constraints. Nothing here touches Android,
 * so every rule is covered by plain JVM unit tests.
 */
object StickerValidator {

    fun validateStaticSticker(width: Int, height: Int, sizeBytes: Long): List<String> {
        val issues = ArrayList<String>(2)
        checkDimensions(width, height, issues)
        if (sizeBytes <= 0L) {
            issues += "Static sticker is empty."
        } else if (sizeBytes > StickerSpec.MAX_STATIC_BYTES) {
            issues += "Static sticker is ${kb(sizeBytes)} KB, the limit is ${kb(StickerSpec.MAX_STATIC_BYTES.toLong())} KB."
        }
        return issues
    }

    fun validateAnimatedSticker(width: Int, height: Int, sizeBytes: Long, durationMs: Long?): List<String> {
        val issues = ArrayList<String>(3)
        checkDimensions(width, height, issues)
        if (sizeBytes <= 0L) {
            issues += "Animated sticker is empty."
        } else if (sizeBytes > StickerSpec.MAX_ANIMATED_BYTES) {
            issues += "Animated sticker is ${kb(sizeBytes)} KB, the limit is ${kb(StickerSpec.MAX_ANIMATED_BYTES.toLong())} KB."
        }
        if (durationMs != null && durationMs > StickerSpec.MAX_ANIMATED_DURATION_MS) {
            issues += "Animation runs ${durationMs} ms, the limit is ${StickerSpec.MAX_ANIMATED_DURATION_MS} ms."
        }
        return issues
    }

    fun validateTrayIcon(width: Int, height: Int, isPng: Boolean): List<String> {
        val issues = ArrayList<String>(2)
        if (!isPng) {
            issues += "Tray icon must be a PNG file."
        }
        if (width != StickerSpec.TRAY_ICON_SIZE || height != StickerSpec.TRAY_ICON_SIZE) {
            issues += "Tray icon is ${width}x$height, it must be ${StickerSpec.TRAY_ICON_SIZE}x${StickerSpec.TRAY_ICON_SIZE}."
        }
        return issues
    }

    fun validateStickerCount(count: Int): List<String> {
        val issues = ArrayList<String>(1)
        if (count < StickerSpec.MIN_STICKERS_PER_PACK) {
            issues += "Pack has $count sticker(s), at least ${StickerSpec.MIN_STICKERS_PER_PACK} are required."
        } else if (count > StickerSpec.MAX_STICKERS_PER_PACK) {
            issues += "Pack has $count stickers, the maximum is ${StickerSpec.MAX_STICKERS_PER_PACK}."
        }
        return issues
    }

    fun validateIdentifier(identifier: String): List<String> {
        val issues = ArrayList<String>(1)
        if (!StickerSpec.isValidIdentifier(identifier)) {
            issues += "Identifier \"$identifier\" may only contain letters, digits, dots and underscores (max ${StickerSpec.MAX_IDENTIFIER_LENGTH})."
        }
        return issues
    }

    fun validatePackName(name: String): List<String> {
        val issues = ArrayList<String>(1)
        if (!StickerSpec.isValidPackName(name)) {
            issues += "Pack name must be between 1 and ${StickerSpec.MAX_PACK_NAME_LENGTH} characters."
        }
        return issues
    }

    private fun checkDimensions(width: Int, height: Int, issues: MutableList<String>) {
        if (width != StickerSpec.STICKER_SIZE || height != StickerSpec.STICKER_SIZE) {
            issues += "Sticker is ${width}x$height, it must be ${StickerSpec.STICKER_SIZE}x${StickerSpec.STICKER_SIZE}."
        }
    }

    fun kb(bytes: Long): Int = (bytes / 1024.0).roundToInt()
}
