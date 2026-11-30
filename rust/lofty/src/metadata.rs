//! Audio tag reading and editing through lofty.
//!
//! This crate knows nothing about UniFFI, Android or MediaStore. It only
//! reads tags from a file descriptor or a path and edits a temp file.
//! The UniFFI boundary lives in `rovia-uniffi` (rust/direct-usb).
//!
//! Read path uses a read-only file descriptor, so the caller never needs a
//! filesystem path for a MediaStore URI. Write path only touches a temp copy
//! in the app cache directory; the caller writes the verified temp file back
//! through MediaStore after the user approves the write request.
//!
//! The same two functions serve the future online lyrics feature: fetch the
//! LRC text, pass it as `lyrics` in the edit changes, and the temp-copy flow
//! stays unchanged.


use lofty::config::{ParseOptions, WriteOptions};
use lofty::file::{AudioFile, TaggedFile, TaggedFileExt};
use lofty::picture::{MimeType, Picture, PictureType};
use lofty::probe::Probe;
use lofty::tag::{ItemKey, Tag, TagType};

use crate::LoftyError;

#[derive(Clone, Debug)]
pub struct LoftyTagItem {
    pub key: String,
    pub value: String,
}

#[derive(Clone, Debug)]
pub struct LoftyMetadata {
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
    pub items: Vec<LoftyTagItem>,
    pub compilation: Option<bool>,
}

