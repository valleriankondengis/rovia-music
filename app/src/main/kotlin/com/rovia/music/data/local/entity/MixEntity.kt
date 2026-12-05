package com.rovia.music.data.local.entity

import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * A generated personalized mix, frozen for one (date, time bucket).
 *
 * The mix key encodes the mix identity and its validity window, for example
 * "daily:2026-11-30:night" or "genre:techno:2026-11-30:evening".
 * A mix is regenerated when its key is missing,
 * when the stored source fingerprint no longer matches the current library
 * state (a like, playlist, or catalog change), or when the (date, bucket)
 * window rolls over. The display title is derived from [mixType] and
 * [genreName] by the UI, so no locale is baked into the stored row.
 */
@Entity(
    tableName = "mixes",
    indices = [
        Index(value = ["mixKey"], unique = true),
        Index(value = ["mixType", "validDate", "timeBucket"]),
    ],
)
data class MixEntity(
    @PrimaryKey(autoGenerate = true)
    val mixId: Long = 0,
    val mixKey: String,
    val mixType: String,
    val genreName: String? = null,
    val validDate: String,
    val timeBucket: String,
    val sourceFingerprint: String,
    val generatedAtEpochMillis: Long,
    val trackCount: Int = 0,
)

/**
 * One ordered entry of a stored mix. The track id is nullable so the entry
 * still displays (from its snapshots) when the underlying track was removed
 * from the library after the mix was generated.
 */
@Entity(
    tableName = "mix_tracks",
    foreignKeys = [
        ForeignKey(
            entity = MixEntity::class,
            parentColumns = ["mixId"],
            childColumns = ["mixId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["trackId"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["mixId", "sortOrder"]),
        Index(value = ["trackId"]),
    ],
)
data class MixTrackEntity(
    @PrimaryKey(autoGenerate = true)
    val mixTrackId: Long = 0,
    val mixId: Long,
    val trackId: Long? = null,
    val sortOrder: Int,
    val titleSnapshot: String,
    val artistCreditSnapshot: String? = null,
    val albumTitleSnapshot: String? = null,
    val artworkSourceUriSnapshot: String? = null,
)
