package com.aegisticker.app.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * A single sticker inside a pack. [fileName] points to a file stored in the
 * pack directory (a .webp file, static or animated).
 */
data class Sticker(
    val fileName: String,
    val emojis: List<String>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("image_file", fileName)
        put("emojis", JSONArray(emojis))
    }

    companion object {
        fun fromJson(json: JSONObject): Sticker = Sticker(
            fileName = json.optString("image_file"),
            emojis = json.optJSONArray("emojis")?.let { arr ->
                (0 until arr.length()).map { arr.getString(it) }
            } ?: emptyList()
        )
    }
}

/**
 * A WhatsApp sticker pack. Serializes to the flat JSON shape that the
 * WhatsApp StickerContentProvider protocol expects (image_data_version = 1).
 */
data class StickerPack(
    val identifier: String,
    val name: String,
    val publisher: String,
    val trayImageFile: String,
    val stickers: List<Sticker>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("identifier", identifier)
        put("name", name)
        put("publisher", publisher)
        put("tray_image_file", trayImageFile)
        put("image_data_version", IMAGE_DATA_VERSION)
        put("avoid_cache", false)
        put("publisher_email", "")
        put("publisher_website", "")
        put("privacy_policy_website", "")
        put("license_agreement_website", "")
        put("stickers", JSONArray().apply {
            stickers.forEach { put(it.toJson()) }
        })
    }

    companion object {
        const val TRAY_IMAGE_FILE = "tray_icon.png"
        const val IMAGE_DATA_VERSION = "1"

        fun fromJson(json: JSONObject): StickerPack {
            val stickersArr = json.optJSONArray("stickers") ?: JSONArray()
            val stickers = (0 until stickersArr.length()).map { i ->
                Sticker.fromJson(stickersArr.getJSONObject(i))
            }
            return StickerPack(
                identifier = json.optString("identifier"),
                name = json.optString("name"),
                publisher = json.optString("publisher"),
                trayImageFile = json.optString("tray_image_file", TRAY_IMAGE_FILE),
                stickers = stickers
            )
        }
    }
}
