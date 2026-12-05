package com.rovia.music.ui.components

import com.rovia.music.data.mediastore.LocalAudioTrack
import com.rovia.music.data.repository.LibraryCollection
import com.rovia.music.data.repository.LibraryFolder
import com.rovia.music.data.repository.LikedEntityItem
import com.rovia.music.data.repository.PlaylistSummary

/** Drag bubble label for a track: the first letter of its title. */
internal fun trackScrollLabel(track: LocalAudioTrack?): String? =
    fastScrollGlyph(track?.title)

/** Drag bubble label for an artist, album, or genre row: the first letter of its title. */
internal fun collectionScrollLabel(item: LibraryCollection?): String? =
    fastScrollGlyph(item?.title)

/** Drag bubble label for a playlist: the first letter of its name. */
internal fun playlistScrollLabel(playlist: PlaylistSummary?): String? =
    fastScrollGlyph(playlist?.name)

/** Drag bubble label for a liked entity: the first letter of its title. */
internal fun likedEntityScrollLabel(entity: LikedEntityItem?): String? =
    fastScrollGlyph(entity?.title)

/**
 * Drag bubble label for a folder content row. Folder rows come first, then
 * track rows, so an index below the folder count resolves to a folder title
 * and any later index resolves to the track title at the shifted position.
 */
internal fun folderContentScrollLabel(
    folders: List<LibraryFolder>,
    tracks: List<LocalAudioTrack>,
    index: Int,
): String? {
    if (index < 0) return null
    return if (index < folders.size) {
        fastScrollGlyph(folders[index].title)
    } else {
        fastScrollGlyph(tracks.getOrNull(index - folders.size)?.title)
    }
}
