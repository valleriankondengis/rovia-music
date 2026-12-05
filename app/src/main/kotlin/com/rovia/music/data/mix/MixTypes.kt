package com.rovia.music.data.mix

import com.rovia.music.data.mediastore.LocalAudioTrack
import java.time.LocalDate

/** The kinds of personalized mixes the engine produces: Daily Mix and genre mixes. */
enum class MixType {
    DAILY,
    GENRE,
}

/**
 * The four time buckets a day is split into. A mix is frozen inside its
 * bucket and regenerates when the bucket rolls over, so each part of the
 * day gets its own list.
 */
enum class TimeBucket {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT,
}

fun timeBucketForHour(hour: Int): TimeBucket = when (hour) {
    in 6..11 -> TimeBucket.MORNING
    in 12..16 -> TimeBucket.AFTERNOON
    in 17..21 -> TimeBucket.EVENING
    else -> TimeBucket.NIGHT
}

/**
 * Identifies one mix. The key encodes the mix and its validity window, and
 * matches the stored [com.rovia.music.data.local.entity.MixEntity.mixKey].
 */
data class MixDescriptor(
    val type: MixType,
    val key: String,
) {
    companion object {
        fun daily(date: LocalDate, bucket: TimeBucket): MixDescriptor =
            MixDescriptor(
                type = MixType.DAILY,
                key = "daily:${date}:${bucket.name.lowercase()}",
            )

        fun genre(
            genreIdentityKey: String,
            date: LocalDate,
            bucket: TimeBucket,
        ): MixDescriptor = MixDescriptor(
            type = MixType.GENRE,
            key = "genre:$genreIdentityKey:${date}:${bucket.name.lowercase()}",
        )

        /**
         * Parses a mix key back into its parts, or null when malformed.
         * The date and bucket are always the last two segments; the id is
         * everything in between, because a genre identity key itself
         * carries a "genre:" prefix, so a genre key has five segments
         * and a fixed four-way split returns null for every genre mix.
         */
        fun parse(key: String): ParsedMixKey? {
            val parts = key.split(':')
            if (parts.size < 3) return null
            val type = runCatching { MixType.valueOf(parts[0].uppercase()) }.getOrNull()
                ?: return null
            val date = runCatching { LocalDate.parse(parts[parts.size - 2]) }.getOrNull()
                ?: return null
            val bucket = runCatching { TimeBucket.valueOf(parts.last().uppercase()) }.getOrNull()
                ?: return null
            val id = parts.subList(1, parts.size - 2).joinToString(":")
            return ParsedMixKey(type = type, id = id, date = date, bucket = bucket)
        }
    }
}

/** A parsed mix key: the mix type, its identity (genre key), and its window. */
data class ParsedMixKey(
    val type: MixType,
    val id: String,
    val date: LocalDate,
    val bucket: TimeBucket,
)

/** One mix card on Home. The title and subtitle are formatted by the UI. */
data class HomeMixCard(
    val descriptor: MixDescriptor,
    val genreName: String? = null,
    val date: LocalDate? = null,
    val bucket: TimeBucket? = null,
    val trackCount: Int,
    val artworkUri: String? = null,
)

/** A mix with its resolved tracks, as shown on the mix detail page. */
data class MixDetail(
    val descriptor: MixDescriptor,
    val genreName: String? = null,
    val date: LocalDate? = null,
    val bucket: TimeBucket? = null,
    val tracks: List<LocalAudioTrack>,
    val artworkUri: String? = null,
    val generatedAtEpochMillis: Long,
)
