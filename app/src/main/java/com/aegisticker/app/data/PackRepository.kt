package com.aegisticker.app.data

import android.content.Context
import android.net.Uri
import com.aegisticker.app.StickerContract
import com.aegisticker.app.media.TrayIconGenerator
import com.aegisticker.app.media.WebpChunks
import com.aegisticker.app.validation.StickerSpec
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Local sticker pack storage: every pack lives in `filesDir/packs/<identifier>/` with its
 * `pack.json`, its `tray.png` and one WebP file per sticker. No network, no database.
 */
class PackRepository(private val context: Context) {

    fun packsRoot(): File = File(context.filesDir, PACKS_DIRECTORY).apply {
        if (!exists() && !mkdirs()) error("Could not create $absolutePath")
    }

    @Synchronized
    fun listPacks(): List<StickerPack> {
        val directories = packsRoot().listFiles { file -> file.isDirectory } ?: return emptyList()
        return directories
            .mapNotNull { directory -> readPack(directory) }
            .sortedBy { pack -> pack.name.lowercase(Locale.ROOT) }
    }

    @Synchronized
    fun getPack(identifier: String): StickerPack? = readPack(packDir(identifier))

    @Synchronized
    fun createPack(
        name: String,
        publisher: String = DEFAULT_PUBLISHER,
        publisherEmail: String = DEFAULT_PUBLISHER_EMAIL,
        publisherWebsite: String = DEFAULT_PUBLISHER_WEBSITE,
        privacyPolicyWebsite: String = DEFAULT_PRIVACY_POLICY,
        licenseAgreementWebsite: String = DEFAULT_LICENSE_AGREEMENT,
    ): StickerPack {
        val cleanName = name.trim().ifBlank { "Sticker pack" }.take(StickerSpec.MAX_PACK_NAME_LENGTH)
        val identifier = uniqueIdentifier(cleanName)
        val directory = packDir(identifier)
        check(directory.mkdirs()) { "Could not create ${directory.absolutePath}" }

        val trayFile = File(directory, StickerPack.TRAY_FILE_NAME)
        trayFile.writeBytes(TrayIconGenerator.generate(cleanName))

        val pack = StickerPack(
            identifier = identifier,
            name = cleanName,
            publisher = publisher,
            publisherEmail = publisherEmail,
            publisherWebsite = publisherWebsite,
            privacyPolicyWebsite = privacyPolicyWebsite,
            licenseAgreementWebsite = licenseAgreementWebsite,
            trayImageFile = StickerPack.TRAY_FILE_NAME,
            imageDataVersion = "1",
            avoidCache = true,
            animated = false,
            stickers = emptyList(),
        )
        writePack(pack)
        notifyProvider()
        return pack
    }

    @Synchronized
    fun addSticker(
        identifier: String,
        webpBytes: ByteArray,
        animated: Boolean,
        durationMs: Int = 0,
        emojis: List<String> = Sticker.DEFAULT_EMOJIS,
    ): StickerPack {
        val pack = getPack(identifier) ?: error("Unknown sticker pack: $identifier")
        require(pack.stickers.size < StickerSpec.MAX_STICKERS_PER_PACK) {
            "A sticker pack can hold at most ${StickerSpec.MAX_STICKERS_PER_PACK} stickers"
        }
        val dimensions = WebpChunks.imageDimensions(webpBytes)
            ?: error("The sticker data is not a readable WebP file")

        val directory = packDir(identifier)
        val fileName = nextStickerFileName(directory)
        val target = File(directory, fileName)
        target.writeBytes(webpBytes)

        return try {
            val sticker = Sticker(
                fileName = fileName,
                animated = animated,
                sizeBytes = webpBytes.size.toLong(),
                width = dimensions[0],
                height = dimensions[1],
                durationMs = durationMs,
                emojis = emojis,
            )
            val updated = pack.withStickers(pack.stickers + sticker)
            writePack(updated)
            notifyProvider()
            updated
        } catch (failure: Throwable) {
            target.delete()
            throw failure
        }
    }

