package com.aegisticker.app.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Size and dimension rules of the WhatsApp sticker specification. */
class StickerValidatorTest {

    private companion object {
        const val KB = 1024
    }

    // ---- static stickers ---------------------------------------------------------------

    @Test
    fun `valid static sticker has no issues`() {
        assertTrue(StickerValidator.validateStaticSticker(512, 512, 40L * KB).isEmpty())
        assertTrue(
            StickerValidator.validateStaticSticker(512, 512, StickerSpec.MAX_STATIC_BYTES.toLong())
                .isEmpty(),
        )
    }

    @Test
    fun `static sticker above 100 KB is rejected`() {
        val issues = StickerValidator.validateStaticSticker(
            512,
            512,
            StickerSpec.MAX_STATIC_BYTES + 1L,
        )
        assertEquals(1, issues.size)
        assertTrue(issues.single().contains("100 KB", ignoreCase = true))
    }

    @Test
    fun `static sticker with wrong dimensions is rejected`() {
        val issues = StickerValidator.validateStaticSticker(500, 512, 20L * KB)
        assertEquals(1, issues.size)
        assertTrue(issues.single().contains("512x512"))
    }

    @Test
    fun `empty static sticker is rejected`() {
        assertEquals(1, StickerValidator.validateStaticSticker(512, 512, 0L).size)
    }

    // ---- animated stickers -------------------------------------------------------------

    @Test
    fun `valid animated sticker has no issues`() {
        assertTrue(
            StickerValidator.validateAnimatedSticker(512, 512, 300L * KB, 4_000L).isEmpty(),
        )
        assertTrue(
            StickerValidator.validateAnimatedSticker(
                512,
                512,
                StickerSpec.MAX_ANIMATED_BYTES.toLong(),
                StickerSpec.MAX_ANIMATED_DURATION_MS.toLong(),
            ).isEmpty(),
        )
    }

    @Test
    fun `animated sticker above 500 KB or the 5 s limit is rejected`() {
        val tooBig = StickerValidator.validateAnimatedSticker(
            512,
            512,
            StickerSpec.MAX_ANIMATED_BYTES + 1L,
            1_000L,
        )
        assertEquals(1, tooBig.size)
        assertTrue(tooBig.single().contains("500 KB"))

        val tooLong = StickerValidator.validateAnimatedSticker(
            512,
            512,
            200L * KB,
            StickerSpec.MAX_ANIMATED_DURATION_MS + 1L,
        )
        assertEquals(1, tooLong.size)
        assertTrue(tooLong.single().contains("${StickerSpec.MAX_ANIMATED_DURATION_MS} ms"))
    }

    @Test
    fun `animated sticker with wrong dimensions is rejected`() {
        assertEquals(
            1,
            StickerValidator.validateAnimatedSticker(512, 256, 100L * KB, 1_000L).size,
        )
    }

    // ---- tray icon ---------------------------------------------------------------------

    @Test
    fun `tray icon must be a 96x96 png`() {
        assertTrue(StickerValidator.validateTrayIcon(96, 96, isPng = true).isEmpty())
        assertEquals(1, StickerValidator.validateTrayIcon(96, 96, isPng = false).size)
        assertEquals(1, StickerValidator.validateTrayIcon(128, 128, isPng = true).size)
        assertEquals(2, StickerValidator.validateTrayIcon(0, 0, isPng = false).size)
    }

    // ---- pack --------------------------------------------------------------------------

    @Test
    fun `pack sticker count must be between 3 and 30`() {
        assertEquals(1, StickerValidator.validateStickerCount(2).size)
        assertTrue(StickerValidator.validateStickerCount(3).isEmpty())
        assertTrue(StickerValidator.validateStickerCount(30).isEmpty())
        assertEquals(1, StickerValidator.validateStickerCount(31).size)
    }

    @Test
    fun `identifier only allows letters digits dots and underscores`() {
        assertTrue(StickerValidator.validateIdentifier("pack_1a.b").isEmpty())
        assertEquals(1, StickerValidator.validateIdentifier("").size)
        assertEquals(1, StickerValidator.validateIdentifier("pack 1").size)
        assertEquals(1, StickerValidator.validateIdentifier("pack-1").size)
        assertEquals(
            1,
            StickerValidator.validateIdentifier("a".repeat(StickerSpec.MAX_IDENTIFIER_LENGTH + 1)).size,
        )
    }

    @Test
    fun `pack name must not be blank or longer than 128 characters`() {
        assertTrue(StickerValidator.validatePackName("My pack").isEmpty())
        assertEquals(1, StickerValidator.validatePackName("   ").size)
        assertEquals(
            1,
            StickerValidator.validatePackName("x".repeat(StickerSpec.MAX_PACK_NAME_LENGTH + 1)).size,
        )
    }

    @Test
    fun `kilobyte helper rounds to the nearest whole number`() {
        assertEquals(1, StickerValidator.kb(1024))
        assertEquals(0, StickerValidator.kb(500))
        assertEquals(500, StickerValidator.kb(511_999))
    }
}
