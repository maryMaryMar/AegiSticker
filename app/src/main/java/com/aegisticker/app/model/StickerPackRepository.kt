package com.aegisticker.app.model

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Stores sticker packs on the device's internal storage under
 * `filesDir/packs/<id>/`. No external servers or storage permissions are used.
 */
class StickerPackRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    private val packsDir: File
        get() = File(appContext.filesDir, "packs").apply { mkdirs() }

    fun listPacks(): List<StickerPack> =
        packsDir.listFiles { f -> f.isDirectory }
            ?.mapNotNull { loadPack(it.name) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()

    fun getPack(identifier: String): StickerPack? = loadPack(identifier)

    fun createPack(name: String, publisher: String): StickerPack {
        val pack = StickerPack(
            identifier = generateId(),
            name = name,
            publisher = publisher,
            trayImageFile = StickerPack.TRAY_IMAGE_FILE,
            stickers = emptyList()
        )
        savePack(pack)
        return pack
    }

    fun savePack(pack: StickerPack) {
        val dir = packDir(pack.identifier)
        dir.mkdirs()
        File(dir, METADATA_FILE).writeText(pack.toJson().toString(2))
    }

    fun deletePack(identifier: String) {
        packDir(identifier).deleteRecursively()
    }

    fun packDir(identifier: String): File = File(packsDir, identifier)

    fun readStickerBytes(pack: StickerPack, fileName: String): ByteArray? {
        val file = File(packDir(pack.identifier), fileName)
        return if (file.exists()) file.readBytes() else null
    }

    fun writeSticker(pack: StickerPack, fileName: String, bytes: ByteArray) {
        File(packDir(pack.identifier), fileName).writeBytes(bytes)
    }

    fun writeTrayIcon(pack: StickerPack, bitmap: Bitmap) {
        val file = File(packDir(pack.identifier), pack.trayImageFile)
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    fun addSticker(pack: StickerPack, bytes: ByteArray, emojis: List<String> = emptyList()): StickerPack {
        val fileName = "sticker_${pack.stickers.size}.webp"
        writeSticker(pack, fileName, bytes)
        val updated = pack.copy(stickers = pack.stickers + Sticker(fileName, emojis))
        savePack(updated)
        return updated
    }

    fun loadTrayIcon(pack: StickerPack): Bitmap? {
        val file = File(packDir(pack.identifier), pack.trayImageFile)
        return if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
    }

    private fun loadPack(identifier: String): StickerPack? {
        val file = File(packDir(identifier), METADATA_FILE)
        if (!file.exists()) return null
        return runCatching { StickerPack.fromJson(JSONObject(file.readText())) }.getOrNull()
    }

    private fun generateId(): String =
        UUID.randomUUID().toString().replace("-", "").take(16)

    companion object {
        const val METADATA_FILE = "metadata.json"
        const val MIN_STICKERS = 3
        const val MAX_STICKERS = 30
    }
}
