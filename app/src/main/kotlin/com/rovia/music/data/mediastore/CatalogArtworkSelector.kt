package com.rovia.music.data.mediastore

import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toLocalDateTime

object CatalogArtworkSelector {
    private data class ArtistArtworkCandidate(
        val metadataTrack: LocalAudioTrack,
        val artworkTrack: LocalAudioTrack,
    )

    private data class ParsedReleaseDate(
        val year: Int,
        val month: Int?,
        val day: Int?,
    )

    private data class PartialReleaseDate(
        val year: Int?,
        val month: Int?,
        val day: Int?,
    )

    private data class ReleaseRecencyKey(
        val release: AlbumRelease,
        val timestamp: Long?,
        val dateAddedSeconds: Long,
        val dateModifiedSeconds: Long,
    )

    private val releaseDatePattern =
        Regex("""^(\d{4})(?:[-/.](\d{1,2})(?:[-/.](\d{1,2}))?)?(?:[Tt ].*)?$""")

    // Day first: 09-09-2026, 09/09/2026, 09.09.2026.
    private val dayFirstDatePattern =
        Regex("""^(\d{1,2})[-/.](\d{1,2})[-/.](\d{4})(?:[Tt ].*)?$""")

    // Textual month: 9 Sep 2026, September 9, 2026, Sep 2026.
    private val textMonthDatePattern = Regex(
        """^(?:(\d{1,2})\s+([A-Za-z]+)\s+(\d{4})|([A-Za-z]+)\s+(\d{1,2}),?\s+(\d{4})|([A-Za-z]+)\s+(\d{4}))$""",
        RegexOption.IGNORE_CASE,
    )

    private val monthNames = mapOf(
        "jan" to 1, "january" to 1, "feb" to 2, "february" to 2,
        "mar" to 3, "march" to 3, "apr" to 4, "april" to 4,
        "may" to 5, "jun" to 6, "june" to 6, "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8, "sep" to 9, "sept" to 9,
        "september" to 9, "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11, "dec" to 12, "december" to 12,
    )

    fun albumArtworkTrack(tracks: List<LocalAudioTrack>): LocalAudioTrack? =
        tracks.minWithOrNull(
            compareBy<LocalAudioTrack> { it.discNumber ?: Int.MAX_VALUE }
                .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                .thenBy { it.title.orEmpty().lowercase() }
                .thenBy { it.id }
        )

    /**
     * Returns the display year for a track without discarding a more precise release date.
     * A valid month/day in releaseDate takes priority over a separate YEAR value, which may
     * be stale or less precise. A year-only releaseDate is used only when releaseYear is absent.
     */
    fun releaseYearForDisplay(track: LocalAudioTrack): Int? {
        val parsedReleaseDate = parseReleaseDate(track.releaseDate)

        return when {
            parsedReleaseDate?.month != null -> parsedReleaseDate.year
            track.releaseDateSource == "EMBEDDED_YEAR" && parsedReleaseDate != null ->
                parsedReleaseDate.year
            track.releaseYear?.let { it in 1000..9999 } == true -> track.releaseYear
            parsedReleaseDate != null -> parsedReleaseDate.year
            else -> null
        }
    }

    /** Returns the release year selected from the strongest metadata on the release tracks. */
    fun releaseYearForDisplay(tracks: List<LocalAudioTrack>): Int? =
        bestReleaseMetadataTrack(tracks)?.let { track -> releaseYearForDisplay(track) }

    fun bestReleaseMetadataTrack(tracks: List<LocalAudioTrack>): LocalAudioTrack? {
        val tracksWithReleaseYear = tracks.filter { releaseYearForDisplay(it) != null }
        if (tracksWithReleaseYear.isEmpty()) return latestReleaseTrack(tracks)

        return tracksWithReleaseYear.maxWithOrNull(
            compareBy<LocalAudioTrack> { releaseDatePriority(it) }
                .thenBy { releaseSortTimestamp(it) ?: 0L }
                .thenBy { it.dateModifiedSeconds }
                .thenBy { it.dateAddedSeconds }
                .thenBy { it.id }
        )
    }

    fun artistArtworkTrack(
        artistName: String,
        releases: List<AlbumRelease>,
        ungroupedArtistTracks: List<LocalAudioTrack>,
    ): LocalAudioTrack? {
        val releaseCandidates = releases
            .asSequence()
            .filter { release -> release.isForArtist(artistName) }
            .mapNotNull { release ->
                val metadataTrack = bestReleaseMetadataTrack(release.tracks)
                    ?: return@mapNotNull null
                ArtistArtworkCandidate(
                    metadataTrack = metadataTrack,
                    artworkTrack = albumArtworkTrack(release.tracks) ?: metadataTrack,
                )
            }
            .toList()

        val ungroupedCandidates = ungroupedArtistTracks.map { track ->
            ArtistArtworkCandidate(
                metadataTrack = track,
                artworkTrack = track,
            )
        }

        return (releaseCandidates + ungroupedCandidates)
            .distinctBy { it.artworkTrack.uri }
            .maxWithOrNull(
                compareBy<ArtistArtworkCandidate> {
                    releaseSortTimestamp(it.metadataTrack) ?: Long.MIN_VALUE
                }
                    .thenBy { it.metadataTrack.dateModifiedSeconds }
                    .thenBy { it.metadataTrack.dateAddedSeconds }
                    .thenBy { it.metadataTrack.id }
            )
            ?.artworkTrack
    }

