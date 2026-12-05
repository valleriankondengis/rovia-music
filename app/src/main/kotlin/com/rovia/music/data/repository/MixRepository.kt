package com.rovia.music.data.repository

import com.rovia.music.data.local.database.RoviaDatabase
import com.rovia.music.data.local.entity.MixEntity
import com.rovia.music.data.local.entity.MixTrackEntity
import com.rovia.music.data.mix.HomeMixCard
import com.rovia.music.data.mix.MixDescriptor
import com.rovia.music.data.mix.MixDetail
import com.rovia.music.data.mix.MixEngine
import com.rovia.music.data.mix.MixType
import com.rovia.music.data.mix.TimeBucket
import com.rovia.music.data.mix.timeBucketForHour
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Owns the stored mixes: generation through [MixEngine], the frozen
 * (date, time bucket) snapshots in Room, and saving a mix as a playlist.
 *
 * A stored mix is reused while its window is current and its source
 * fingerprint still matches the library state. The fingerprint covers the
 * three things that regenerate a mix inside its window: likes, playlists,
 * and the track catalog. Plays deliberately do not invalidate a mix, so
 * listening never shakes the list; today's listening shapes tomorrow's mix
 * through the decayed scores instead.
 */
class MixRepository(
    private val database: RoviaDatabase,
    private val libraryRepository: LibraryRepository,
    private val userLibraryRepository: UserLibraryRepository,
) {
    private val mixDao = database.mixDao()
    private val trackDao = database.trackDao()
    private val genreDao = database.genreDao()
    private val catalogRelationDao = database.catalogRelationDao()
    private val playbackTrackEventDao = database.playbackTrackEventDao()
    private val likedTrackDao = database.likedTrackDao()
    private val playlistDao = database.playlistDao()

    // In-memory cache of the last Home card list. A card list only changes
    // when the date, the time bucket, or the fingerprint (likes, playlists,
    // catalog) changes, so an unchanged refresh returns the cached cards
    // without re-reading the whole catalog and rebuilding every mix.
    private var cachedHomeCards: List<HomeMixCard>? = null
    private var cachedHomeFingerprint: String? = null
    private var cachedHomeDate: LocalDate? = null
    private var cachedHomeBucket: TimeBucket? = null

    /** The mixes for Home: Daily Mix, then the top genre mixes. */
    suspend fun getHomeMixCards(
        now: LocalDateTime = LocalDateTime.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<HomeMixCard> = withContext(Dispatchers.Default) {
        val date = now.toLocalDate()
        val bucket = timeBucketForHour(now.hour)
        awaitCatalogReady()
        cleanupOldMixes(date)
        val fingerprint = computeFingerprint()
        if (cachedHomeCards != null &&
            cachedHomeFingerprint == fingerprint &&
            cachedHomeDate == date &&
            cachedHomeBucket == bucket
        ) {
            return@withContext cachedHomeCards!!
        }
        val inputs = loadInputs(now, zoneId)
        if (inputs.tracks.isEmpty()) return@withContext emptyList()

        val cards = mutableListOf<HomeMixCard>()

        val dailyDescriptor = MixDescriptor.daily(date, bucket)
        val daily = ensureMix(dailyDescriptor, inputs, date, bucket, fingerprint)
        if (daily != null) {
            cards += HomeMixCard(
                descriptor = dailyDescriptor,
                date = date,
                bucket = bucket,
                trackCount = daily.trackCount,
                artworkUri = firstArtworkUri(daily.mixId),
            )
        }

        MixEngine.topGenres(inputs, limit = MixEngine.MAX_GENRE_MIXES).forEach { genre ->
            val descriptor = MixDescriptor.genre(genre.identityKey, date, bucket)
            val mix = ensureMix(descriptor, inputs, date, bucket, fingerprint)
            if (mix != null && mix.trackCount >= MixEngine.MIN_GENRE_MIX_TRACKS) {
                cards += HomeMixCard(
                    descriptor = descriptor,
                    genreName = genre.name,
                    date = date,
                    bucket = bucket,
                    trackCount = mix.trackCount,
                    artworkUri = firstArtworkUri(mix.mixId),
                )
            }
        }

        cachedHomeCards = cards
        cachedHomeFingerprint = fingerprint
        cachedHomeDate = date
        cachedHomeBucket = bucket
        cards
    }

    suspend fun getMixDetail(
        descriptor: MixDescriptor,
        now: LocalDateTime = LocalDateTime.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): MixDetail? = withContext(Dispatchers.Default) {
        val parsed = MixDescriptor.parse(descriptor.key)
        val date = parsed?.date ?: now.toLocalDate()
        val bucket = parsed?.bucket ?: timeBucketForHour(now.hour)
        awaitCatalogReady()
        val inputs = loadInputs(now, zoneId)
        if (inputs.tracks.isEmpty()) return@withContext null
        val mix = ensureMix(descriptor, inputs, date, bucket, computeFingerprint())
            ?: return@withContext null
        val entries = mixDao.getMixTracks(mix.mixId)
        val trackIds = entries.mapNotNull { it.trackId }
        val tracks = libraryRepository.getLocalAudioTracksByIds(trackIds)
        if (tracks.isEmpty()) return@withContext null
        MixDetail(
            descriptor = descriptor,
            genreName = mix.genreName,
            date = date,
            bucket = bucket,
            tracks = tracks,
            artworkUri = entries.firstOrNull()?.artworkSourceUriSnapshot,
            generatedAtEpochMillis = mix.generatedAtEpochMillis,
        )
    }

    /**
     * Saves the mix as a permanent playlist: one tap, no name dialog. The
     * name is "<display title> - <date label>"; a counter is appended when a
     * playlist with that name already exists. Returns the new playlist id.
     */
    suspend fun saveMixAsPlaylist(
        descriptor: MixDescriptor,
        displayTitle: String,
        dateLabel: String,
    ): Long {
        val detail = getMixDetail(descriptor)
            ?: throw IllegalStateException("The mix has no tracks to save.")
        val baseName = "$displayTitle - $dateLabel"
        val name = uniquePlaylistName(baseName)
        val playlistId = userLibraryRepository.createPlaylist(name)
        detail.tracks.forEach { track ->
            userLibraryRepository.addTrackToPlaylist(playlistId, track)
        }
        return playlistId
    }

    private suspend fun uniquePlaylistName(baseName: String): String {
        var candidate = baseName
        var counter = 2
        while (true) {
            val normalized = candidate.trim().lowercase()
            val existing = playlistDao.searchPlaylists(normalized, 20).first()
            val clash = existing.any { playlist ->
                playlist.name.trim().equals(candidate, ignoreCase = true)
            }
            if (!clash) return candidate
            candidate = "$baseName ($counter)"
            counter++
        }
    }

    private suspend fun ensureMix(
        descriptor: MixDescriptor,
        inputs: MixEngine.Inputs,
        date: LocalDate,
        bucket: TimeBucket,
        fingerprint: String,
    ): MixEntity? {
        val stored = mixDao.getMixByKey(descriptor.key)
        if (stored != null &&
            stored.validDate == date.toString() &&
            stored.timeBucket == bucket.name &&
            stored.sourceFingerprint == fingerprint &&
            stored.trackCount > 0
        ) {
            return stored
        }

        val parsed = MixDescriptor.parse(descriptor.key)
        val previousTrackIds = previousMixTrackIds(descriptor, date, bucket)
        val trackIds = when (descriptor.type) {
            MixType.DAILY -> MixEngine.buildDaily(inputs, date, bucket, previousTrackIds)
            MixType.GENRE -> {
                val genre = inputs.genres.firstOrNull { genre ->
                    genre.identityKey == parsed?.id
                } ?: return null
                MixEngine.buildGenre(inputs, genre.genreId, date, bucket, previousTrackIds)
            }
        }
        if (trackIds.isEmpty()) return null

        val resolved = libraryRepository.getLocalAudioTracksByIds(trackIds)
        val byId = resolved.associateBy { it.id }
        // LocalAudioTrack.id is the MediaStore id, while the engine works
        // with Room track ids. Resolve through the entity's mediaStoreId,
        // which is exactly the key the track mapper used for the id.
        val entityByTrackId = inputs.tracks.associateBy { it.trackId }
        val entries = trackIds.mapIndexedNotNull { index, trackId ->
            val entity = entityByTrackId[trackId] ?: return@mapIndexedNotNull null
            val track = byId[entity.mediaStoreId ?: trackId] ?: return@mapIndexedNotNull null
            MixTrackEntity(
                mixId = 0L,
                trackId = trackId,
                sortOrder = index,
                titleSnapshot = track.title
                    ?: track.displayName?.substringBeforeLast('.')
                    ?: track.uri.lastPathSegment
                    ?: "",
                artistCreditSnapshot = track.artist,
                albumTitleSnapshot = track.album,
                artworkSourceUriSnapshot = track.uri.toString(),
            )
        }
        if (entries.isEmpty()) return null

        val genreName = if (descriptor.type == MixType.GENRE) {
            inputs.genres.firstOrNull { genre -> genre.identityKey == parsed?.id }?.name
        } else {
            null
        }
        val entity = MixEntity(
            mixKey = descriptor.key,
            mixType = descriptor.type.name,
            genreName = genreName,
            validDate = date.toString(),
            timeBucket = bucket.name,
            sourceFingerprint = fingerprint,
            generatedAtEpochMillis = System.currentTimeMillis(),
            trackCount = entries.size,
        )
        val mixId = mixDao.replaceMix(mix = entity, entries = entries)
        return entity.copy(mixId = mixId)
    }

    private suspend fun previousMixTrackIds(
        descriptor: MixDescriptor,
        date: LocalDate,
        bucket: TimeBucket,
    ): Set<Long> {
        val parsed = MixDescriptor.parse(descriptor.key) ?: return emptySet()
        val (previousDate, previousBucket) = when (bucket) {
            TimeBucket.MORNING -> date.minusDays(1) to TimeBucket.NIGHT
            TimeBucket.AFTERNOON -> date to TimeBucket.MORNING
            TimeBucket.EVENING -> date to TimeBucket.AFTERNOON
            TimeBucket.NIGHT -> date to TimeBucket.EVENING
        }
        val previousKey = when (parsed.type) {
            MixType.DAILY -> MixDescriptor.daily(previousDate, previousBucket).key
            MixType.GENRE -> MixDescriptor.genre(parsed.id, previousDate, previousBucket).key
        }
        val previous = mixDao.getMixByKey(previousKey) ?: return emptySet()
        return mixDao.getMixTracks(previous.mixId).mapNotNull { it.trackId }.toSet()
    }

    private suspend fun firstArtworkUri(mixId: Long): String? =
        mixDao.getMixTracks(mixId).firstOrNull()?.artworkSourceUriSnapshot

    private suspend fun computeFingerprint(): String {
        val liked = likedTrackDao.observeLikedTracks().first()
        val playlists = playlistDao.observePlaylists().first()
        val trackCount = trackDao.observeAvailableTrackCount().first()
        val maxTrackUpdatedAt = trackDao.getAvailableMaxUpdatedAt()
        val maxLikedAt = liked.maxOfOrNull { it.likedAtEpochMillis } ?: 0L
        val maxPlaylistUpdatedAt = playlists.maxOfOrNull { it.updatedAtEpochMillis } ?: 0L
        return "L${liked.size}:$maxLikedAt|" +
            "P${playlists.size}:$maxPlaylistUpdatedAt|" +
            "T$trackCount:$maxTrackUpdatedAt"
    }

    /**
     * Waits for the first MediaStore-to-Room catalog sync before reading.
     * Home loads its tracks from the in-memory MediaStore catalog, which is
     * ready immediately, while the mixes read Room, which the background
     * synchronizer fills a moment later. Without this wait the first load
     * after install sees an empty tracks table and the mix section stays
     * hidden until the next resume. A sync failure only falls through to
     * whatever the catalog has so far; it never fails the mix load.
     */
    private suspend fun awaitCatalogReady() {
        try {
            libraryRepository.ensureCatalogReady()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            // Fall through: loadInputs reads whatever is synced so far.
        }
    }

    private suspend fun loadInputs(
        now: LocalDateTime,
        zoneId: ZoneId,
    ): MixEngine.Inputs {
        val tracks = trackDao.getAllAvailableTracks()
        val trackIds = tracks.map { it.trackId }.toSet()
        val genres = genreDao.observeAll().first()
        val trackGenreRelations = catalogRelationDao.observeAllTrackGenreRelations().first()
        val trackArtistRelations = catalogRelationDao.observeAllTrackArtistRelations().first()
        val windowStart = now.minusDays(MixEngine.EVENT_WINDOW_DAYS)
            .atZone(zoneId).toInstant().toEpochMilli()
        val nowEpochMillis = now.atZone(zoneId).toInstant().toEpochMilli()
        val events = playbackTrackEventDao.getEventsBetween(windowStart, nowEpochMillis)
        val liked = likedTrackDao.observeLikedTracks().first()
        val playlists = playlistDao.observePlaylists().first()

        val trackGenres = HashMap<Long, MutableList<Long>>()
        trackGenreRelations
            .filter { it.trackId in trackIds }
            .sortedBy { it.genreOrder }
            .forEach { relation ->
                trackGenres.getOrPut(relation.trackId) { mutableListOf() } += relation.genreId
            }
        val trackArtists = HashMap<Long, MutableList<Long>>()
        trackArtistRelations
            .filter { it.trackId in trackIds }
            .sortedBy { it.creditOrder }
            .forEach { relation ->
                trackArtists.getOrPut(relation.trackId) { mutableListOf() } += relation.artistId
            }
        val playlistMembership = HashMap<Long, Int>()
        playlists.forEach { playlist ->
            playlistDao.getPlaylistTracks(playlist.playlistId).forEach { entry ->
                val trackId = entry.trackId ?: return@forEach
                if (trackId !in trackIds) return@forEach
                playlistMembership[trackId] = (playlistMembership[trackId] ?: 0) + 1
            }
        }

        return MixEngine.Inputs(
            tracks = tracks,
            genres = genres,
            trackGenres = trackGenres,
            trackArtists = trackArtists,
            events = events,
            likedAt = liked.mapNotNull { entry ->
                entry.trackId?.let { trackId -> trackId to entry.likedAtEpochMillis }
            }.toMap(),
            playlistMembership = playlistMembership,
            nowEpochMillis = nowEpochMillis,
            zoneId = zoneId,
        )
    }

    private suspend fun cleanupOldMixes(today: LocalDate) {
        mixDao.deleteMixesOlderThan(today.minusDays(7).toString())
    }
}
