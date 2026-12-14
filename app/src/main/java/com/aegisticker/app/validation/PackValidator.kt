package com.aegisticker.app.validation

import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.Sticker
import com.aegisticker.app.data.StickerPack
import com.aegisticker.app.media.StickerBitmapOps
import com.aegisticker.app.media.WebpChunks

/**
 * Reads the real files of a pack and checks every WhatsApp constraint: identifier, name,
 * sticker count, 512x512 canvas, ≤100 KB static / ≤500 KB animated, 96x96 PNG tray icon.
 */
object PackValidator {

    data class Report(val issues: List<String>) {
        val valid: Boolean get() = issues.isEmpty()
    }

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    fun validate(repository: PackRepository, pack: StickerPack): Report {
        val issues = ArrayList<String>()

        issues += StickerValidator.validateIdentifier(pack.identifier)
        issues += StickerValidator.validatePackName(pack.name)
        if (pack.publisher.isBlank()) issues += "Publisher name is empty."
        issues += StickerValidator.validateStickerCount(pack.stickerCount)

        validateTrayIcon(repository, pack, issues)
        for (sticker in pack.stickers) {
            validateSticker(repository, pack, sticker, issues)
        }
        return Report(issues)
    }

    private fun validateTrayIcon(repository: PackRepository, pack: StickerPack, issues: MutableList<String>) {
        val tray = repository.trayFile(pack)
        if (tray == null) {
            issues += "Tray icon is missing."
            return
        }
        val header = tray.inputStream().use { stream ->
            val buffer = ByteArray(PNG_SIGNATURE.size)
            val read = stream.read(buffer)
            if (read == PNG_SIGNATURE.size) buffer else ByteArray(0)
        }
        val isPng = header.contentEquals(PNG_SIGNATURE)
        val bounds = StickerBitmapOps.readBounds(tray.absolutePath)
        issues += StickerValidator.validateTrayIcon(
            width = bounds?.get(0) ?: 0,
            height = bounds?.get(1) ?: 0,
            isPng = isPng,
        )
    }

    private fun validateSticker(
        repository: PackRepository,
        pack: StickerPack,
        sticker: Sticker,
        issues: MutableList<String>,
    ) {
        val file = repository.stickerFile(pack.identifier, sticker.fileName)
        if (file == null) {
            issues += "Sticker ${sticker.fileName} is missing."
            return
        }
        val data = runCatching { file.readBytes() }.getOrNull()
        if (data == null || !WebpChunks.isWebp(data)) {
            issues += "Sticker ${sticker.fileName} is not a readable WebP file."
            return
        }
        val dimensions = WebpChunks.imageDimensions(data) ?: intArrayOf(0, 0)
        val animated = WebpChunks.isAnimated(data)
        if (animated != sticker.animated) {
            issues += "Sticker ${sticker.fileName} is ${if (animated) "animated" else "static"} but its pack entry says otherwise."
        }
        val duration = if (animated && sticker.durationMs > 0) sticker.durationMs.toLong() else null
        if (animated) {
            issues += StickerValidator.validateAnimatedSticker(
                dimensions[0],
                dimensions[1],
                file.length(),
                duration,
            )
        } else {
            issues += StickerValidator.validateStaticSticker(
                dimensions[0],
                dimensions[1],
                file.length(),
            )
        }
        if (sticker.emojis.isEmpty()) {
            issues += "Sticker ${sticker.fileName} has no emoji."
        }
    }
}
