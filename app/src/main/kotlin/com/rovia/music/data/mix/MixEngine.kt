package com.rovia.music.data.mix

import com.rovia.music.data.local.entity.GenreEntity
import com.rovia.music.data.local.entity.PlaybackTrackEventEntity
import com.rovia.music.data.local.entity.TrackEntity
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

/**
 * The offline recommendation engine behind Daily Mix and genre mixes.
 * Fully local: it reads only the playback statistics, likes,
 * playlists and catalog already stored in Room. No network, no ML model.
 *
 * Signals, in order of weight:
 * - decayed qualified plays (30-day half-life) and decayed listened minutes
 * - likes (strong boost) and playlist membership (endorsement)
 * - artist and genre affinity, so unplayed tracks by favourite artists and
 *   genres surface as discovery. Artist similarity is learned from the
 *   library itself: two artists are similar when they share the
 *   listener's distinctive genres, so an Illenium fan discovers Nurko
 *   and Said The Sky, not a random artist that merely shares a broad tag
 * - discovery is personal only: an unplayed track enters a mix because
 *   its artist is played or similar to a favourite, or because the track
 *   is liked or sits in a playlist. A stranger artist that only shares a
 *   broad genre is not discovery, it is noise, and only fills a mix as a
 *   last resort when the personal pool cannot fill it
 * - era similarity against the taste year (the weighted year of the most
 *   played tracks), as a soft factor, never a hard filter
 * - time-bucket affinity: a track (falling back to its genre, then to the
 *   global habit) played more often in the current bucket ranks higher
 *
 * A mix is stable inside its (date, time bucket) window: generation is
 * deterministic for a given input snapshot, and the repository only
 * regenerates when the window rolls over or the source fingerprint changes.
 */
object MixEngine {
    const val MIX_SIZE = 25
    const val MAX_GENRE_MIXES = 4
    const val MIN_GENRE_MIX_TRACKS = 5
    const val MAX_TRACKS_PER_ARTIST = 3
    const val FAVORITE_FRACTION = 0.6
    const val RECENT_PLAY_EXCLUSION_HOURS = 2L
    const val EVENT_WINDOW_DAYS = 90L
    const val DECAY_HALF_LIFE_DAYS = 30.0
    const val MIN_QUALIFIED_PLAYS_FOR_HISTORY = 10
    const val OVERLAP_PENALTY = 0.5
    const val LIKE_BOOST = 3.0
    const val PLAYLIST_BOOST_PER_MEMBERSHIP = 1.0
    const val PLAYLIST_BOOST_CAP = 2.0
    const val LISTEN_MINUTES_WEIGHT = 0.1
    const val LISTEN_MINUTES_CAP = 2.0
    const val AFFINITY_WEIGHT = 0.5
    const val TOP_ARTISTS_FOR_SIMILARITY = 10
    const val SIMILAR_ARTIST_THRESHOLD = 0.25

    /** Everything the engine needs, loaded once per generation by the repository. */
    data class Inputs(
        val tracks: List<TrackEntity>,
        val genres: List<GenreEntity>,
        val trackGenres: Map<Long, List<Long>>,
        val trackArtists: Map<Long, List<Long>>,
        val events: List<PlaybackTrackEventEntity>,
        val likedAt: Map<Long, Long>,
        val playlistMembership: Map<Long, Int>,
        val nowEpochMillis: Long,
        val zoneId: ZoneId = ZoneId.systemDefault(),
    )

    private data class TrackStats(
        val playScore: Double,
        val listenMinutes: Double,
        val qualifiedCount: Int,
        val bucketQualified: IntArray,
        val lastQualifiedAt: Long?,
    )

