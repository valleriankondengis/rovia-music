package com.rovia.music.ui.components

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rovia.music.R
import com.rovia.music.data.metadata.LoftyMetadataChanges
import com.rovia.music.data.metadata.ArtworkSaver
import com.rovia.music.data.metadata.LoftyMetadataReader
import com.rovia.music.data.metadata.LoftyMetadataWriter
import com.rovia.music.data.mediastore.LocalAudioTrack
import java.util.Locale
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val MAX_LYRICS_IMPORT_BYTES = 1_048_576

/**
 * Edit sheet for the tags lofty can write. Only changed fields are sent to
 * Rust; unchanged fields are left untouched in the file.
 *
 * Lyrics are edited as raw LRC text, the release date can differ from the
 * recording date, and the cover can be replaced with a JPEG or PNG image
 * or removed entirely.
 *
 * Save flow: stop playback, copy the track to a temp file, let lofty edit
 * and verify the temp copy, ask the user to approve the write through
 * MediaStore, then write the temp file back and delete it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackInfoEditSheet(
    track: LocalAudioTrack,
    onDismissRequest: () -> Unit,
    onSaved: () -> Unit,
    onStopPlayback: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember(track) { mutableStateOf(track.title.orEmpty()) }
    var artist by remember(track) { mutableStateOf(track.artist.orEmpty()) }
    var album by remember(track) { mutableStateOf(track.album.orEmpty()) }
    var albumArtist by remember(track) { mutableStateOf(track.albumArtist.orEmpty()) }
    var genre by remember(track) { mutableStateOf(track.genre.orEmpty()) }
    var dateText by remember(track) {
        mutableStateOf(track.recordingDate ?: track.releaseDate.orEmpty())
    }
    var releaseDateText by remember(track) { mutableStateOf(track.releaseDate.orEmpty()) }
    var originalReleaseDateText by remember(track) { mutableStateOf(track.originalReleaseDate.orEmpty()) }
    var trackNumber by remember(track) { mutableStateOf(track.trackNumber?.toString().orEmpty()) }
    var trackTotal by remember(track) { mutableStateOf(track.trackTotal?.toString().orEmpty()) }
    var discNumber by remember(track) { mutableStateOf(track.discNumber?.toString().orEmpty()) }
    var discTotal by remember(track) { mutableStateOf(track.discTotal?.toString().orEmpty()) }
    var composer by remember(track) { mutableStateOf(track.composer.orEmpty()) }
    var writer by remember(track) { mutableStateOf(track.writer.orEmpty()) }
    var lyricist by remember(track) { mutableStateOf(track.lyricist.orEmpty()) }
    var isrc by remember(track) { mutableStateOf(track.isrc.orEmpty()) }
    var barcode by remember(track) { mutableStateOf(track.barcode.orEmpty()) }
    var catalogNumber by remember(track) { mutableStateOf(track.catalogNumber.orEmpty()) }
    var label by remember(track) { mutableStateOf(track.label.orEmpty()) }
    var publisher by remember(track) { mutableStateOf(track.publisher.orEmpty()) }
    var copyright by remember(track) { mutableStateOf(track.copyright.orEmpty()) }
    var comment by remember(track) { mutableStateOf(track.comment.orEmpty()) }
    var releaseType by remember(track) { mutableStateOf(track.releaseType.orEmpty()) }
    var compilation by remember(track) { mutableStateOf(track.compilation == "1") }

    // Null means the embedded lyrics have not been loaded yet; once the user
    // starts typing, the loaded value must no longer overwrite the input.
    var lyrics by remember(track.uri) { mutableStateOf<String?>(null) }
    var originalLyrics by remember(track.uri) { mutableStateOf<String?>(null) }
    var lyricsError by remember { mutableStateOf<String?>(null) }

    var coverBytes by remember { mutableStateOf<ByteArray?>(null) }
    var coverName by remember { mutableStateOf<String?>(null) }
    var coverRemoved by remember { mutableStateOf(false) }
    var coverError by remember { mutableStateOf<String?>(null) }
    var coverSaving by remember { mutableStateOf(false) }
    var coverSaveMessage by remember { mutableStateOf<String?>(null) }
    var coverSaveFailed by remember { mutableStateOf(false) }

    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember(track.uri) { mutableStateOf<String?>(null) }
    var pendingEdit by remember {
        mutableStateOf<LoftyMetadataWriter.PreparedEdit?>(null)
    }

    LaunchedEffect(track.uri) {
        val loaded = runCatching { LoftyMetadataReader.read(context, track.uri) }.getOrNull()
        if (lyrics == null) {
            originalLyrics = loaded?.rawLyrics
            lyrics = loaded?.rawLyrics.orEmpty()
        }
    }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (bytes == null || (!isJpeg(bytes) && !isPng(bytes))) {
            coverError = context.getString(R.string.track_info_cover_unsupported)
            return@rememberLauncherForActivityResult
        }
        coverBytes = bytes
        coverName = coverDisplayName(context, uri)
        coverRemoved = false
        coverError = null
    }

    val lyricsPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = coverDisplayName(context, uri)
        if (name != null && !name.endsWith(".lrc", ignoreCase = true) &&
            !name.endsWith(".txt", ignoreCase = true)
        ) {
            lyricsError = context.getString(R.string.track_info_lyrics_import_unsupported)
            return@rememberLauncherForActivityResult
        }
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)
                ?.use { it.readNBytes(MAX_LYRICS_IMPORT_BYTES + 1) }
        }.getOrNull()
        val text = bytes?.takeIf { it.size <= MAX_LYRICS_IMPORT_BYTES }
            ?.let(::decodeUtf8Strict)
            ?.takeUnless { it.contains('\u0000') }
        if (bytes == null || text == null) {
            lyricsError = context.getString(R.string.track_info_lyrics_import_failed)
            return@rememberLauncherForActivityResult
        }
        if (text.isBlank()) {
            lyricsError = context.getString(R.string.track_info_lyrics_import_empty)
            return@rememberLauncherForActivityResult
        }
        lyrics = text.removePrefix("\uFEFF")
        lyricsError = null
    }

    val writeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val prepared = pendingEdit ?: return@rememberLauncherForActivityResult
        pendingEdit = null
        if (result.resultCode != Activity.RESULT_OK) {
            isSaving = false
            errorMessage = context.getString(R.string.track_info_edit_denied)
            // Best-effort cleanup; ignore failures while reporting the denial.
            try { prepared.tempFile.delete() } catch (_: Exception) { }
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val written = runCatching {
                LoftyMetadataWriter.writeBack(context, track.uri, prepared.tempFile)
            }.getOrDefault(false)
            isSaving = false
            if (written) {
                onSaved()
            } else {
                errorMessage = context.getString(R.string.track_info_edit_failed)
            }
        }
    }

    fun changed(original: String?, current: String): String? =
        if (current.trim() != (original ?: "").trim()) current.trim() else null

    fun changedNumber(original: Int?, current: String): Int? {
        val parsed = current.trim().toIntOrNull()
        return if (parsed != original) parsed else null
    }

    fun save() {
        val originalDate = track.recordingDate ?: track.releaseDate.orEmpty()
        val newDate = mergeDateEdit(originalDate, dateText.trim())
        val originalReleaseDate = track.releaseDate.orEmpty()
        val newReleaseDate = mergeDateEdit(originalReleaseDate, releaseDateText.trim())
        val baseOriginalReleaseDate = track.originalReleaseDate.orEmpty()
        val newOriginalReleaseDate = mergeDateEdit(baseOriginalReleaseDate, originalReleaseDateText.trim())
        val pickedCover = coverBytes
        val changes = LoftyMetadataChanges(
            title = changed(track.title, title),
            artist = changed(track.artist, artist),
            album = changed(track.album, album),
            albumArtist = changed(track.albumArtist, albumArtist),
            genre = changed(track.genre, genre),
            trackNumber = changedNumber(track.trackNumber, trackNumber),
            trackTotal = changedNumber(track.trackTotal, trackTotal),
            discNumber = changedNumber(track.discNumber, discNumber),
            discTotal = changedNumber(track.discTotal, discTotal),
            recordingDate = if (newDate != originalDate.trim()) newDate else null,
            composer = changed(track.composer, composer),
            writer = changed(track.writer, writer),
            lyricist = changed(track.lyricist, lyricist),
            isrc = changed(track.isrc, isrc),
            barcode = changed(track.barcode, barcode),
            catalogNumber = changed(track.catalogNumber, catalogNumber),
            label = changed(track.label, label),
            publisher = changed(track.publisher, publisher),
            copyright = changed(track.copyright, copyright),
            comment = changed(track.comment, comment),
            lyrics = changed(originalLyrics, lyrics.orEmpty()),
            releaseType = changed(track.releaseType, releaseType),
            releaseDate = if (newReleaseDate != originalReleaseDate.trim()) newReleaseDate else null,
            originalReleaseDate = if (newOriginalReleaseDate != baseOriginalReleaseDate.trim()) newOriginalReleaseDate else null,
            coverData = when {
                coverRemoved -> byteArrayOf()
                pickedCover != null -> pickedCover
                else -> null
            },
            compilation = if (compilation != (track.compilation == "1")) compilation else null,
        )
        isSaving = true
        errorMessage = null
        onStopPlayback?.invoke()
        scope.launch {
            try {
                val prepared = LoftyMetadataWriter.prepareTemp(context, track, changes)
                pendingEdit = prepared
                val request = LoftyMetadataWriter.writeRequest(context, track.uri)
                writeLauncher.launch(
                    IntentSenderRequest.Builder(request.intentSender).build(),
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                isSaving = false
                errorMessage = context.getString(R.string.track_info_edit_failed)
            }
        }
    }

    val editSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = editSheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.track_info_edit_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.track_info_edit_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            EditField(R.string.track_info_title, title) { title = it }
            EditField(R.string.track_info_artist, artist) { artist = it }
            EditField(R.string.track_info_album, album) { album = it }
            EditField(R.string.track_info_album_artist, albumArtist) { albumArtist = it }
            EditField(R.string.track_info_genre, genre) { genre = it }
            EditField(
                labelRes = R.string.track_info_recording_date,
                value = dateText,
                onValueChange = { dateText = it },
                supportingText = stringResource(R.string.track_info_date_format_hint),
            )
            EditField(
                labelRes = R.string.track_info_release_date,
                value = releaseDateText,
                onValueChange = { releaseDateText = it },
                supportingText = stringResource(R.string.track_info_date_format_hint),
            )
            EditField(
                labelRes = R.string.track_info_original_release_date,
                value = originalReleaseDateText,
                onValueChange = { originalReleaseDateText = it },
                supportingText = stringResource(R.string.track_info_date_format_hint),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EditField(
                    labelRes = R.string.track_info_track,
                    value = trackNumber,
                    onValueChange = { trackNumber = it },
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                EditField(
                    labelRes = R.string.track_info_track_total,
                    value = trackTotal,
                    onValueChange = { trackTotal = it },
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EditField(
                    labelRes = R.string.track_info_disc,
                    value = discNumber,
                    onValueChange = { discNumber = it },
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                EditField(
                    labelRes = R.string.track_info_disc_total,
                    value = discTotal,
                    onValueChange = { discTotal = it },
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
            }
            EditField(R.string.track_info_composer, composer) { composer = it }
            EditField(R.string.track_info_writer, writer) { writer = it }
            EditField(R.string.track_info_lyricist, lyricist) { lyricist = it }
            EditField(R.string.track_info_isrc, isrc) { isrc = it }
            EditField(R.string.track_info_barcode, barcode) { barcode = it }
            EditField(R.string.track_info_comment, comment) { comment = it }
            EditField(R.string.track_info_label, label) { label = it }
            EditField(R.string.track_info_publisher, publisher) { publisher = it }
            EditField(R.string.track_info_copyright, copyright) { copyright = it }
            EditField(R.string.track_info_release_type, releaseType) { releaseType = it }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.track_info_compilation),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Switch(
                    checked = compilation,
                    onCheckedChange = { compilation = it },
                )
            }
            EditField(R.string.track_info_catalog_number, catalogNumber) { catalogNumber = it }
            EditField(
                labelRes = R.string.track_info_lyrics,
                value = lyrics.orEmpty(),
                onValueChange = { lyrics = it },
                minLines = 6,
                maxLines = 12,
                supportingText = stringResource(R.string.track_info_lyrics_hint),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { lyricsPicker.launch("*/*") },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.track_info_lyrics_import))
                }
            }
            lyricsError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Text(
                text = stringResource(R.string.track_info_cover),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArtwork(
                    artworkUri = track.uri.toString(),
                    fallbackText = track.title.orEmpty(),
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    size = 64.dp,
                )
                val pickedCover = coverBytes
                val coverStatusText = when {
                    coverRemoved -> stringResource(R.string.track_info_cover_will_remove)
                    pickedCover != null -> {
                        val size = formatFileSize(pickedCover.size)
                        val pickedLabel = if (coverName.isNullOrBlank()) {
                            size
                        } else {
                            "$coverName · $size"
                        }
                        stringResource(R.string.track_info_cover_selected, pickedLabel)
                    }
                    track.coverWidth != null && track.coverHeight != null ->
                        stringResource(
                            R.string.track_info_cover_current,
                            "${track.coverWidth} × ${track.coverHeight}",
                        )
                    else -> stringResource(R.string.track_info_cover_none)
                }
                Text(
                    text = coverStatusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            coverError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { coverPicker.launch("image/*") },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.track_info_cover_change))
                }
                TextButton(
                    onClick = {
                        coverRemoved = true
                        coverBytes = null
                        coverName = null
                        coverError = null
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.track_info_cover_remove))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val hasCoverToSave = !coverRemoved &&
                    (coverBytes != null || (track.coverWidth != null && track.coverHeight != null))
                OutlinedButton(
                    onClick = {
                        coverSaveMessage = null
                        coverSaveFailed = false
                        coverSaving = true
                        scope.launch {
                            val bytes = coverBytes
                                ?: LoftyMetadataReader.readCoverBytes(context, track.uri)
                            val savedName = bytes?.let {
                                ArtworkSaver.save(context, it, track.title, track.displayName)
                            }
                            if (savedName != null) {
                                coverSaveMessage =
                                    context.getString(R.string.track_info_cover_saved, savedName)
                            } else {
                                coverSaveMessage =
                                    context.getString(R.string.track_info_cover_save_failed)
                                coverSaveFailed = true
                            }
                            coverSaving = false
                        }
                    },
                    enabled = hasCoverToSave && !coverSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.track_info_cover_save))
                }
            }
            coverSaveMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (coverSaveFailed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    onClick = onDismissRequest,
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
                Button(
                    onClick = ::save,
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.common_save))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun EditField(
    labelRes: Int,
    value: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    supportingText: String? = null,
    minLines: Int = 1,
    maxLines: Int = 1,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(text = stringResource(labelRes)) },
        supportingText = supportingText?.let { { Text(text = it) } },
        singleLine = minLines <= 1,
        minLines = minLines,
        maxLines = maxLines,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    )
}

