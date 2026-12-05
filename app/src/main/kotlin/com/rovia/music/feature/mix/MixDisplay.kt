package com.rovia.music.feature.mix

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rovia.music.R
import com.rovia.music.data.mix.HomeMixCard
import com.rovia.music.data.mix.MixDetail
import com.rovia.music.data.mix.MixType
import com.rovia.music.data.mix.TimeBucket
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The display title of a mix, in the current locale. */
@Composable
fun mixTitle(
    type: MixType,
    genreName: String?,
): String = when (type) {
    MixType.DAILY -> stringResource(R.string.mix_daily_title)
    MixType.GENRE -> stringResource(R.string.mix_for_you_title, genreName.orEmpty())
}

/** The display subtitle of a mix: date and bucket, or genre basis. */
@Composable
fun mixSubtitle(
    type: MixType,
    genreName: String?,
    date: LocalDate?,
    bucket: TimeBucket?,
): String = when (type) {
    MixType.DAILY -> {
        val dateLabel = date?.let { formatMixDate(it) }.orEmpty()
        val bucketLabel = bucket?.let { timeBucketName(it) }.orEmpty()
        listOf(dateLabel, bucketLabel).filter { it.isNotBlank() }.joinToString(" • ")
    }
    MixType.GENRE -> stringResource(R.string.mix_subtitle_genre, genreName.orEmpty())
}

@Composable
fun timeBucketName(bucket: TimeBucket): String = stringResource(
    when (bucket) {
        TimeBucket.MORNING -> R.string.mix_bucket_morning
        TimeBucket.AFTERNOON -> R.string.mix_bucket_afternoon
        TimeBucket.EVENING -> R.string.mix_bucket_evening
        TimeBucket.NIGHT -> R.string.mix_bucket_night
    }
)

/** The date label used in subtitles and in saved playlist names. */
fun formatMixDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))

@Composable
fun HomeMixCard.displayTitle(): String =
    mixTitle(descriptor.type, genreName)

@Composable
fun HomeMixCard.displaySubtitle(): String =
    mixSubtitle(descriptor.type, genreName, date, bucket)

@Composable
fun MixDetail.displayTitle(): String =
    mixTitle(descriptor.type, genreName)

@Composable
fun MixDetail.displaySubtitle(): String =
    mixSubtitle(descriptor.type, genreName, date, bucket)