/// One field per editable tag. `None` leaves the field untouched.
/// An empty string clears a text field.
#[derive(Clone, Debug, Default)]
pub struct LoftyMetadataChanges {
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

fn text(tag: &Tag, key: &ItemKey) -> Option<String> {
    tag.get_string(*key)
        .map(|value| value.trim().to_string())
        .filter(|value| !value.is_empty())
}

fn number(tag: &Tag, key: &ItemKey) -> Option<u32> {
    text(tag, key).and_then(|value| {
        value
            .split('/')
            .next()
            .and_then(|first| first.trim().parse::<u32>().ok())
    })
}

fn picture_dimensions(data: &[u8]) -> (Option<u32>, Option<u32>) {
    if data.len() >= 24
        && data[0..8] == [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]
    {
        let width = u32::from_be_bytes([data[16], data[17], data[18], data[19]]);
        let height = u32::from_be_bytes([data[20], data[21], data[22], data[23]]);
        return (Some(width), Some(height));
    }
    let mut index = 2usize;
    while index + 9 < data.len() {
        if data[index] != 0xFF {
            index += 1;
            continue;
        }
        let marker = data[index + 1];
        if marker == 0xD8 || marker == 0x01 || (0xD0..=0xD7).contains(&marker) {
            index += 2;
            continue;
        }
        let length = u16::from_be_bytes([data[index + 2], data[index + 3]]) as usize;
        if (0xC0..=0xC3).contains(&marker) || (0xC5..=0xC7).contains(&marker)
            || (0xC9..=0xCB).contains(&marker) || (0xCD..=0xCF).contains(&marker)
        {
            let height = u16::from_be_bytes([data[index + 5], data[index + 6]]) as u32;
            let width = u16::from_be_bytes([data[index + 7], data[index + 8]]) as u32;
            return (Some(width), Some(height));
        }
        if length < 2 {
            break;
        }
        index += 2 + length;
    }
    (None, None)
}

fn to_metadata(tagged: &TaggedFile) -> LoftyMetadata {
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag());
    let properties = tagged.properties();
    let mut dto = LoftyMetadata {
        title: None,
        artist: None,
        album: None,
        album_artist: None,
        genre: None,
        track_number: None,
        track_total: None,
        disc_number: None,
        disc_total: None,
        year_text: None,
        recording_date: None,
        release_date: None,
        original_release_date: None,
        composer: None,
        writer: None,
        lyricist: None,
        isrc: None,
        barcode: None,
        catalog_number: None,
        label: None,
        publisher: None,
        copyright: None,
        comment: None,
        encoder_software: None,
        lyrics: None,
        unsync_lyrics: None,
        release_type: None,
        duration_us: properties.duration().as_micros() as u64,
        sample_rate_hz: properties.sample_rate(),
        bit_depth: properties.bit_depth().map(u32::from),
        audio_bitrate_bps: properties.audio_bitrate(),
        overall_bitrate_bps: properties.overall_bitrate(),
        channels: properties.channels().map(u32::from),
        file_type: format!("{:?}", tagged.file_type()),
        has_cover: false,
        cover_width: None,
        cover_height: None,
        cover_mime: None,
        items: Vec::new(),
        compilation: None,
    };
    let Some(tag) = tag else { return dto };
    dto.title = text(tag, &ItemKey::TrackTitle);
    dto.artist = text(tag, &ItemKey::TrackArtist);
    dto.album = text(tag, &ItemKey::AlbumTitle);
    dto.album_artist = text(tag, &ItemKey::AlbumArtist)
        .or_else(|| text(tag, &ItemKey::AlbumArtists));
    dto.genre = text(tag, &ItemKey::Genre);
    dto.track_number = number(tag, &ItemKey::TrackNumber);
    dto.track_total = number(tag, &ItemKey::TrackTotal);
    dto.disc_number = number(tag, &ItemKey::DiscNumber);
    dto.disc_total = number(tag, &ItemKey::DiscTotal);
    dto.year_text = text(tag, &ItemKey::Year);
    dto.recording_date = text(tag, &ItemKey::RecordingDate);
    dto.release_date = text(tag, &ItemKey::ReleaseDate);
    dto.original_release_date = text(tag, &ItemKey::OriginalReleaseDate);
    dto.composer = text(tag, &ItemKey::Composer);
    dto.writer = text(tag, &ItemKey::Writer);
    dto.lyricist = text(tag, &ItemKey::Lyricist);
    dto.isrc = text(tag, &ItemKey::Isrc);
    dto.barcode = text(tag, &ItemKey::Barcode);
    dto.catalog_number = text(tag, &ItemKey::CatalogNumber);
    dto.label = text(tag, &ItemKey::Label)
        .or_else(|| text(tag, &ItemKey::Publisher));
    dto.publisher = text(tag, &ItemKey::Publisher);
    dto.copyright = text(tag, &ItemKey::CopyrightMessage);
    dto.comment = text(tag, &ItemKey::Comment);
    dto.encoder_software = text(tag, &ItemKey::EncoderSoftware);
    dto.lyrics = text(tag, &ItemKey::Lyrics);
    dto.unsync_lyrics = text(tag, &ItemKey::UnsyncLyrics);
    dto.release_type = text(tag, &ItemKey::MusicBrainzReleaseType);
    dto.compilation = text(tag, &ItemKey::FlagCompilation).map(|value| value == "1");
    dto.items = tag
        .items()
        .filter_map(|item| {
            let lofty::tag::ItemValue::Text(value) = item.value() else {
                return None;
            };
            let value = value.trim().to_string();
            if value.is_empty() {
                return None;
            }
            Some(LoftyTagItem {
                key: format!("{:?}", item.key()),
                value,
            })
        })
        .collect();
    if let Some(picture) = tag
        .pictures()
        .iter()
        .find(|picture| picture.pic_type() == PictureType::CoverFront)
        .or_else(|| tag.pictures().first())
    {
        dto.has_cover = true;
        dto.cover_mime = Some(format!("{:?}", picture.mime_type()));
        let (width, height) = picture_dimensions(picture.data());
        dto.cover_width = width;
        dto.cover_height = height;
    }
    dto
}


fn parse_options() -> ParseOptions {
    ParseOptions::new().read_cover_art(true)
}

#[cfg(unix)]
fn read_tagged_from_fd(file_descriptor: i32) -> Result<TaggedFile, LoftyError> {
    use std::fs::File;
    use std::os::fd::FromRawFd;
    let file = unsafe { File::from_raw_fd(file_descriptor) };
    Probe::new(file)
        .options(parse_options())
        .guess_file_type()
        .map_err(|error| LoftyError::Read(error.to_string()))?
        .read()
        .map_err(|error| LoftyError::Read(error.to_string()))
}

#[cfg(not(unix))]
fn read_tagged_from_fd(_file_descriptor: i32) -> Result<TaggedFile, LoftyError> {
    Err(LoftyError::Read(
        "lofty fd read is only supported on Unix".to_string(),
    ))
}

