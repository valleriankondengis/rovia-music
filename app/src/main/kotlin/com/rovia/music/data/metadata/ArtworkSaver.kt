package com.rovia.music.data.metadata

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Saves embedded cover art as an image file in Pictures/Rovia, named after
 * the song. Writing through MediaStore needs no storage permission on
 * Android 10 and later.
 */
object ArtworkSaver {
    const val RELATIVE_PATH = "Pictures/Rovia"

    /** Writes [bytes] and returns the saved file name, or null on failure. */
    suspend fun save(
        context: Context,
        bytes: ByteArray,
        songTitle: String?,
        fallbackName: String?,
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val baseName = songTitle?.takeIf(String::isNotBlank)
                ?: fallbackName?.substringBeforeLast('.')?.takeIf(String::isNotBlank)
                ?: "cover"
            val (extension, mimeType) = when {
                bytes.isJpeg() -> "jpg" to "image/jpeg"
                bytes.isPng() -> "png" to "image/png"
                else -> "jpg" to "image/jpeg"
            }
            val displayName = "${sanitizeFileName(baseName)}.$extension"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null
            try {
                resolver.openOutputStream(uri, "w")?.use { stream ->
                    stream.write(bytes)
                } ?: return@runCatching null
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            val doneValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            resolver.query(
                uri,
                arrayOf(MediaStore.Images.Media.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0).takeIf(String::isNotBlank)
                } else {
                    null
                }
            } ?: displayName
        }.getOrNull()
    }

    private fun ByteArray.isJpeg(): Boolean =
        size >= 3 && this[0] == 0xFF.toByte() && this[1] == 0xD8.toByte() && this[2] == 0xFF.toByte()

    private fun ByteArray.isPng(): Boolean =
        size >= 8 && this[0] == 0x89.toByte() && this[1] == 0x50.toByte() &&
            this[2] == 0x4E.toByte() && this[3] == 0x47.toByte()

    private fun sanitizeFileName(name: String): String {
        val cleaned = name
            .map { char -> if (char.isLetterOrDigit() || char in " .,_-()[]&'") char else '_' }
            .joinToString("")
            .trim()
            .trim('.', ' ')
        return cleaned.take(100).ifBlank { "cover" }
    }
}
