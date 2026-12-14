package com.aegisticker.app.util

import android.content.Context
import android.content.Intent
import com.aegisticker.app.StickerContract
import com.aegisticker.app.data.StickerPack

/** Launches WhatsApp's official "add sticker pack" hand-off. */
object WhatsAppIntents {

    private val WHATSAPP_PACKAGES = listOf(
        StickerContract.WHATSAPP_PACKAGE,
        StickerContract.WHATSAPP_BUSINESS_PACKAGE,
    )

    fun isInstalled(context: Context): Boolean =
        WHATSAPP_PACKAGES.any { packageName -> isPackageAvailable(context, packageName) }

    fun isPackageAvailable(context: Context, packageName: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)

    fun enableStickerPackIntent(pack: StickerPack): Intent =
        Intent(StickerContract.INTENT_ACTION_ENABLE_STICKER_PACK).apply {
            putExtra(StickerContract.EXTRA_STICKER_PACK_ID, pack.identifier)
            putExtra(StickerContract.EXTRA_STICKER_PACK_AUTHORITY, StickerContract.AUTHORITY)
            putExtra(StickerContract.EXTRA_STICKER_PACK_NAME, pack.name)
        }

    /**
     * Tries the consumer app, then WhatsApp Business, then whatever resolves the action.
     * Returns false when WhatsApp is not installed or refuses the intent.
     */
    fun launch(context: Context, pack: StickerPack): Boolean {
        val baseIntent = enableStickerPackIntent(pack)
        for (packageName in WHATSAPP_PACKAGES) {
            val intent = Intent(baseIntent).setPackage(packageName)
            if (intent.resolveActivity(context.packageManager) == null) continue
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return runCatching { context.startActivity(baseIntent) }.isSuccess
    }
}
