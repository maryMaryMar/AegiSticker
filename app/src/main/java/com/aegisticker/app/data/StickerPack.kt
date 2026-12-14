package com.aegisticker.app.data

import com.aegisticker.app.validation.StickerSpec
import org.json.JSONArray
import org.json.JSONObject

/** One sticker file inside a pack. */
data class Sticker(
    val fileName: String,
    val animated: Boolean = false,
    val sizeBytes: Long = 0L,
    val width: Int = StickerSpec.STICKER_SIZE,
    val height: Int = StickerSpec.STICKER_SIZE,
    val durationMs: Int = 0,
    val emojis: List<String> = DEFAULT_EMOJIS,
    val accessibilityText: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("fileName", fileName)
        put("animated", animated)
        put("sizeBytes", sizeBytes)
        put("width", width)
        put("height", height)
        put("durationMs", durationMs)
        put("emojis", JSONArray().apply { emojis.forEach { put(it) } })
        accessibilityText?.let { put("accessibilityText", it) }
    }

    companion object {
        val DEFAULT_EMOJIS = listOf("\uD83D\uDE00")

        fun fromJson(json: JSONObject): Sticker {
            val emojiArray = json.optJSONArray("emojis")
            val emojis = if (emojiArray == null) DEFAULT_EMOJIS else buildList {
                for (index in 0 until emojiArray.length()) {
                    val emoji = emojiArray.optString(index)
                    if (emoji.isNotEmpty()) add(emoji)
                }
            }.ifEmpty { DEFAULT_EMOJIS }
            return Sticker(
                fileName = json.getString("fileName"),
                animated = json.optBoolean("animated", false),
                sizeBytes = json.optLong("sizeBytes", 0L),
                width = json.optInt("width", StickerSpec.STICKER_SIZE),
                height = json.optInt("height", StickerSpec.STICKER_SIZE),
                durationMs = json.optInt("durationMs", 0),
                emojis = emojis,
                accessibilityText = json.optString("accessibilityText").takeIf { it.isNotEmpty() },
            )
        }
    }
}

/** A WhatsApp sticker pack stored under `filesDir/packs/<identifier>/`. */
data class StickerPack(
    val identifier: String,
    val name: String,
    val publisher: String,
    val publisherEmail: String,
    val publisherWebsite: String,
    val privacyPolicyWebsite: String,
    val licenseAgreementWebsite: String,
    val trayImageFile: String?,
    val imageDataVersion: String,
    val avoidCache: Boolean,
    val animated: Boolean,
    val stickers: List<Sticker> = emptyList(),
) {
    val stickerCount: Int get() = stickers.size

    fun withStickers(stickers: List<Sticker>, bumpVersion: Boolean = true): StickerPack = copy(
        stickers = stickers,
        animated = stickers.any { it.animated },
        imageDataVersion = if (bumpVersion) bumpVersion() else imageDataVersion,
    )

    fun bumpVersion(): String = ((imageDataVersion.toIntOrNull() ?: 0) + 1).toString()

    fun toJson(): JSONObject = JSONObject().apply {
        put("identifier", identifier)
        put("name", name)
        put("publisher", publisher)
        put("publisherEmail", publisherEmail)
        put("publisherWebsite", publisherWebsite)
        put("privacyPolicyWebsite", privacyPolicyWebsite)
        put("licenseAgreementWebsite", licenseAgreementWebsite)
        put("trayImageFile", trayImageFile ?: JSONObject.NULL)
        put("imageDataVersion", imageDataVersion)
        put("avoidCache", avoidCache)
        put("animated", animated)
        put("stickers", JSONArray().apply { stickers.forEach { put(it.toJson()) } })
    }

    companion object {
        const val PACK_FILE_NAME = "pack.json"
        const val TRAY_FILE_NAME = "tray.png"

        fun fromJson(json: JSONObject): StickerPack {
            val stickerArray = json.optJSONArray("stickers")
            val stickers = if (stickerArray == null) emptyList() else buildList {
                for (index in 0 until stickerArray.length()) {
                    stickerArray.optJSONObject(index)?.let { add(Sticker.fromJson(it)) }
                }
            }
            return StickerPack(
                identifier = json.getString("identifier"),
                name = json.optString("name", "Sticker pack"),
                publisher = json.optString("publisher", "AegiSticker"),
                publisherEmail = json.optString("publisherEmail", ""),
                publisherWebsite = json.optString("publisherWebsite", ""),
                privacyPolicyWebsite = json.optString("privacyPolicyWebsite", ""),
                licenseAgreementWebsite = json.optString("licenseAgreementWebsite", ""),
                trayImageFile = json.optString("trayImageFile").takeIf { it.isNotEmpty() },
                imageDataVersion = json.optString("imageDataVersion", "1"),
                avoidCache = json.optBoolean("avoidCache", false),
                animated = json.optBoolean("animated", false),
                stickers = stickers,
            )
        }
    }
}