fn tag_type_for(path: &str) -> Option<TagType> {
    let extension = path.rsplit('.').next().unwrap_or("").to_lowercase();
    match extension.as_str() {
        "flac" | "opus" | "ogg" | "spx" => Some(TagType::VorbisComments),
        "mp3" | "wav" | "aiff" | "aif" | "aac" => Some(TagType::Id3v2),
        "m4a" | "mp4" => Some(TagType::Mp4Ilst),
        "ape" | "wv" | "mpc" => Some(TagType::Ape),
        _ => None,
    }
}

fn set_text(tag: &mut Tag, key: ItemKey, value: &Option<String>) {
    let Some(value) = value else { return };
    if value.trim().is_empty() {
        tag.remove_key(key);
    } else {
        tag.insert_text(key, value.trim().to_string());
    }
}

fn set_number(tag: &mut Tag, key: ItemKey, value: &Option<u32>) {
    let Some(value) = value else { return };
    tag.insert_text(key, value.to_string());
}

fn apply_changes(tag: &mut Tag, changes: &LoftyMetadataChanges) -> Result<(), LoftyError> {
    set_text(tag, ItemKey::TrackTitle, &changes.title);
    set_text(tag, ItemKey::TrackArtist, &changes.artist);
    set_text(tag, ItemKey::AlbumTitle, &changes.album);
    set_text(tag, ItemKey::AlbumArtist, &changes.album_artist);
    set_text(tag, ItemKey::Genre, &changes.genre);
    set_number(tag, ItemKey::TrackNumber, &changes.track_number);
    set_number(tag, ItemKey::TrackTotal, &changes.track_total);
    set_number(tag, ItemKey::DiscNumber, &changes.disc_number);
    set_number(tag, ItemKey::DiscTotal, &changes.disc_total);
    set_text(tag, ItemKey::Composer, &changes.composer);
    set_text(tag, ItemKey::Writer, &changes.writer);
    set_text(tag, ItemKey::Lyricist, &changes.lyricist);
    set_text(tag, ItemKey::Isrc, &changes.isrc);
    set_text(tag, ItemKey::Barcode, &changes.barcode);
    set_text(tag, ItemKey::CatalogNumber, &changes.catalog_number);
    set_text(tag, ItemKey::Label, &changes.label);
    set_text(tag, ItemKey::Publisher, &changes.publisher);
    set_text(tag, ItemKey::CopyrightMessage, &changes.copyright);
    set_text(tag, ItemKey::Comment, &changes.comment);
    if let Some(date) = &changes.recording_date {
        if date.trim().is_empty() {
            tag.remove_key(ItemKey::RecordingDate);
            tag.remove_key(ItemKey::Year);
            if changes.release_date.is_none() {
                tag.remove_key(ItemKey::ReleaseDate);
            }
        } else {
            let date = date.trim().to_string();
            tag.insert_text(ItemKey::RecordingDate, date.clone());
            if changes.release_date.is_none() {
                tag.insert_text(ItemKey::ReleaseDate, date.clone());
            }
            if let Some(year) = date.get(..4) {
                tag.insert_text(ItemKey::Year, year.to_string());
            }
        }
    }
    if let Some(date) = &changes.release_date {
        if date.trim().is_empty() {
            tag.remove_key(ItemKey::ReleaseDate);
        } else {
            tag.insert_text(ItemKey::ReleaseDate, date.trim().to_string());
        }
    }
    if let Some(date) = &changes.original_release_date {
        if date.trim().is_empty() {
            tag.remove_key(ItemKey::OriginalReleaseDate);
        } else {
            tag.insert_text(ItemKey::OriginalReleaseDate, date.trim().to_string());
        }
    }
    if let Some(lyrics) = &changes.lyrics {
        if lyrics.is_empty() {
            tag.remove_key(ItemKey::Lyrics);
            tag.remove_key(ItemKey::UnsyncLyrics);
        } else {
            tag.insert_text(ItemKey::Lyrics, lyrics.clone());
            tag.insert_text(ItemKey::UnsyncLyrics, lyrics.clone());
        }
    }
    if let Some(release_type) = &changes.release_type {
        let key = ItemKey::MusicBrainzReleaseType;
        if release_type.trim().is_empty() {
            tag.remove_key(key);
        } else {
            tag.insert_text(key, release_type.trim().to_string());
        }
    }
    if let Some(data) = &changes.cover_data {
        if data.is_empty() {
            let front: Vec<usize> = tag
                .pictures()
                .iter()
                .enumerate()
                .filter(|(_, picture)| picture.pic_type() == PictureType::CoverFront)
                .map(|(index, _)| index)
                .collect();
            for index in front.into_iter().rev() {
                tag.remove_picture(index);
            }
        } else {
            let Some(mime) = cover_mime(data) else {
                return Err(LoftyError::Write(
                    "unsupported cover image format".to_string(),
                ));
            };
            let picture = Picture::unchecked(data.clone())
                .pic_type(PictureType::CoverFront)
                .mime_type(mime)
                .build();
            match tag
                .pictures()
                .iter()
                .position(|picture| picture.pic_type() == PictureType::CoverFront)
            {
                Some(index) => tag.set_picture(index, picture),
                None => tag.push_picture(picture),
            }
        }
    }
    if let Some(compilation) = changes.compilation {
        if compilation {
            tag.insert_text(ItemKey::FlagCompilation, "1".to_string());
        } else {
            tag.remove_key(ItemKey::FlagCompilation);
        }
    }
    Ok(())
}