    private data class ScoringContext(
        val stats: Map<Long, TrackStats>,
        val artistAffinity: Map<Long, Double>,
        val genreAffinity: Map<Long, Double>,
        val maxArtistAffinity: Double,
        val maxGenreAffinity: Double,
        val tasteYear: Double?,
        val genreBucketShares: Map<Long, DoubleArray>,
        val globalBucketShares: DoubleArray,
        val artistSimilarityBoost: Map<Long, Double>,
        val discoveryEligible: Set<Long>,
        val artistGenres: Map<Long, Set<Long>>,
        val genreIdf: Map<Long, Double>,
        val primaryArtistOf: Map<Long, Long?>,
        val totalQualified: Int,
        val releaseYearByTrack: Map<Long, Int?>,
    )

    /** Daily Mix: favourites first, then discovery, filled with recent adds. */
    fun buildDaily(
        inputs: Inputs,
        date: LocalDate,
        bucket: TimeBucket,
        previousMixTrackIds: Set<Long>,
    ): List<Long> {
        if (inputs.tracks.isEmpty()) return emptyList()
        val context = buildScoringContext(inputs)
        if (context.totalQualified < MIN_QUALIFIED_PLAYS_FOR_HISTORY) {
            return coldStartOrder(inputs, date, bucket).take(MIX_SIZE)
        }

        val ranked = rankTracks(inputs, context, bucket, previousMixTrackIds)
        val favorites = ranked.filter { (context.stats[it]?.qualifiedCount ?: 0) > 0 }
        val discovery = ranked.filter {
            (context.stats[it]?.qualifiedCount ?: 0) == 0 && it in context.discoveryEligible
        }
        val gatedRanked = ranked.filter { isPersonalTrack(it, inputs, context) }
        val favoriteSlots = (MIX_SIZE * FAVORITE_FRACTION).toInt()
        val discoverySlots = MIX_SIZE - favoriteSlots

        val picked = LinkedHashSet<Long>()
        val artistCounts = HashMap<Long, Int>()
        selectFromPool(
            pool = favorites,
            slots = favoriteSlots,
            picked = picked,
            artistCounts = artistCounts,
            primaryArtistOf = context.primaryArtistOf,
            lastQualifiedAt = context.stats.mapValues { it.value.lastQualifiedAt },
            nowEpochMillis = inputs.nowEpochMillis,
            respectRecency = true,
        )
        selectFromPool(
            pool = discovery,
            slots = discoverySlots,
            picked = picked,
            artistCounts = artistCounts,
            primaryArtistOf = context.primaryArtistOf,
            lastQualifiedAt = context.stats.mapValues { it.value.lastQualifiedAt },
            nowEpochMillis = inputs.nowEpochMillis,
            respectRecency = true,
        )
        if (picked.size < MIX_SIZE) {
            selectFromPool(
                pool = gatedRanked,
                slots = MIX_SIZE - picked.size,
                picked = picked,
                artistCounts = artistCounts,
                primaryArtistOf = context.primaryArtistOf,
                lastQualifiedAt = context.stats.mapValues { it.value.lastQualifiedAt },
                nowEpochMillis = inputs.nowEpochMillis,
                respectRecency = false,
            )
        }
        if (picked.size < MIX_SIZE) {
            selectFromPool(
                pool = coldStartOrder(inputs, date, bucket),
                slots = MIX_SIZE - picked.size,
                picked = picked,
                artistCounts = artistCounts,
                primaryArtistOf = context.primaryArtistOf,
                lastQualifiedAt = context.stats.mapValues { it.value.lastQualifiedAt },
                nowEpochMillis = inputs.nowEpochMillis,
                respectRecency = false,
            )
        }
        if (picked.size < MIX_SIZE) {
            selectFromPool(
                pool = ranked,
                slots = MIX_SIZE - picked.size,
                picked = picked,
                artistCounts = artistCounts,
                primaryArtistOf = context.primaryArtistOf,
                lastQualifiedAt = context.stats.mapValues { it.value.lastQualifiedAt },
                nowEpochMillis = inputs.nowEpochMillis,
                respectRecency = false,
            )
        }
        return picked.toList()
    }