    @Synchronized
    fun deleteSticker(identifier: String, fileName: String): StickerPack? {
        val pack = getPack(identifier) ?: return null
        val remaining = pack.stickers.filterNot { it.fileName == fileName }
        if (remaining.size == pack.stickers.size) return pack
        File(packDir(identifier), fileName).delete()
        val updated = pack.withStickers(remaining)
        writePack(updated)
        notifyProvider()
        return updated
    }

    @Synchronized
    fun deletePack(identifier: String) {
        packDir(identifier).deleteRecursively()
        notifyProvider()
    }

    @Synchronized
    fun writeTrayIcon(identifier: String, pngBytes: ByteArray) {
        val pack = getPack(identifier) ?: return
        val directory = packDir(identifier)
        File(directory, StickerPack.TRAY_FILE_NAME).writeBytes(pngBytes)
        val updated = pack.copy(
            trayImageFile = StickerPack.TRAY_FILE_NAME,
            imageDataVersion = pack.bumpVersion(),
        )
        writePack(updated)
        notifyProvider()
    }

    /** The sticker file, or null when the name is unknown or tries to escape the pack folder. */
    fun stickerFile(identifier: String, fileName: String): File? {
        if (fileName != File(fileName).name) return null
        val pack = getPack(identifier) ?: return null
        if (pack.stickers.none { it.fileName == fileName }) return null
        val file = File(packDir(identifier), fileName)
        return file.takeIf { it.isFile }
    }

    fun trayFile(pack: StickerPack): File? {
        val name = pack.trayImageFile ?: return null
        if (name != File(name).name) return null
        return File(packDir(pack.identifier), name).takeIf { it.isFile }
    }

    fun packDir(identifier: String): File = File(packsRoot(), identifier)

    private fun readPack(directory: File): StickerPack? {
        val file = File(directory, StickerPack.PACK_FILE_NAME)
        if (!file.isFile) return null
        return runCatching {
            val pack = StickerPack.fromJson(JSONObject(file.readText()))
            if (pack.identifier != directory.name) pack.copy(identifier = directory.name) else pack
        }.getOrNull()
    }

    private fun writePack(pack: StickerPack) {
        val directory = packDir(pack.identifier)
        if (!directory.exists() && !directory.mkdirs()) {
            error("Could not create ${directory.absolutePath}")
        }
        val target = File(directory, StickerPack.PACK_FILE_NAME)
        val temporary = File(directory, "${StickerPack.PACK_FILE_NAME}.tmp")
        temporary.writeText(pack.toJson().toString(2))
        if (!temporary.renameTo(target)) {
            target.writeText(temporary.readText())
            temporary.delete()
        }
    }

    private fun nextStickerFileName(directory: File): String {
        val used = directory.listFiles()
            ?.mapNotNull { STICKER_NAME_REGEX.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }
            ?.maxOrNull() ?: 0
        return "${used + 1}.webp"
    }

    private fun uniqueIdentifier(name: String): String {
        val base = name.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "pack" }
            .take(40)
        while (true) {
            val suffix = UUID.randomUUID().toString().replace("-", "").take(6)
            val identifier = "${base}_$suffix"
            if (!packDir(identifier).exists()) return identifier
        }
    }

    private fun notifyProvider() {
        runCatching {
            context.contentResolver.notifyChange(Uri.parse(StickerContract.metadataUri()), null)
        }
    }

    companion object {
        const val PACKS_DIRECTORY = "packs"

        private const val DEFAULT_PUBLISHER = "AegiSticker"
        private const val DEFAULT_PUBLISHER_EMAIL = "support@aegisticker.app"
        private const val DEFAULT_PUBLISHER_WEBSITE = "https://aegisticker.app"
        private const val DEFAULT_PRIVACY_POLICY = "https://aegisticker.app/privacy"
        private const val DEFAULT_LICENSE_AGREEMENT = "https://aegisticker.app/license"

        private val STICKER_NAME_REGEX = Regex("(\\d+)\\.webp")
    }
}
