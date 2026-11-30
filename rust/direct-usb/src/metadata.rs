//! UniFFI adapter for the `rovia-lofty` crate.
//!
//! This module only converts between UniFFI records and the plain Rust
//! types in `rovia-lofty`. Tag parsing and writing live in `rust/lofty`.

use crate::DirectUsbError;

#[derive(Clone, uniffi::Record)]
pub struct LoftyTagItemDto {
    pub key: String,
    pub value: String,
}

#[derive(Clone, uniffi::Record)]
pub struct LoftyMetadataDto {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub genre: Option<String>,
    pub track_number: Option<u32>,
    pub track_total: Option<u32>,
    pub disc_number: Option<u32>,
    pub disc_total: Option<u32>,
    pub year_text: Option<String>,
    pub recording_date: Option<String>,
    pub release_date: Option<String>,
    pub original_release_date: Option<String>,
    pub composer: Option<String>,
    pub writer: Option<String>,
    pub lyricist: Option<String>,
    pub isrc: Option<String>,
    pub barcode: Option<String>,
    pub catalog_number: Option<String>,
    pub label: Option<String>,
    pub publisher: Option<String>,
    pub copyright: Option<String>,
    pub comment: Option<String>,
    pub encoder_software: Option<String>,
    pub lyrics: Option<String>,
    pub unsync_lyrics: Option<String>,
    pub release_type: Option<String>,
    pub duration_us: u64,
    pub sample_rate_hz: Option<u32>,
    pub bit_depth: Option<u32>,
    pub audio_bitrate_bps: Option<u32>,
    pub overall_bitrate_bps: Option<u32>,
    pub channels: Option<u32>,
    pub file_type: String,
    pub has_cover: bool,
    pub cover_width: Option<u32>,
    pub cover_height: Option<u32>,
    pub cover_mime: Option<String>,
    pub items: Vec<LoftyTagItemDto>,
    pub compilation: Option<bool>,
}

/// One field per editable tag. `None` leaves the field untouched.
#[derive(Clone, Default, uniffi::Record)]
pub struct LoftyMetadataChangesDto {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub genre: Option<String>,
    pub track_number: Option<u32>,
    pub track_total: Option<u32>,
    pub disc_number: Option<u32>,
    pub disc_total: Option<u32>,
    pub recording_date: Option<String>,
    pub composer: Option<String>,
    pub writer: Option<String>,
    pub lyricist: Option<String>,
    pub isrc: Option<String>,
    pub barcode: Option<String>,
    pub catalog_number: Option<String>,
    pub label: Option<String>,
    pub publisher: Option<String>,
    pub copyright: Option<String>,
    pub comment: Option<String>,
    pub lyrics: Option<String>,
    pub release_type: Option<String>,
    pub release_date: Option<String>,
    pub cover_data: Option<Vec<u8>>,
    pub compilation: Option<bool>,
    pub original_release_date: Option<String>,
}

fn to_dto(metadata: rovia_lofty::LoftyMetadata) -> LoftyMetadataDto {
    LoftyMetadataDto {
        title: metadata.title,
        artist: metadata.artist,
        album: metadata.album,
        album_artist: metadata.album_artist,
        genre: metadata.genre,
        track_number: metadata.track_number,
        track_total: metadata.track_total,
        disc_number: metadata.disc_number,
        disc_total: metadata.disc_total,
        year_text: metadata.year_text,
        recording_date: metadata.recording_date,
        release_date: metadata.release_date,
        original_release_date: metadata.original_release_date,
        composer: metadata.composer,
        writer: metadata.writer,
        lyricist: metadata.lyricist,
        isrc: metadata.isrc,
        barcode: metadata.barcode,
        catalog_number: metadata.catalog_number,
        label: metadata.label,
        publisher: metadata.publisher,
        copyright: metadata.copyright,
        comment: metadata.comment,
        encoder_software: metadata.encoder_software,
        lyrics: metadata.lyrics,
        unsync_lyrics: metadata.unsync_lyrics,
        release_type: metadata.release_type,
        duration_us: metadata.duration_us,
        sample_rate_hz: metadata.sample_rate_hz,
        bit_depth: metadata.bit_depth,
        audio_bitrate_bps: metadata.audio_bitrate_bps,
        overall_bitrate_bps: metadata.overall_bitrate_bps,
        channels: metadata.channels,
        file_type: metadata.file_type,
        has_cover: metadata.has_cover,
        cover_width: metadata.cover_width,
        cover_height: metadata.cover_height,
        cover_mime: metadata.cover_mime,
        items: metadata
            .items
            .into_iter()
            .map(|item| LoftyTagItemDto {
                key: item.key,
                value: item.value,
            })
            .collect(),
        compilation: metadata.compilation,
    }
}

fn to_changes(changes: LoftyMetadataChangesDto) -> rovia_lofty::LoftyMetadataChanges {
    rovia_lofty::LoftyMetadataChanges {
        title: changes.title,
        artist: changes.artist,
        album: changes.album,
        album_artist: changes.album_artist,
        genre: changes.genre,
        track_number: changes.track_number,
        track_total: changes.track_total,
        disc_number: changes.disc_number,
        disc_total: changes.disc_total,
        recording_date: changes.recording_date,
        composer: changes.composer,
        writer: changes.writer,
        lyricist: changes.lyricist,
        isrc: changes.isrc,
        barcode: changes.barcode,
        catalog_number: changes.catalog_number,
        label: changes.label,
        publisher: changes.publisher,
        copyright: changes.copyright,
        comment: changes.comment,
        lyrics: changes.lyrics,
        release_type: changes.release_type,
        release_date: changes.release_date,
        cover_data: changes.cover_data,
        compilation: changes.compilation,
        original_release_date: changes.original_release_date,
    }
}

fn to_error(error: rovia_lofty::LoftyError) -> DirectUsbError {
    DirectUsbError::Failed {
        message: error.to_string(),
    }
}

#[uniffi::export]
pub fn lofty_read_metadata(
    file_descriptor: i32,
) -> Result<LoftyMetadataDto, DirectUsbError> {
    rovia_lofty::read_from_fd(file_descriptor)
        .map(to_dto)
        .map_err(to_error)
}

#[uniffi::export]
pub fn lofty_read_metadata_from_path(
    path: String,
) -> Result<LoftyMetadataDto, DirectUsbError> {
    rovia_lofty::read_from_path(&path)
        .map(to_dto)
        .map_err(to_error)
}

#[uniffi::export]
pub fn lofty_edit_metadata(
    temp_path: String,
    changes: LoftyMetadataChangesDto,
) -> Result<LoftyMetadataDto, DirectUsbError> {
    rovia_lofty::edit_metadata(&temp_path, &to_changes(changes))
        .map(to_dto)
        .map_err(to_error)
}

#[uniffi::export]
pub fn lofty_read_cover(
    file_descriptor: i32,
) -> Result<Option<Vec<u8>>, DirectUsbError> {
    rovia_lofty::read_cover_from_fd(file_descriptor).map_err(to_error)
}

#[uniffi::export]
pub fn lofty_supported(extension: String) -> bool {
    rovia_lofty::supported(&extension)
}