    fun artistArtworkTrack(
        artistName: String,
        tracks: List<LocalAudioTrack>,
    ): LocalAudioTrack? = artistArtworkTrack(
        artistName = artistName,
        releases = AlbumParser.parse(tracks),
        ungroupedArtistTracks = tracks.filter { it.album.isNullOrBlank() },
    )

    fun latestReleaseTrack(tracks: List<LocalAudioTrack>): LocalAudioTrack? {
        if (tracks.isEmpty()) return null

        val tracksWithReleaseDate = tracks.filter { releaseSortTimestamp(it) != null }
        val candidates = tracksWithReleaseDate.ifEmpty { tracks }

        return candidates.maxWithOrNull(
            compareBy<LocalAudioTrack> { releaseSortTimestamp(it) ?: Long.MIN_VALUE }
                .thenBy { it.dateModifiedSeconds }
                .thenBy { it.dateAddedSeconds }
                .thenBy { it.id }
        )
    }

    /**
     * Newest releases first, the same ordering the artist page uses: the
     * strongest release date on each release, then the year, then the date
     * the files were added when no release date exists at all.
     */
    fun sortReleasesByRecency(releases: List<AlbumRelease>): List<AlbumRelease> {
        val keyedReleases = releases.map { release ->
            val bestTrack = bestReleaseMetadataTrack(release.tracks)
            ReleaseRecencyKey(
                release = release,
                timestamp = bestTrack?.let { releaseSortTimestamp(it) },
                dateAddedSeconds = bestTrack?.dateAddedSeconds ?: 0L,
                dateModifiedSeconds = bestTrack?.dateModifiedSeconds ?: 0L,
            )
        }

        return keyedReleases.sortedWith { left, right ->
            when {
                left.timestamp != null && right.timestamp != null && left.timestamp != right.timestamp ->
                    right.timestamp.compareTo(left.timestamp)
                left.timestamp != null && right.timestamp == null -> -1
                left.timestamp == null && right.timestamp != null -> 1
                left.dateAddedSeconds != right.dateAddedSeconds ->
                    right.dateAddedSeconds.compareTo(left.dateAddedSeconds)
                left.dateModifiedSeconds != right.dateModifiedSeconds ->
                    right.dateModifiedSeconds.compareTo(left.dateModifiedSeconds)
                else -> String.CASE_INSENSITIVE_ORDER.compare(
                    left.release.title,
                    right.release.title,
                )
            }
        }.map(ReleaseRecencyKey::release)
    }

    /**
     * The release date in the precision the metadata actually carries:
     * a full date, month and year, a year, a day and month, a month, or a
     * day alone. With no release date at all, the date the file was added
     * is used instead, and null when even that is unknown.
     */
    fun releaseDateForDisplay(track: LocalAudioTrack): String? {
        partialReleaseDate(track)?.let { partial ->
            formatPartialReleaseDate(partial)?.let { return it }
        }
        if (track.dateAddedSeconds > 0L) {
            val date = Instant.fromEpochSeconds(track.dateAddedSeconds)
                .toLocalDateTime(TimeZone.currentSystemDefault()).date
            return date.toJavaLocalDate().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
        }
        return null
    }

    /** Returns the release date selected from the strongest metadata on the release tracks. */
    fun releaseDateForDisplay(tracks: List<LocalAudioTrack>): String? =
        bestReleaseMetadataTrack(tracks)?.let { track -> releaseDateForDisplay(track) }

    private fun partialReleaseDate(track: LocalAudioTrack): PartialReleaseDate? {
        parseReleaseDate(track.releaseDate)?.let { parsed ->
            return validPartialDate(
                year = parsed.year,
                month = parsed.month ?: track.releaseMonth,
                day = parsed.day ?: track.releaseDay,
            )
        }
        if (track.releaseYear != null || track.releaseMonth != null || track.releaseDay != null) {
            return validPartialDate(track.releaseYear, track.releaseMonth, track.releaseDay)
        }
        track.metadataDateEpochMillis?.let { epochMillis ->
            val date = Instant.fromEpochMilliseconds(epochMillis)
                .toLocalDateTime(TimeZone.UTC).date
            return PartialReleaseDate(date.year, date.toJavaLocalDate().monthValue, date.day)
        }
        return null
    }

    private fun validPartialDate(year: Int?, month: Int?, day: Int?): PartialReleaseDate? {
        if (year != null && year !in 1000..9999) return null
        if (month != null && month !in 1..12) return null
        if (day != null && day !in 1..31) return null
        if (year == null && month == null && day == null) return null
        // Reject impossible calendar dates (30 February, 31 April, ...).
        try {
            LocalDate(year ?: 2000, month ?: 1, day ?: 1)
        } catch (_: Exception) {
            return null
        }
        return PartialReleaseDate(year, month, day)
    }