    /** "<Genre> for You": the same scoring, restricted to one genre's tracks. */
    fun buildGenre(
        inputs: Inputs,
        genreId: Long,
        date: LocalDate,
        bucket: TimeBucket,
        previousMixTrackIds: Set<Long>,
    ): List<Long> {
        val pool = inputs.tracks
            .filter { track -> inputs.trackGenres[track.trackId].orEmpty().contains(genreId) }
            .map(TrackEntity::trackId)
        if (pool.size < MIN_GENRE_MIX_TRACKS) return emptyList()

        val context = buildScoringContext(inputs)
        if (context.totalQualified < MIN_QUALIFIED_PLAYS_FOR_HISTORY) {
            return coldStartOrder(inputs, date, bucket)
                .filter { it in pool }
                .take(MIX_SIZE)
        }

        val ranked = rankTracks(inputs, context, bucket, previousMixTrackIds)
            .filter { it in pool }
        val favorites = ranked.filter { (context.stats[it]?.qualifiedCount ?: 0) > 0 }
        val discovery = ranked.filter {
            (context.stats[it]?.qualifiedCount ?: 0) == 0 && it in context.discoveryEligible
        }
        val gatedRanked = ranked.filter { isPersonalTrack(it, inputs, context) }
        val favoriteSlots = (MIX_SIZE * FAVORITE_FRACTION).toInt()
        val discoverySlots = MIX_SIZE - favoriteSlots

        val picked = LinkedHashSet<Long>()
        val artistCounts = HashMap<Long, Int>()
        val lastQualifiedAt = context.stats.mapValues { it.value.lastQualifiedAt }
        selectFromPool(
            pool = favorites,
            slots = favoriteSlots,
            picked = picked,
            artistCounts = artistCounts,
            primaryArtistOf = context.primaryArtistOf,
            lastQualifiedAt = lastQualifiedAt,
            nowEpochMillis = inputs.nowEpochMillis,
            respectRecency = true,
        )
        selectFromPool(
            pool = discovery,
            slots = discoverySlots,
            picked = picked,
            artistCounts = artistCounts,
            primaryArtistOf = context.primaryArtistOf,
            lastQualifiedAt = lastQualifiedAt,
            nowEpochMillis = inputs.nowEpochMillis,
            respectRecency = true,
        )
        if (picked.size < MIX_SIZE) {
            selectFromPool(
                pool = gatedRanked,
                slots = MIX_SIZE - picked.size,
                picked = picked,
                artistCounts = artistCounts,
                primaryArtistOf = context.primaryArtistOf,
                lastQualifiedAt = lastQualifiedAt,
                nowEpochMillis = inputs.nowEpochMillis,
                respectRecency = false,
            )
        }
        if (picked.size < MIX_SIZE) {
            selectFromPool(
                pool = coldStartOrder(inputs, date, bucket).filter { it in pool },
                slots = MIX_SIZE - picked.size,
                picked = picked,
                artistCounts = artistCounts,
                primaryArtistOf = context.primaryArtistOf,
                lastQualifiedAt = lastQualifiedAt,
                nowEpochMillis = inputs.nowEpochMillis,
                respectRecency = false,
            )
        }
        if (picked.size < MIX_SIZE) {
            selectFromPool(
                pool = ranked,
                slots = MIX_SIZE - picked.size,
                picked = picked,
                artistCounts = artistCounts,
                primaryArtistOf = context.primaryArtistOf,
                lastQualifiedAt = lastQualifiedAt,
                nowEpochMillis = inputs.nowEpochMillis,
                respectRecency = false,
            )
        }
        return picked.toList()
    }