/** Editing only the year keeps the month and day of the existing date. */
private fun mergeDateEdit(originalDate: String, newDate: String): String {
    if (newDate.isBlank()) return ""
    val yearOnly = Regex("""^\d{4}$""").matchEntire(newDate)
    if (yearOnly != null) {
        val parts = originalDate.split('-', '/', '.')
        if (parts.size >= 3) {
            return "${newDate}-${parts[1]}-${parts[2]}"
        }
        return newDate
    }
    val yearMonth = Regex("""^(\d{4})[-/.](\d{1,2})$""").matchEntire(newDate)
    if (yearMonth != null) {
        val parts = originalDate.split('-', '/', '.')
        if (parts.size >= 3) {
            return "${yearMonth.groupValues[1]}-${yearMonth.groupValues[2]}-${parts[2]}"
        }
    }
    return newDate
}

private fun isJpeg(bytes: ByteArray): Boolean =
    bytes.size >= 3 && bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()

private fun isPng(bytes: ByteArray): Boolean =
    bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()

/** Strict UTF-8 decode: malformed input fails instead of silently mangling the text. */
private fun decodeUtf8Strict(bytes: ByteArray): String? = runCatching {
    Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
}.getOrNull()

private fun coverDisplayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

private fun formatFileSize(bytes: Int): String {
    val kib = bytes / 1024.0
    return if (kib < 1024) {
        "${kib.toInt()} KB"
    } else {
        String.format(Locale.US, "%.1f MB", kib / 1024.0)
    }
}
