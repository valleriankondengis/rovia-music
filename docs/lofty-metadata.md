# Lofty metadata

TrackInfo reads and edits audio tags through lofty (`Serial-ATA/lofty-rs`,
version 0.25.5, pure Rust). No new language or C/C++ dependency was added.
0.25.5 is the latest release on crates.io (2026-10-25). The explicit
release type uses `ItemKey::MusicBrainzReleaseType`, which maps to the
`RELEASETYPE` field in Vorbis Comments; `ItemKey::Unknown` was removed
in lofty 0.23, so it cannot be used for arbitrary keys.

The lofty logic lives in its own Rust crate, `rust/lofty` (crate
`rovia-lofty`), following the same crate-per-concern layout as
`rust/decoder`. `rust/direct-usb/src/metadata.rs` is only the UniFFI
adapter for that crate. On the Kotlin side the data layer lives in
`data/metadata/` (`LoftyMetadata`, `LoftyMetadataReader`,
`LoftyMetadataWriter`), the UI lives in `ui/components/`
(`TrackInfo`, `TrackInfoEditSheet`), and no other layer is touched.

## Read

- Primary source for TrackInfo enrichment: `LoftyMetadataReader.read`.
- The Kotlin side opens a read-only file descriptor for the MediaStore URI
  and passes the detached fd to Rust. Lofty reads tags and file properties
  from that fd. No temp copy is needed for reading.
- `MediaMetadataRetriever` remains as a hidden fallback for formats lofty
  cannot read (CAF, MKV/WebM). It is not deleted.
- New TrackInfo rows from lofty: recording date, lyricist, ISRC, barcode,
  comment, encoder, cover resolution, track/disc totals. Label and copyright
  now display because lofty exposes them; the retriever has no keys for them.
- Recording date is the primary date field. Release date falls back to it
  when the file has no explicit release date. Year is derived from the first
  four digits of the recording date.
- An explicit `RELEASETYPE` tag overrides the track-count release-type
  heuristic when present.
- AudioPipeline is unchanged: its decoder and output rows come from Rust
  Symphonia and from verified output negotiation, not from lofty.

## Edit

- Edit entry point: the pencil button (`R.drawable.ic_edit`, shared icon)
  in the TrackInfo header opens `TrackInfoEditSheet`.
- Only changed fields are sent to Rust. A cleared field is sent as an
  empty string and removed from the tag.
- A date edit writes `RecordingDate` as primary. `ReleaseDate` follows
  the same value unless the release date field was edited separately.
  Editing only the year keeps the month and day.
- A lyrics edit writes the same LRC text to both `Lyrics` and
  `UnsyncLyrics`, so the two fields stay in sync. The edit sheet loads
  the embedded raw LRC text through lofty; it is never rebuilt from
  parsed lyrics.
- A cover edit replaces the front cover with a JPEG or PNG image, or
  removes the front cover when requested. Other pictures in the file
  are left untouched.
- The compilation switch writes the `FlagCompilation` flag (`"1"`) or
  removes the flag when switched off.
- Publisher, original release date, and channel count are also read and
  editable where the format supports them: Publisher (`ItemKey::Publisher`,
  previously read but never shown), original release date
  (`ItemKey::OriginalReleaseDate`, previously read but dropped), and
  channels (from the audio properties, shown as Mono/Stereo/`N ch`,
  display-only). Author has no `ItemKey` in lofty and stays display-only
  from the retriever; Encoder stays display-only by design.

## Importing lyrics from a file

The edit sheet has an Import LRC button under the lyrics field. It reads a
`.lrc` or `.txt` file (up to 1 MB, strict UTF-8, BOM stripped) into the
lyrics field, replacing whatever is shown there, so timing or text can be
corrected by hand before saving. The imported text goes through the normal
save flow, so it is written into the file as LYRICS/UNSYNCEDLYRICS like a
typed edit. Importing before the embedded lyrics finish loading wins: the
load only fills the field while it is still untouched.

## Saving the embedded cover art

The edit sheet has a Save artwork button in the cover section. It saves the
front cover (the newly picked image when one was chosen, otherwise the
embedded cover read back through lofty from the track's fd) as an image
file in `Pictures/Rovia`, named after the song title (the audio file name
without its extension when the title is empty), with the extension taken
from the image bytes (`.jpg` or `.png`). The write goes through
`MediaStore` (`ArtworkSaver`), so no storage permission is needed on
Android 10 and later. The button is disabled when there is no cover or
the cover was marked for removal; the result is reported inline in the
sheet.
- When lofty cannot read a file, TrackInfo falls back to
  `MediaMetadataRetriever` and logs the failure (`LoftyMetadataReader`,
  `TrackInfo` tags in logcat). The fallback also reads the embedded
  picture dimensions, so the cover status never claims "no cover" for a
  file that has one.
- Read root cause (2026-11-29, proven by logcat `failed to parse file`
  and a local test with the same tags): lofty 0.25.5 `Probe::read()`
  requires the file type to be set first. `Probe::open(path)` sets it
  from the extension, but `Probe::new(reader)` leaves it unset, so the
  fd read failed for every file until `.guess_file_type()` was added
  before `.read()` in `read_tagged_from_fd`.
- TrackInfo opened from the player screen now goes through the shared
  `TrackInfoSheetHost` like every other screen; it previously used a
  retriever-only enrichment that could never provide the lofty fields,
  and editing from the player did not stop playback first.
- The TrackInfo lyrics section reloads after an edit (it previously
  only loaded once per URI, so a saved lyric edit only appeared after
  leaving the track and coming back).
- The edit sheet fields re-initialise when the enriched track arrives,
  so opening the sheet before enrichment finishes no longer freezes
  the fields at the unenriched values.
- Save flow (temp copy, no `MANAGE_EXTERNAL_STORAGE`):
  1. Stop playback.
  2. Copy the track to a temp file in the app cache directory.
  3. Lofty edits the temp copy and re-reads it for verification.
  4. `MediaStore.createWriteRequest` asks the user to approve the write.
  5. The temp file is written back through `openOutputStream(uri, "w")`
     and deleted. The original file is untouched if any earlier step fails.

## Future online lyrics

The lyrics fetch is not part of this change and no `INTERNET` permission
was added. When it lands, it only needs to fetch the LRC text and pass it
as `lyrics` in `LoftyMetadataChanges`; the Rust read/edit functions and
the temp-copy flow stay unchanged.

## Build

Run `scripts/build-rust.sh` after changing anything under `rust/`. It
regenerates the UniFFI Kotlin bindings in
`app/src/main/kotlin/com/rovia/music/uniffi/rovia_uniffi.kt`.