    /**
     * How much of the reference artist's weighted genres the candidate
     * also covers, from 0.0 (nothing in common) to 1.0 (covers it all).
     * Genre weights are IDF values, so a shared rare sub-genre counts far
     * more than a shared common genre.
     */
    private fun artistSimilarity(
        candidateId: Long,
        referenceId: Long,
        artistGenres: Map<Long, Set<Long>>,
        genreIdf: Map<Long, Double>,
    ): Double {
        val candidateGenres = artistGenres[candidateId].orEmpty()
        val referenceGenres = artistGenres[referenceId].orEmpty()
        val referenceWeight = referenceGenres.sumOf { genreIdf[it] ?: 0.0 }
        if (referenceWeight <= 0.0) return 0.0
        val sharedWeight = candidateGenres.intersect(referenceGenres)
            .sumOf { genreIdf[it] ?: 0.0 }
        return (sharedWeight / referenceWeight).coerceIn(0.0, 1.0)
    }

    /** A track the listener already knows (played) or may discover (eligible). */
    private fun isPersonalTrack(
        trackId: Long,
        inputs: Inputs,
        context: ScoringContext,
    ): Boolean {
        if ((context.stats[trackId]?.qualifiedCount ?: 0) > 0) return true
        return trackId in context.discoveryEligible
    }

    /** The top genres by decayed play affinity, each with enough tracks for a mix. */
    fun topGenres(inputs: Inputs, limit: Int = 2): List<GenreEntity> {
        val context = buildScoringContext(inputs)
        val trackCountByGenre = HashMap<Long, Int>()
        inputs.trackGenres.forEach { (_, genreIds) ->
            genreIds.forEach { genreId ->
                trackCountByGenre[genreId] = (trackCountByGenre[genreId] ?: 0) + 1
            }
        }
        // Affinity first, library size as the tiebreak: with no history
        // every affinity is zero, so the biggest genres in the library
        // win instead of whichever genre the database listed first.
        return inputs.genres
            .filter { genre ->
                (trackCountByGenre[genre.genreId] ?: 0) >= MIN_GENRE_MIX_TRACKS
            }
            .sortedWith(
                compareByDescending<GenreEntity> { genre ->
                    context.genreAffinity[genre.genreId] ?: 0.0
                }.thenByDescending { genre ->
                    trackCountByGenre[genre.genreId] ?: 0
                }
            )
            .take(limit)
    }

    private fun rankTracks(
        inputs: Inputs,
        context: ScoringContext,
        bucket: TimeBucket,
        previousMixTrackIds: Set<Long>,
    ): List<Long> = inputs.tracks
        .map { track ->
            val base = scoreTrack(track.trackId, inputs, context, bucket)
            val penalized = if (track.trackId in previousMixTrackIds) {
                base * OVERLAP_PENALTY
            } else {
                base
            }
            track.trackId to penalized
        }
        .sortedWith(
            compareByDescending<Pair<Long, Double>> { it.second }
                .thenBy { it.first },
        )
        .map { it.first }

    private fun scoreTrack(
        trackId: Long,
        inputs: Inputs,
        context: ScoringContext,
        bucket: TimeBucket,
    ): Double {
        val stats = context.stats[trackId]
        val playScore = stats?.playScore ?: 0.0
        val listenMinutes = stats?.listenMinutes ?: 0.0
        val likeBoost = if (trackId in inputs.likedAt) LIKE_BOOST else 0.0
        val playlistBoost = minOf(
            (inputs.playlistMembership[trackId] ?: 0) * PLAYLIST_BOOST_PER_MEMBERSHIP,
            PLAYLIST_BOOST_CAP,
        )
        val base = playScore +
            minOf(listenMinutes * LISTEN_MINUTES_WEIGHT, LISTEN_MINUTES_CAP) +
            likeBoost + playlistBoost

        val primaryArtistId = context.primaryArtistOf[trackId]
        val ownArtistNorm =
            (context.artistAffinity[primaryArtistId] ?: 0.0) / context.maxArtistAffinity
        val similarArtistNorm = context.artistSimilarityBoost[primaryArtistId] ?: 0.0
        val artistBoost = AFFINITY_WEIGHT * maxOf(ownArtistNorm, similarArtistNorm)
        val genreBoost = AFFINITY_WEIGHT * (
            inputs.trackGenres[trackId].orEmpty()
                .maxOfOrNull { genreId ->
                    (context.genreAffinity[genreId] ?: 0.0) / context.maxGenreAffinity
                } ?: 0.0
            )

        val year = context.releaseYearByTrack[trackId]
        val eraFactor = 0.6 + 0.4 * eraSimilarity(year, context.tasteYear)
        val timeFactor = 0.75 + 0.25 * (
            bucketAffinity(trackId, inputs, context, bucket) / 0.25
            ).coerceIn(0.0, 2.0)

        return (base + artistBoost + genreBoost) * eraFactor * timeFactor
    }

