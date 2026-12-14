package com.aegisticker.app.content

import android.content.ContentResolver
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aegisticker.app.StickerContract
import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.StickerPack
import com.aegisticker.app.media.SamplePackFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device contract test for [StickerContentProvider]: the URIs, the cursor columns and
 * the asset descriptors WhatsApp expects. Instrumentation runs inside this app's process,
 * so it also proves the provider works with the declared read permission.
 */
@RunWith(AndroidJUnit4::class)
class StickerContentProviderInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun providerServesMetadataStickersAndAssets() {
        val repository = PackRepository(context)
        repository.listPacks()
            .filter { it.name == TEST_PACK_NAME }
            .forEach { repository.deletePack(it.identifier) }

        val pack = SamplePackFactory.create(repository, TEST_PACK_NAME)
        try {
            val resolver = context.contentResolver
            assertMetadata(resolver, pack)
            assertStickerList(resolver, pack)
            assertAssets(resolver, pack)
        } finally {
            repository.deletePack(pack.identifier)
        }
    }

    private fun assertMetadata(resolver: ContentResolver, pack: StickerPack) {
        val allPacksUri = Uri.parse("content://${StickerContract.AUTHORITY}/metadata")
        assertEquals(
            "vnd.android.cursor.dir/vnd.${StickerContract.AUTHORITY}.metadata",
            resolver.getType(allPacksUri),
        )

        val allPacks = resolver.query(allPacksUri, null, null, null, null)
        assertNotNull(allPacks)
        allPacks!!.use { cursor ->
            assertTrue(cursor.count >= 1)
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getString(column(cursor, StickerContentProvider.STICKER_PACK_IDENTIFIER_IN_QUERY)) != pack.identifier) {
                    continue
                }
                found = true
                assertEquals(
                    pack.name,
                    cursor.getString(column(cursor, StickerContentProvider.STICKER_PACK_NAME_IN_QUERY)),
                )
                assertEquals(
                    pack.publisher,
                    cursor.getString(column(cursor, StickerContentProvider.STICKER_PACK_PUBLISHER_IN_QUERY)),
                )
                assertEquals(
                    pack.trayImageFile,
                    cursor.getString(column(cursor, StickerContentProvider.STICKER_PACK_ICON_IN_QUERY)),
                )
                val email = cursor.getString(column(cursor, StickerContentProvider.PUBLISHER_EMAIL))
                assertTrue(!email.isNullOrEmpty() && email.contains("@"))
                assertEquals(1, cursor.getInt(column(cursor, StickerContentProvider.AVOID_CACHE)))
                assertEquals(1, cursor.getInt(column(cursor, StickerContentProvider.ANIMATED_STICKER_PACK)))
                assertFalse(
                    cursor.getString(column(cursor, StickerContentProvider.IMAGE_DATA_VERSION)).isNullOrEmpty(),
                )
            }
            assertTrue(found)
        }

        val singlePackUri = Uri.parse("content://${StickerContract.AUTHORITY}/metadata/${pack.identifier}")
        assertEquals(
            "vnd.android.cursor.item/vnd.${StickerContract.AUTHORITY}.metadata",
            resolver.getType(singlePackUri),
        )
        resolver.query(singlePackUri, null, null, null, null)!!.use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals(
                pack.identifier,
                cursor.getString(column(cursor, StickerContentProvider.STICKER_PACK_IDENTIFIER_IN_QUERY)),
            )
        }

        val unknownPackUri = Uri.parse("content://${StickerContract.AUTHORITY}/metadata/does_not_exist")
        resolver.query(unknownPackUri, null, null, null, null)!!.use { cursor ->
            assertEquals(0, cursor.count)
        }
    }

    private fun assertStickerList(resolver: ContentResolver, pack: StickerPack) {
        val uri = Uri.parse("content://${StickerContract.AUTHORITY}/stickers/${pack.identifier}")
        assertEquals(
            "vnd.android.cursor.dir/vnd.${StickerContract.AUTHORITY}.stickers",
            resolver.getType(uri),
        )
        resolver.query(uri, null, null, null, null)!!.use { cursor ->
            assertEquals(pack.stickers.size, cursor.count)
            val names = ArrayList<String>()
            while (cursor.moveToNext()) {
                names += cursor.getString(column(cursor, StickerContentProvider.STICKER_FILE_NAME_IN_QUERY))
                val emojis = cursor.getString(column(cursor, StickerContentProvider.STICKER_FILE_EMOJI_IN_QUERY))
                assertFalse(emojis.isNullOrEmpty())
            }
            assertEquals(pack.stickers.map { it.fileName }, names)
        }
    }

    private fun assertAssets(resolver: ContentResolver, pack: StickerPack) {
        val trayUri = assetUri(pack, pack.trayImageFile!!)
        assertEquals("image/png", resolver.getType(trayUri))
        resolver.openAssetFileDescriptor(trayUri, "r")!!.use { descriptor ->
            assertTrue(descriptor.length > 0)
        }

        val sticker = pack.stickers.first()
        val stickerUri = assetUri(pack, sticker.fileName)
        assertEquals("image/webp", resolver.getType(stickerUri))
        resolver.openAssetFileDescriptor(stickerUri, "r")!!.use { descriptor ->
            assertEquals(sticker.sizeBytes, descriptor.length)
        }

        assertNull(resolver.openAssetFileDescriptor(assetUri(pack, "missing.webp"), "r"))
        assertNull(resolver.openAssetFileDescriptor(assetUri(pack, "../pack.json"), "r"))
        assertNull(
            resolver.openAssetFileDescriptor(
                Uri.parse("content://${StickerContract.AUTHORITY}/stickers_asset/nope/tray.png"),
                "r",
            ),
        )
    }

    private fun assetUri(pack: StickerPack, fileName: String): Uri =
        Uri.parse("content://${StickerContract.AUTHORITY}/stickers_asset/${pack.identifier}/$fileName")

    private fun column(cursor: android.database.Cursor, name: String): Int =
        cursor.getColumnIndexOrThrow(name)

    private companion object {
        const val TEST_PACK_NAME = "Aegi Provider Test Pack"
    }
}
