package com.aegisticker.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File

/**
 * Decodes sticker/tray thumbnails at a reduced sample size and keeps a small LRU cache so
 * the grids stay smooth without pulling in an image loading library.
 */
object ThumbnailLoader {

    private val cache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun load(file: File?, sampleSize: Int): Bitmap? {
        if (file == null || !file.isFile) return null
        val key = "${file.absolutePath}:${file.lastModified()}:$sampleSize"
        cache.get(key)?.let { return it }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize.coerceAtLeast(1)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull() ?: return null
        cache.put(key, bitmap)
        return bitmap
    }
}