    private fun eraSimilarity(year: Int?, tasteYear: Double?): Double {
        if (year == null || tasteYear == null) return 0.5
        val diff = abs(year - tasteYear)
        return when {
            diff < 0.5 -> 1.0
            diff < 1.5 -> 0.7
            diff < 2.5 -> 0.4
            year / 10 == tasteYear.toInt() / 10 -> 0.15
            else -> 0.0
        }
    }

    private fun bucketAffinity(
        trackId: Long,
        inputs: Inputs,
        context: ScoringContext,
        bucket: TimeBucket,
    ): Double {
        val stats = context.stats[trackId]
        val qualifiedCount = stats?.qualifiedCount ?: 0
        if (qualifiedCount >= 3) {
            return stats!!.bucketQualified[bucket.ordinal].toDouble() / qualifiedCount
        }
        val bestGenreId = inputs.trackGenres[trackId].orEmpty()
            .maxByOrNull { genreId -> context.genreAffinity[genreId] ?: 0.0 }
        if (bestGenreId != null) {
            val shares = context.genreBucketShares[bestGenreId]
            if (shares != null) return shares[bucket.ordinal]
        }
        return context.globalBucketShares[bucket.ordinal]
    }

    private fun selectFromPool(
        pool: List<Long>,
        slots: Int,
        picked: MutableSet<Long>,
        artistCounts: MutableMap<Long, Int>,
        primaryArtistOf: Map<Long, Long?>,
        lastQualifiedAt: Map<Long, Long?>,
        nowEpochMillis: Long,
        respectRecency: Boolean,
    ) {
        if (slots <= 0) return
        val recentCutoff = nowEpochMillis - RECENT_PLAY_EXCLUSION_HOURS * 3_600_000L
        var taken = 0
        for (trackId in pool) {
            if (taken >= slots) break
            if (trackId in picked) continue
            val artistId = primaryArtistOf[trackId]
            if (artistId != null && (artistCounts[artistId] ?: 0) >= MAX_TRACKS_PER_ARTIST) {
                continue
            }
            if (respectRecency) {
                val last = lastQualifiedAt[trackId]
                if (last != null && last >= recentCutoff) continue
            }
            picked += trackId
            if (artistId != null) {
                artistCounts[artistId] = (artistCounts[artistId] ?: 0) + 1
            }
            taken++
        }
    }

    /**
     * Cold start: no usable history yet. Liked tracks first (most recently
     * liked first), then recently added, then the rest in a shuffle seeded by
     * (date, bucket) so the list is stable inside its window.
     */
    private fun coldStartOrder(
        inputs: Inputs,
        date: LocalDate,
        bucket: TimeBucket,
    ): List<Long> {
        val liked = inputs.likedAt.entries
            .sortedByDescending { it.value }
            .map { it.key }
        val likedSet = liked.toSet()
        val recent = inputs.tracks
            .filter { it.trackId !in likedSet }
            .sortedWith(
                compareByDescending<TrackEntity> { it.dateAddedSeconds }
                    .thenBy { it.trackId },
            )
            .map(TrackEntity::trackId)
            .take(10)
        val recentSet = recent.toSet()
        val remaining = inputs.tracks
            .map(TrackEntity::trackId)
            .filter { it !in likedSet && it !in recentSet }
        val seed = date.toEpochDay() * 31L + bucket.ordinal
        return liked + recent + remaining.shuffled(Random(seed))
    }