/// Cover art is limited to JPEG and PNG, detected from the image bytes.
fn cover_mime(data: &[u8]) -> Option<MimeType> {
    if data.len() >= 3 && data[0] == 0xFF && data[1] == 0xD8 && data[2] == 0xFF {
        Some(MimeType::Jpeg)
    } else if data.len() >= 8
        && data[0..8] == [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]
    {
        Some(MimeType::Png)
    } else {
        None
    }
}

pub fn read_from_fd(file_descriptor: i32) -> Result<LoftyMetadata, LoftyError> {
    let tagged = read_tagged_from_fd(file_descriptor)?;
    Ok(to_metadata(&tagged))
}

/// Returns the front cover image bytes, or None when the file has no cover.
pub fn read_cover_from_fd(file_descriptor: i32) -> Result<Option<Vec<u8>>, LoftyError> {
    let tagged = read_tagged_from_fd(file_descriptor)?;
    let picture = tagged
        .primary_tag()
        .or_else(|| tagged.first_tag())
        .and_then(|tag| {
            tag.pictures()
                .iter()
                .find(|picture| picture.pic_type() == PictureType::CoverFront)
                .or_else(|| tag.pictures().first())
        });
    Ok(picture.map(|picture| picture.data().to_vec()))
}

pub fn read_from_path(path: &str) -> Result<LoftyMetadata, LoftyError> {
    let tagged = Probe::open(path)
        .map_err(|error| LoftyError::Read(error.to_string()))?
        .options(parse_options())
        .read()
        .map_err(|error| LoftyError::Read(error.to_string()))?;
    Ok(to_metadata(&tagged))
}

pub fn edit_metadata(
    temp_path: &str,
    changes: &LoftyMetadataChanges,
) -> Result<LoftyMetadata, LoftyError> {
    let mut tagged = Probe::open(temp_path)
        .map_err(|error| LoftyError::Read(error.to_string()))?
        .options(parse_options())
        .read()
        .map_err(|error| LoftyError::Read(error.to_string()))?;
    if tagged.primary_tag_mut().is_none() {
        let Some(tag_type) = tag_type_for(temp_path) else {
            return Err(LoftyError::Unsupported(
                "lofty cannot create a tag for this format".to_string(),
            ));
        };
        tagged.insert_tag(Tag::new(tag_type));
    }
    let tag = tagged
        .primary_tag_mut()
        .ok_or_else(|| LoftyError::Write("lofty found no writable tag".to_string()))?;
    apply_changes(tag, changes)?;
    tagged
        .save_to_path(temp_path, WriteOptions::default())
        .map_err(|error| LoftyError::Write(error.to_string()))?;
    let verified = Probe::open(temp_path)
        .map_err(|error| LoftyError::Read(error.to_string()))?
        .options(parse_options())
        .read()
        .map_err(|error| LoftyError::Read(error.to_string()))?;
    Ok(to_metadata(&verified))
}

pub fn supported(extension: &str) -> bool {
    matches!(
        extension.trim_start_matches('.').to_lowercase().as_str(),
        "flac" | "mp3" | "m4a" | "mp4" | "ogg" | "opus" | "wav" | "aiff" | "aif"
            | "aac" | "ape" | "wv" | "mpc" | "dsf" | "spx"
    )
}
