package com.aegisticker.app.webp

/**
 * Pure-Kotlin validation of sticker WebP files: checks that a byte array is a
 * real WebP, that it is 512x512, and that it stays within WhatsApp's size
 * limits (100 KB static / 500 KB animated).
 */
object WebpValidator {

    const val STICKER_DIMENSION = 512
    const val MAX_STATIC_BYTES = 100 * 1024
    const val MAX_ANIMATED_BYTES = 500 * 1024

    data class Result(
        val valid: Boolean,
        val animated: Boolean,
        val width: Int?,
        val height: Int?,
        val byteSize: Int,
        val errors: List<String>
    )

    fun validate(bytes: ByteArray): Result {
        if (!WebpParser.isWebp(bytes)) {
            return Result(
                valid = false, animated = false, width = null, height = null,
                byteSize = bytes.size, errors = listOf("File is not a valid WebP image")
            )
        }

        val animated = WebpParser.isAnimated(bytes)
        val dims = WebpParser.dimensions(bytes)
        val errors = mutableListOf<String>()

        if (dims == null) {
            errors.add("Could not read WebP dimensions")
        } else if (dims.first != STICKER_DIMENSION || dims.second != STICKER_DIMENSION) {
            errors.add(
                "Dimensions must be ${STICKER_DIMENSION}x${STICKER_DIMENSION}, " +
                    "got ${dims.first}x${dims.second}"
            )
        }

        val limit = if (animated) MAX_ANIMATED_BYTES else MAX_STATIC_BYTES
        val kind = if (animated) "animated" else "static"
        if (bytes.size > limit) {
            errors.add("$kind sticker is ${bytes.size} bytes (limit is $limit bytes)")
        }

        return Result(
            valid = errors.isEmpty(),
            animated = animated,
            width = dims?.first,
            height = dims?.second,
            byteSize = bytes.size,
            errors = errors
        )
    }
}