    private fun buildScoringContext(inputs: Inputs): ScoringContext {
        val trackIds = inputs.tracks.map(TrackEntity::trackId).toSet()
        val statsByTrack = HashMap<Long, TrackStats>()
        val genreBucketQualified = HashMap<Long, IntArray>()
        val genreBucketTotal = HashMap<Long, Int>()
        val globalBucketQualified = IntArray(TimeBucket.entries.size)
        var totalQualified = 0

        val releaseYearByTrack = inputs.tracks.associate { it.trackId to it.releaseYear }

        inputs.events.forEach { event ->
            val trackId = event.trackId ?: return@forEach
            if (trackId !in trackIds) return@forEach
            val ageDays = ((inputs.nowEpochMillis - event.startedAtEpochMillis) / 86_400_000.0)
                .coerceAtLeast(0.0)
            val decay = 0.5.pow(ageDays / DECAY_HALF_LIFE_DAYS)
            val hour = java.time.Instant.ofEpochMilli(event.startedAtEpochMillis)
                .atZone(inputs.zoneId).hour
            val bucket = timeBucketForHour(hour)
            val previous = statsByTrack[trackId]
            val bucketQualified = previous?.bucketQualified ?: IntArray(TimeBucket.entries.size)
            val qualifiedDelta = if (event.qualifiedPlay) 1 else 0
            if (event.qualifiedPlay) {
                bucketQualified[bucket.ordinal] += 1
                globalBucketQualified[bucket.ordinal] += 1
                totalQualified += 1
                inputs.trackGenres[trackId].orEmpty().forEach { genreId ->
                    val genreBuckets = genreBucketQualified.getOrPut(genreId) {
                        IntArray(TimeBucket.entries.size)
                    }
                    genreBuckets[bucket.ordinal] += 1
                    genreBucketTotal[genreId] = (genreBucketTotal[genreId] ?: 0) + 1
                }
            }
            statsByTrack[trackId] = TrackStats(
                playScore = (previous?.playScore ?: 0.0) +
                    decay * if (event.qualifiedPlay) 1.0 else 0.25,
                listenMinutes = (previous?.listenMinutes ?: 0.0) +
                    (event.heardDurationMs * decay / 60_000.0),
                qualifiedCount = (previous?.qualifiedCount ?: 0) + qualifiedDelta,
                bucketQualified = bucketQualified,
                lastQualifiedAt = if (event.qualifiedPlay) {
                    maxOf(previous?.lastQualifiedAt ?: 0L, event.startedAtEpochMillis)
                } else {
                    previous?.lastQualifiedAt
                },
            )
        }

        val artistAffinity = HashMap<Long, Double>()
        val genreAffinity = HashMap<Long, Double>()
        statsByTrack.forEach { (trackId, stats) ->
            inputs.trackArtists[trackId].orEmpty().forEach { artistId ->
                artistAffinity[artistId] = (artistAffinity[artistId] ?: 0.0) + stats.playScore
            }
            inputs.trackGenres[trackId].orEmpty().forEach { genreId ->
                genreAffinity[genreId] = (genreAffinity[genreId] ?: 0.0) + stats.playScore
            }
        }
        val maxArtistAffinity = artistAffinity.values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
        val maxGenreAffinity = genreAffinity.values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0

        // Artist similarity, learned from the library itself. A genre's
        // weight is its IDF over the library, so sharing a rare
        // sub-genre (melodic dubstep) counts far more than sharing a
        // common tag (pop). Two artists are similar when one covers the
        // other's distinctive genres.
        val genreTrackCounts = HashMap<Long, Int>()
        inputs.trackGenres.forEach { (_, genreIds) ->
            genreIds.forEach { genreId ->
                genreTrackCounts[genreId] = (genreTrackCounts[genreId] ?: 0) + 1
            }
        }
        val totalTracks = inputs.tracks.size.coerceAtLeast(1)
        val genreIdf = genreTrackCounts.mapValues { (_, count) ->
            ln(totalTracks.toDouble() / count.toDouble())
        }
        val artistGenres = HashMap<Long, MutableSet<Long>>()
        inputs.trackArtists.forEach { (trackId, artistIds) ->
            val genreIds = inputs.trackGenres[trackId].orEmpty()
            artistIds.forEach { artistId ->
                artistGenres.getOrPut(artistId) { mutableSetOf() } += genreIds
            }
        }
        val topArtists = artistAffinity.entries
            .sortedByDescending { it.value }
            .take(TOP_ARTISTS_FOR_SIMILARITY)
            .map { it.key to (it.value / maxArtistAffinity) }
        val artistSimilarityBoost = HashMap<Long, Double>()
        artistGenres.forEach { (artistId, _) ->
            var best = 0.0
            topArtists.forEach { (topArtistId, topAffinityNorm) ->
                if (topArtistId != artistId) {
                    val similarity = artistSimilarity(
                        artistId, topArtistId, artistGenres, genreIdf,
                    )
                    best = maxOf(best, similarity * topAffinityNorm)
                }
            }
            if (best > 0.0) artistSimilarityBoost[artistId] = best
        }
        // Discovery is personal only. An unplayed track may enter a mix
        // because its artist is played, or similar to a favourite
        // artist, or because the track itself is liked or sits in a
        // playlist. Anything else is a stranger that merely shares a
        // broad genre, and only fills a mix as a last resort.
        val discoveryEligible = inputs.tracks
            .filter { track ->
                val artistId = inputs.trackArtists[track.trackId]?.firstOrNull()
                val ownAffinity = artistId != null &&
                    (artistAffinity[artistId] ?: 0.0) > 0.0
                val similar = artistId != null &&
                    (artistSimilarityBoost[artistId] ?: 0.0) >= SIMILAR_ARTIST_THRESHOLD
                ownAffinity || similar ||
                    track.trackId in inputs.likedAt ||
                    (inputs.playlistMembership[track.trackId] ?: 0) > 0
            }
            .map { it.trackId }
            .toSet()

        val topByPlay = statsByTrack.entries
            .sortedByDescending { it.value.playScore }
            .take(20)
        val yearWeights = topByPlay.mapNotNull { (trackId, stats) ->
            val year = releaseYearByTrack[trackId]
            if (year != null) year.toDouble() to stats.playScore else null
        }
        val tasteYear = if (yearWeights.size >= 3) {
            val weightSum = yearWeights.sumOf { it.second }
            if (weightSum > 0.0) {
                yearWeights.sumOf { it.first * it.second } / weightSum
            } else {
                null
            }
        } else {
            null
        }

        val genreBucketShares = genreBucketTotal.mapValues { (genreId, total) ->
            val buckets = genreBucketQualified[genreId] ?: IntArray(TimeBucket.entries.size)
            DoubleArray(TimeBucket.entries.size) { index ->
                if (total > 0) buckets[index].toDouble() / total else 0.25
            }
        }
        val globalBucketShares = DoubleArray(TimeBucket.entries.size) { index ->
            if (totalQualified > 0) {
                globalBucketQualified[index].toDouble() / totalQualified
            } else {
                0.25
            }
        }

        return ScoringContext(
            stats = statsByTrack,
            artistAffinity = artistAffinity,
            genreAffinity = genreAffinity,
            maxArtistAffinity = maxArtistAffinity,
            maxGenreAffinity = maxGenreAffinity,
            tasteYear = tasteYear,
            genreBucketShares = genreBucketShares,
            globalBucketShares = globalBucketShares,
            artistSimilarityBoost = artistSimilarityBoost,
            discoveryEligible = discoveryEligible,
            artistGenres = artistGenres,
            genreIdf = genreIdf,
            primaryArtistOf = inputs.trackArtists.mapValues { it.value.firstOrNull() },
            totalQualified = totalQualified,
            releaseYearByTrack = releaseYearByTrack,
        )
    }
}
