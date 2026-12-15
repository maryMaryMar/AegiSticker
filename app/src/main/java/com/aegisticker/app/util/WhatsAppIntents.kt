package com.aegisticker.app.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import com.aegisticker.app.StickerContract
import com.aegisticker.app.data.StickerPack

/** Launches WhatsApp's official "add sticker pack" hand-off. */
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
     * Tries the consumer app, then WhatsApp Business. When neither package resolves the
     * action, the implicit intent is still attempted as a last resort. Returns false (and
     * logs why) when WhatsApp is missing or refuses every variant.
     */
    fun launch(context: Context, pack: StickerPack): Boolean {
        val baseIntent = prepare(context, enableStickerPackIntent(pack))
        for (packageName in WHATSAPP_PACKAGES) {
            val intent = prepare(context, Intent(baseIntent).setPackage(packageName))
            if (intent.resolveActivity(context.packageManager) == null) continue
            if (start(context, intent, packageName)) return true
        }
        return start(context, baseIntent, null)
    }

    /**
     * An Activity resolves the intent on its own task, so no flag is added there; only a
     * non-Activity context (service, receiver, application) needs FLAG_ACTIVITY_NEW_TASK.
     */
    private fun prepare(context: Context, intent: Intent): Intent =
        if (context is Activity) intent else intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun start(context: Context, intent: Intent, packageName: String?): Boolean =
        runCatching { context.startActivity(intent) }
            .onFailure { failure ->
                Log.w(
                    TAG,
                    "Could not hand the sticker pack to ${packageName ?: "WhatsApp (implicit)"}",
                    failure,
                )
            }
            .isSuccess
}
