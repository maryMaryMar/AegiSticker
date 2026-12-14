package com.aegisticker.app.validation

import com.aegisticker.app.model.StickerPack
import com.aegisticker.app.webp.WebpParser
import com.aegisticker.app.webp.WebpValidator

/**
 * Validates a sticker pack against WhatsApp's requirements before it is
 * offered for import. Files are read through the injectable [fileBytes]
 * provider so the logic stays pure and unit-testable.
 */
object StickerPackValidator {

    const val MAX_NAME_LENGTH = 128
    const val MAX_PUBLISHER_LENGTH = 128
    const val MIN_STICKERS = 3
    const val MAX_STICKERS = 30

    fun validate(pack: StickerPack, fileBytes: (String) -> ByteArray?): List<String> {
        val errors = mutableListOf<String>()

        when {
            pack.name.isBlank() -> errors.add("Pack name must not be empty")
            pack.name.length > MAX_NAME_LENGTH ->
                errors.add("Pack name must be at most $MAX_NAME_LENGTH characters")
        }
        when {
            pack.publisher.isBlank() -> errors.add("Publisher must not be empty")
            pack.publisher.length > MAX_PUBLISHER_LENGTH ->
                errors.add("Publisher must be at most $MAX_PUBLISHER_LENGTH characters")
        }

        val tray = fileBytes(pack.trayImageFile)
        when {
            tray == null -> errors.add("Tray icon (${pack.trayImageFile}) is missing")
            !WebpParser.isPng(tray) -> errors.add("Tray icon must be a PNG image")
        }

        when {
            pack.stickers.size < MIN_STICKERS ->
                errors.add("A pack needs at least $MIN_STICKERS stickers (currently ${pack.stickers.size})")
            pack.stickers.size > MAX_STICKERS ->
                errors.add("A pack can have at most $MAX_STICKERS stickers (currently ${pack.stickers.size})")
        }

        pack.stickers.forEach { sticker ->
            val bytes = fileBytes(sticker.fileName)
            if (bytes == null) {
                errors.add("Sticker file ${sticker.fileName} is missing")
            } else {
                WebpValidator.validate(bytes).errors.forEach { errors.add("${sticker.fileName}: $it") }
            }
        }

        return errors
    }
}
