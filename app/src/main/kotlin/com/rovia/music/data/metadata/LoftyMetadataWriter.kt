package com.rovia.music.data.metadata

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.rovia.music.data.mediastore.LocalAudioTrack
import com.rovia.music.uniffi.loftyEditMetadata
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LoftyMetadataWriter {
    data class PreparedEdit(
        val tempFile: File,
        val verified: LoftyMetadata,
    )

    /**
     * Copies the track to a temp file in the app cache directory and applies
     * the changes there with lofty. The original file is untouched until the
     * caller writes the verified temp file back after user consent.
     */
    suspend fun prepareTemp(
        context: Context,
        track: LocalAudioTrack,
        changes: LoftyMetadataChanges,
    ): PreparedEdit = withContext(Dispatchers.IO) {
        val extension = track.displayName
            ?.substringAfterLast('.', "")
            ?.takeIf(String::isNotBlank)
            ?: "tmp"
        val tempFile = File.createTempFile("rovia-edit-", ".$extension", context.cacheDir)
        try {
            context.contentResolver.openInputStream(track.uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Cannot open track for reading")
            val verified = loftyEditMetadata(tempFile.absolutePath, changes.toDto())
                .toLoftyMetadata()
            PreparedEdit(tempFile, verified)
        } catch (error: Exception) {
            // Best-effort cleanup; ignore failures while reporting the real error.
            try { tempFile.delete() } catch (_: Exception) { }
            throw error
        }
    }

    /** Builds the system write request for the original URI. Call only after [prepareTemp] succeeds. */
    fun writeRequest(context: Context, uri: Uri) =
        MediaStore.createWriteRequest(context.contentResolver, listOf(uri))

    /**
     * Writes the verified temp file back to the original URI. Call only after
     * the user approved the write request. Deletes the temp file afterwards.
     */
    suspend fun writeBack(context: Context, uri: Uri, tempFile: File): Boolean =
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openOutputStream(uri, "w")?.use { output ->
                    tempFile.inputStream().use { input -> input.copyTo(output) }
                } ?: return@withContext false
                true
            } finally {
                // Best-effort cleanup; ignore failures while reporting the result.
                try { tempFile.delete() } catch (_: Exception) { }
            }
        }
}
