package com.aegisticker.app.util

import android.content.Context
import android.content.Intent
import android.util.Log
import com.aegisticker.app.StickerContract
import com.aegisticker.app.data.StickerPack

/** Builds the official WhatsApp "add sticker pack" hand-off intent. */
object WhatsAppIntents {

    private const val TAG = "WhatsAppIntents"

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
     * Resolves the intent that must be handed to an
     * [androidx.activity.result.ActivityResultLauncher].
     *
     * WhatsApp checks [android.app.Activity.getCallingPackage] against the sticker pack
     * authority, so the intent has to be launched with `startActivityForResult`:
     * FLAG_ACTIVITY_NEW_TASK is never added, because it clears the caller identity and
     * WhatsApp then refuses the pack without reporting why.
     *
     * Tries the consumer app, then WhatsApp Business, then the implicit intent. Never
     * returns null so the caller can always report a missing WhatsApp via
     * ActivityNotFoundException.
     */
    fun resolveIntent(context: Context, pack: StickerPack): Intent? {
        val baseIntent = enableStickerPackIntent(pack)
        val packageManager = context.packageManager
        for (packageName in WHATSAPP_PACKAGES) {
            val explicitIntent = Intent(baseIntent).setPackage(packageName)
            if (explicitIntent.resolveActivity(packageManager) != null) {
                Log.d(TAG, "Resolved $packageName for pack ${pack.identifier}")
                return explicitIntent
            }
        }
        Log.d(TAG, "No WhatsApp package resolves the action; using the implicit intent")
        return baseIntent
    }
}
