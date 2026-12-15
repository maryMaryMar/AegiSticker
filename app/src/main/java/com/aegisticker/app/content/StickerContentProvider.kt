package com.aegisticker.app.content

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.TextUtils
import android.util.Log
import com.aegisticker.app.StickerContract
import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.StickerPack
import java.io.File

/**
 * WhatsApp sticker content provider (authority `com.aegisticker.app.stickercontentprovider`).
 *
 * The URI contract, cursor column names and Matcher codes follow the official WhatsApp
 * sample (`WhatsApp/stickers`). Packs are served straight from local storage, so there is no
 * asset bundle and no server involved.
 */
class StickerContentProvider : ContentProvider() {

    private var repository: PackRepository? = null

    private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
        addURI(StickerContract.AUTHORITY, METADATA, METADATA_CODE)
        addURI(StickerContract.AUTHORITY, "$METADATA/*", METADATA_CODE_FOR_SINGLE_PACK)
        addURI(StickerContract.AUTHORITY, "$STICKERS/*", STICKERS_CODE)
        addURI(StickerContract.AUTHORITY, "$STICKERS_ASSET/*/*", STICKERS_ASSET_CODE)
    }

    override fun onCreate(): Boolean {
        val currentContext = context ?: return false
        val authority = StickerContract.AUTHORITY
        check(authority.startsWith(currentContext.packageName)) {
            "The provider authority ($authority) must start with the package name: ${currentContext.packageName}"
        }
        repository = PackRepository(currentContext)
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val packs = repository ?: throw IllegalStateException("Provider is not ready")
        val matchCode = matcher.match(uri)
        Log.d(
            TAG,
            "query $uri (code=$matchCode, projection=${projection?.joinToString()}, selection=$selection)",
        )
        val cursor = when (matchCode) {
            METADATA_CODE -> packInfoCursor(uri, packs.listPacks())
            METADATA_CODE_FOR_SINGLE_PACK -> {
                val identifier = uri.lastPathSegment.orEmpty()
                packInfoCursor(uri, listOfNotNull(packs.getPack(identifier)))
            }
            STICKERS_CODE -> stickerCursor(uri, uri.lastPathSegment.orEmpty(), packs)
            else -> {
                Log.w(TAG, "query: unknown URI $uri")
                throw IllegalArgumentException("Unknown URI: $uri")
            }
        }
        Log.d(TAG, "query $uri -> ${cursor.count} row(s)")
        return cursor
    }

    override fun getType(uri: Uri): String = when (matcher.match(uri)) {
        METADATA_CODE -> "vnd.android.cursor.dir/vnd.${StickerContract.AUTHORITY}.$METADATA"
        METADATA_CODE_FOR_SINGLE_PACK -> "vnd.android.cursor.item/vnd.${StickerContract.AUTHORITY}.$METADATA"
        STICKERS_CODE -> "vnd.android.cursor.dir/vnd.${StickerContract.AUTHORITY}.$STICKERS"
        STICKERS_ASSET_CODE ->
            if (uri.lastPathSegment.orEmpty().endsWith(".png", ignoreCase = true)) "image/png" else "image/webp"
        else -> throw IllegalArgumentException("Unknown URI: $uri")
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        Log.d(TAG, "openAssetFile $uri (mode=$mode)")
        if (matcher.match(uri) != STICKERS_ASSET_CODE) {
            Log.w(TAG, "openAssetFile: not a sticker asset URI: $uri")
            return null
        }
        return runCatching { getAsset(uri) }
            .onFailure { failure -> Log.w(TAG, "openAssetFile failed for $uri", failure) }
            .getOrNull()
    }

    private fun packInfoCursor(uri: Uri, stickerPacks: List<StickerPack>): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                STICKER_PACK_IDENTIFIER_IN_QUERY,
                STICKER_PACK_NAME_IN_QUERY,
                STICKER_PACK_PUBLISHER_IN_QUERY,
                STICKER_PACK_ICON_IN_QUERY,
                ANDROID_APP_DOWNLOAD_LINK_IN_QUERY,
                IOS_APP_DOWNLOAD_LINK_IN_QUERY,
                PUBLISHER_EMAIL,
                PUBLISHER_WEBSITE,
                PRIVACY_POLICY_WEBSITE,
                LICENSE_AGREEMENT_WEBSITE,
                IMAGE_DATA_VERSION,
                AVOID_CACHE,
                ANIMATED_STICKER_PACK,
            ),
        )
        for (pack in stickerPacks) {
            cursor.newRow()
                .add(pack.identifier)
                .add(pack.name)
                .add(pack.publisher)
                .add(pack.trayImageFile)
                // The official WhatsApp sample sends empty strings, never null, for the
                // store links when the stickers do not have them.
                .add("")
                .add("")
                .add(pack.publisherEmail)
                .add(pack.publisherWebsite)
                .add(pack.privacyPolicyWebsite)
                .add(pack.licenseAgreementWebsite)
                .add(pack.imageDataVersion)
                .add(if (pack.avoidCache) 1 else 0)
                .add(if (pack.animated) 1 else 0)
        }
        cursor.setNotificationUri(context?.contentResolver, uri)
        return cursor
    }

    private fun stickerCursor(uri: Uri, identifier: String, packs: PackRepository): Cursor {
        // Published WhatsApp columns only: sticker_file_name, sticker_emoji and
        // sticker_accessibility_text. A sound file column is not part of that contract, so
        // it is deliberately omitted to keep the cursor exactly as the consumer expects.
        val cursor = MatrixCursor(
            arrayOf(
                STICKER_FILE_NAME_IN_QUERY,
                STICKER_FILE_EMOJI_IN_QUERY,
                STICKER_FILE_ACCESSIBILITY_TEXT_IN_QUERY,
            ),
        )
        val pack = packs.getPack(identifier)
        if (pack == null) {
            Log.w(TAG, "stickers query for an unknown pack: $identifier")
        } else {
            for (sticker in pack.stickers) {
                cursor.addRow(
                    arrayOf(
                        sticker.fileName,
                        TextUtils.join(",", sticker.emojis),
                        sticker.accessibilityText,
                    ),
                )
            }
            Log.d(TAG, "stickers for $identifier: ${pack.stickers.size} row(s)")
        }
        cursor.setNotificationUri(context?.contentResolver, uri)
        return cursor
    }

    private fun getAsset(uri: Uri): AssetFileDescriptor? {
        val packs = repository ?: return null
        val segments = uri.pathSegments
        if (segments.size != 3) {
            throw IllegalArgumentException("The URI must have 3 path segments: $uri")
        }
        val identifier = segments[1]
        val fileName = segments[2]
        if (TextUtils.isEmpty(identifier) || TextUtils.isEmpty(fileName)) {
            throw IllegalArgumentException("Empty path segment in $uri")
        }

        val pack = packs.getPack(identifier) ?: run {
            Log.w(TAG, "asset for an unknown pack: $identifier")
            return null
        }
        val file = when (fileName) {
            pack.trayImageFile -> packs.trayFile(pack)
            else -> packs.stickerFile(identifier, fileName)
        } ?: run {
            Log.w(TAG, "asset $identifier/$fileName does not exist")
            return null
        }

        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        Log.d(TAG, "serving $identifier/$fileName (${file.length()} bytes)")
        return AssetFileDescriptor(descriptor, 0L, file.length())
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        throw UnsupportedOperationException("Insert is not supported")
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        throw UnsupportedOperationException("Delete is not supported")
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int {
        throw UnsupportedOperationException("Update is not supported")
    }

    companion object {
        /**
         * Do not rename these columns: WhatsApp reads them by name.
         */
        const val STICKER_PACK_IDENTIFIER_IN_QUERY = "sticker_pack_identifier"
        const val STICKER_PACK_NAME_IN_QUERY = "sticker_pack_name"
        const val STICKER_PACK_PUBLISHER_IN_QUERY = "sticker_pack_publisher"
        const val STICKER_PACK_ICON_IN_QUERY = "sticker_pack_icon"
        const val ANDROID_APP_DOWNLOAD_LINK_IN_QUERY = "android_play_store_link"
        const val IOS_APP_DOWNLOAD_LINK_IN_QUERY = "ios_app_download_link"
        const val PUBLISHER_EMAIL = "sticker_pack_publisher_email"
        const val PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
        const val PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy_website"
        const val LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement_website"
        const val IMAGE_DATA_VERSION = "image_data_version"
        const val AVOID_CACHE = "whatsapp_will_not_cache_stickers"
        const val ANIMATED_STICKER_PACK = "animated_sticker_pack"

        const val STICKER_FILE_NAME_IN_QUERY = "sticker_file_name"
        const val STICKER_FILE_EMOJI_IN_QUERY = "sticker_emoji"
        const val STICKER_FILE_ACCESSIBILITY_TEXT_IN_QUERY = "sticker_accessibility_text"

        private const val TAG = "StickerContentProvider"

        private const val METADATA = "metadata"
        private const val STICKERS = "stickers"
        private const val STICKERS_ASSET = "stickers_asset"

        private const val METADATA_CODE = 1
        private const val METADATA_CODE_FOR_SINGLE_PACK = 2
        private const val STICKERS_CODE = 3
        private const val STICKERS_ASSET_CODE = 4
    }
}
