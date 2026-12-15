package com.aegisticker.app

/**
 * Shared constants of the WhatsApp sticker integration. The authority must match the
 * provider declaration in AndroidManifest.xml and must end with `.stickercontentprovider`.
 */
object StickerContract {

    const val AUTHORITY = "com.aegisticker.app.stickercontentprovider"

    const val METADATA = "metadata"
    const val STICKERS = "stickers"
    const val STICKERS_ASSET = "stickers_asset"

    const val WHATSAPP_PACKAGE = "com.whatsapp"
    const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"

    const val INTENT_ACTION_ENABLE_STICKER_PACK = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"
    const val EXTRA_STICKER_PACK_ID = "sticker_pack_id"
    const val EXTRA_STICKER_PACK_AUTHORITY = "sticker_pack_authority"
    const val EXTRA_STICKER_PACK_NAME = "sticker_pack_name"

    /** Set by WhatsApp in the result intent when it refuses a pack (RESULT_CANCELED). */
    const val EXTRA_VALIDATION_ERROR = "validation_error"

    fun metadataUri(): String = "content://$AUTHORITY/$METADATA"
}
