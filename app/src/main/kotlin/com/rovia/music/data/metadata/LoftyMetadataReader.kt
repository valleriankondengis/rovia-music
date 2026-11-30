package com.rovia.music.data.metadata

import android.content.Context
import android.net.Uri
import android.util.Log
import com.rovia.music.data.mediastore.LocalAudioTrack
import com.rovia.music.uniffi.loftyReadMetadata
import com.rovia.music.uniffi.loftyReadCover
import com.rovia.music.uniffi.loftySupported
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LoftyMetadataReader {
    fun isSupported(track: LocalAudioTrack): Boolean {
        val extension = track.displayName
            ?.substringAfterLast('.', "")
            .orEmpty()
            .ifBlank {
                track.mimeType?.substringAfter('/', "") ?: ""
            }
        return runCatching { loftySupported(extension) }.getOrDefault(false)
    }

    /** Reads tags through lofty from a read-only fd. Returns null when lofty cannot read the file. */
    /** Reads the front cover image bytes through lofty. Returns null when there is no cover. */
    suspend fun readCoverBytes(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                loftyReadCover(descriptor.detachFd())
            }
        } catch (e: Exception) {
            Log.e("LoftyMetadataReader", "lofty cover read failed for $uri", e)
            null
        }
    }

    suspend fun read(context: Context, uri: Uri): LoftyMetadata? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                loftyReadMetadata(descriptor.detachFd()).toLoftyMetadata().also { metadata ->
                    Log.d(
                        "LoftyMetadataReader",
                        "lofty read ok: title=${metadata.title} isrc=${metadata.isrc} " +
                            "hasCover=${metadata.hasCover} lyrics=${metadata.rawLyrics != null}",
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("LoftyMetadataReader", "lofty read failed for $uri", e)
            null
        }
    }
}