    private fun formatPartialReleaseDate(partial: PartialReleaseDate): String? {
        val locale = Locale.getDefault()
        val (year, month, day) = partial
        return when {
            year != null && month != null && day != null ->
                LocalDate(year, month, day).toJavaLocalDate().format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
            year != null && month != null ->
                LocalDate(year, month, 1).toJavaLocalDate().format(DateTimeFormatter.ofPattern("MMM yyyy", locale))
            year != null -> year.toString()
            month != null && day != null ->
                MonthDay.of(month, day).format(DateTimeFormatter.ofPattern("d MMM", locale))
            month != null ->
                MonthDay.of(month, 1).format(DateTimeFormatter.ofPattern("MMM", locale))
            day != null -> day.toString()
            else -> null
        }
    }

    fun releaseSortTimestamp(track: LocalAudioTrack): Long? {
        val parsedReleaseDate = parseReleaseDate(track.releaseDate)
        if (parsedReleaseDate?.month != null) {
            return runCatching {
                LocalDate(
                    year = parsedReleaseDate.year,
                    month = parsedReleaseDate.month,
                    day = parsedReleaseDate.day ?: 1,
                ).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
            }.getOrNull()
        }

        track.metadataDateEpochMillis?.let { return it }

        val releaseYear = releaseYearForDisplay(track) ?: return track.inferredDateEpochMillis
        val releaseDate = runCatching {
            LocalDate(
                year = releaseYear,
                month = Month(track.releaseMonth ?: 1),
                day = track.releaseDay ?: 1,
            ).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
        }.getOrNull()

        return releaseDate ?: track.inferredDateEpochMillis
    }

    private fun releaseDatePriority(track: LocalAudioTrack): Int {
        val parsedReleaseDate = parseReleaseDate(track.releaseDate)
        if (parsedReleaseDate?.day != null) return 500
        if (parsedReleaseDate?.month != null) return 400

        return when (track.releaseDateSource) {
            "EMBEDDED_DATE" -> when (track.releaseDatePrecision) {
                "DAY" -> 500
                "MONTH" -> 400
                else -> 300
            }
            "EMBEDDED_YEAR" -> 250
            "MEDIASTORE_ALBUM_FIRST_YEAR" -> 200
            "MEDIASTORE_YEAR" -> 180
            "MEDIASTORE_ALBUM_FIRST_LAST_YEAR", "MEDIASTORE_ALBUM_LAST_YEAR" -> 100
            else -> 0
        }
    }

    private fun parseReleaseDate(value: String?): ParsedReleaseDate? {
        val text = value?.trim()?.takeIf(String::isNotBlank) ?: return null
        releaseDatePattern.matchEntire(text)?.let { match ->
            val year = match.groupValues[1].toIntOrNull()
                ?.takeIf { it in 1000..9999 } ?: return null
            val month = match.groupValues[2]
                .takeIf(String::isNotEmpty)
                ?.toIntOrNull()
            val day = match.groupValues[3]
                .takeIf(String::isNotEmpty)
                ?.toIntOrNull()
            return validParsedReleaseDate(year, month, day)
        }
        return parseNonIsoReleaseDate(text)
    }

    // Dates that are not year-first: day-first numbers (09-09-2026) and
    // textual months (9 Sep 2026, September 9, 2026, Sep 2026). A tag in
    // any of these forms used to be dropped entirely, so the release fell
    // back to its year or its date added and sorted below newer releases.
    private fun parseNonIsoReleaseDate(text: String): ParsedReleaseDate? {
        dayFirstDatePattern.matchEntire(text)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return null
            val month = match.groupValues[2].toIntOrNull() ?: return null
            val year = match.groupValues[3].toIntOrNull()
                ?.takeIf { it in 1000..9999 } ?: return null
            return validParsedReleaseDate(year, month, day)
        }
        textMonthDatePattern.matchEntire(text)?.let { match ->
            val (day, monthName, year) = when {
                match.groupValues[1].isNotEmpty() -> Triple(
                    match.groupValues[1].toIntOrNull(),
                    match.groupValues[2],
                    match.groupValues[3].toIntOrNull(),
                )
                match.groupValues[4].isNotEmpty() -> Triple(
                    match.groupValues[5].toIntOrNull(),
                    match.groupValues[4],
                    match.groupValues[6].toIntOrNull(),
                )
                else -> Triple(null, match.groupValues[7], match.groupValues[8].toIntOrNull())
            }
            val month = monthNames[monthName.lowercase()] ?: return null
            val validYear = year?.takeIf { it in 1000..9999 } ?: return null
            return validParsedReleaseDate(validYear, month, day)
        }
        return null
    }

    private fun validParsedReleaseDate(year: Int, month: Int?, day: Int?): ParsedReleaseDate? {
        if (day != null && month == null) return null

        return try {
            LocalDate(year, month ?: 1, day ?: 1)
            ParsedReleaseDate(
                year = year,
                month = month,
                day = day,
            )
        } catch (_: Exception) {
            null
        }
    }
}