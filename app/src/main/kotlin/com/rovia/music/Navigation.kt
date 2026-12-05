package com.rovia.music

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import com.rovia.music.data.repository.GenreDetailCatalog
import com.rovia.music.data.repository.ArtistDetailCatalog
import com.rovia.music.data.repository.LikedEntityType
import com.rovia.music.data.repository.UserLibraryRepository
import com.rovia.music.data.repository.toLikedEntityType
import com.rovia.music.feature.album.AlbumPage
import com.rovia.music.feature.artist.ArtistPage
import com.rovia.music.feature.genre.GenrePage
import com.rovia.music.feature.mix.MixPage
import com.rovia.music.feature.single.SinglePage
import com.rovia.music.feature.home.HomeRecentlyAddedScreen
import com.rovia.music.feature.home.HomeScreen
import com.rovia.music.feature.home.WrappedHomeCardData
import com.rovia.music.feature.history.HistoryActivityType
import com.rovia.music.feature.history.HistoryActivityUiModel
import com.rovia.music.feature.history.HistoryScreen
import com.rovia.music.feature.history.HistoryViewModel
import com.rovia.music.feature.home.HomeViewModel
import com.rovia.music.feature.home.HomeViewModelFactory
import com.rovia.music.feature.history.HistoryViewModelFactory
import com.rovia.music.feature.library.LibraryScreen
import com.rovia.music.feature.library.LibraryViewModel
import com.rovia.music.feature.library.LibraryViewModelFactory
import com.rovia.music.feature.likes.LikedScreen
import com.rovia.music.feature.playlist.PlaylistScreen
import com.rovia.music.feature.player.PlayerScreen
import com.rovia.music.feature.search.SearchScreen
import com.rovia.music.feature.settings.AboutScreen
import com.rovia.music.feature.settings.AudioScreen
import com.rovia.music.feature.settings.FolderFilterScreen
import com.rovia.music.feature.settings.SettingsScreen
import com.rovia.music.ui.components.MiniPlayer
import com.rovia.music.ui.components.rememberUserLibraryMenuState
import com.rovia.music.ui.components.TrackInfoSheetHost
import com.rovia.music.ui.components.rememberTrackInfoState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import com.rovia.music.data.mediastore.ArtistCreditParser
import com.rovia.music.data.mediastore.CatalogArtworkSelector
import com.rovia.music.data.mediastore.LocalAudioTrack
import com.rovia.music.data.mix.MixDescriptor
import com.rovia.music.data.mix.MixDetail
import com.rovia.music.data.mix.MixType
import com.rovia.music.feature.wrapped.WrappedAlbum
import com.rovia.music.feature.wrapped.WrappedArtist
import com.rovia.music.feature.wrapped.WrappedData
import com.rovia.music.feature.wrapped.WrappedScreen
import com.rovia.music.feature.wrapped.WrappedTrack
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import com.rovia.music.feature.wrapped.WrappedPeriod
import java.time.temporal.WeekFields
import java.util.Locale

@Serializable
private data object HomeDestination : NavKey

@Serializable
private data object HomeRecentlyAddedDestination : NavKey

@Serializable
private data object HistoryDestination : NavKey

@Serializable
private data class WrappedDestination(val period: WrappedPeriod) : NavKey

private fun wrappedPeriodRange(
    period: WrappedPeriod,
    today: LocalDate = LocalDate.now(),
): Pair<LocalDate, LocalDate> = when (period) {
    WrappedPeriod.TODAY -> today to today.plusDays(1)
    WrappedPeriod.WEEK -> {
        val weekStart = today.with(
            WeekFields.of(Locale.getDefault()).dayOfWeek(),
            1,
        )
        weekStart to weekStart.plusWeeks(1)
    }
    WrappedPeriod.MONTH -> {
        val monthStart = today.withDayOfMonth(1)
        monthStart to monthStart.plusMonths(1)
    }
    WrappedPeriod.YEAR -> {
        val yearStart = LocalDate.of(today.year, 1, 1)
        yearStart to yearStart.plusYears(1)
    }
}

@Serializable
private data object SearchDestination : NavKey

@Serializable
private data object LibraryDestination : NavKey

@Serializable
private data class ArtistDestination(
    val artistName: String,
    val owner: TopLevelSection = TopLevelSection.LIBRARY,
) : NavKey

@Serializable
private data class SingleDestination(
    val releaseKey: String,
    val owner: TopLevelSection = TopLevelSection.LIBRARY,
) : NavKey

@Serializable
private data class AlbumDestination(
    val releaseKey: String,
    val owner: TopLevelSection = TopLevelSection.LIBRARY,
) : NavKey

@Serializable
private data class PlaylistDestination(
    val playlistId: Long,
    val owner: TopLevelSection = TopLevelSection.LIBRARY,
) : NavKey

@Serializable
private data class LikedDestination(
    val owner: TopLevelSection = TopLevelSection.LIBRARY,
) : NavKey

@Serializable
private data class GenreDestination(
    val genreKey: String,
    val owner: TopLevelSection = TopLevelSection.LIBRARY,
) : NavKey

@Serializable
private data class MixDestination(
    val mixType: String,
    val mixKey: String,
    val owner: TopLevelSection = TopLevelSection.HOME,
) : NavKey

@Serializable
private data class ArtistGenreDestination(
    val artistName: String,
    val genreKey: String,
    val owner: TopLevelSection = TopLevelSection.LIBRARY,
) : NavKey

@Serializable
private enum class TopLevelSection {
    HOME,
    SEARCH,
    LIBRARY,
}

@Serializable
private data class SettingsDestination(val owner: TopLevelSection) : NavKey

@Serializable
private data class AudioDestination(val owner: TopLevelSection) : NavKey

@Serializable
private data class FolderFilterDestination(val owner: TopLevelSection) : NavKey

@Serializable
private data class AboutDestination(val owner: TopLevelSection) : NavKey

private val FloatingToolbarOverlayHeight = 80.dp

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun Navigation(appContainer: AppContainer) {
    val navigationState = rememberRoviaNavigationState()

    val pendingShortcutAction by appContainer.pendingShortcutAction
        .collectAsStateWithLifecycle()

    LaunchedEffect(pendingShortcutAction) {
        when (pendingShortcutAction) {
            ShortcutActions.PLAY_RECENT -> {
                val activities = appContainer.playbackHistoryRepository
                    .observeLatest(20)
                    .first()
                val track = activities.firstNotNullOfOrNull { activity ->
                    appContainer.playbackHistoryRepository
                        .getPlayableTrackForActivity(activity.activityKey)
                }
                if (track != null) {
                    appContainer.playbackController.mediaController.first { it != null }
                    appContainer.playbackController.playQueue(
                        tracks = listOf(track),
                        startIndex = 0,
                    )
                }
                appContainer.pendingShortcutAction.value = null
            }

            ShortcutActions.PLAY_SHUFFLE -> {
                val catalog = appContainer.mediaStoreAudioRepository.catalogState
                    .first { it.isLoaded || it.loadFailed }
                if (catalog.tracks.isNotEmpty()) {
                    appContainer.playbackController.mediaController.first { it != null }
                    appContainer.playbackController.playQueue(
                        tracks = catalog.tracks,
                        startIndex = 0,
                        shuffle = true,
                    )
                }
                appContainer.pendingShortcutAction.value = null
            }
        }
    }

    val motionScheme = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val eightDpInPixels = with(density) { 8.dp.toPx() }

    var showPlayerSheet by rememberSaveable {
        mutableStateOf(false)
    }

    val playerSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(
            SheetValue.Hidden,
            SheetValue.Expanded,
        ),
    )

    val sheetProgress by animateFloatAsState(
        targetValue = if (showPlayerSheet) 1f else 0f,
        animationSpec = tween(
            durationMillis = 350,
            easing = FastOutSlowInEasing,
        ),
        label = "player-sheet-progress",
    )

    val miniPlayerLiftPx = with(density) { 40.dp.toPx() }

    val navigationBarBottomInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()

    val predictiveBackTransition: (Int) -> ContentTransform = { swipeEdge ->
        val isRightEdge = swipeEdge == NavigationEvent.EDGE_RIGHT
        val transformOrigin = if (isRightEdge) {
            TransformOrigin(0f, 0.5f)
        } else {
            TransformOrigin(1f, 0.5f)
        }

        EnterTransition.None togetherWith (
            scaleOut(
                targetScale = 0.9f,
                transformOrigin = transformOrigin,
                animationSpec = tween(
                    durationMillis = 300,
                    easing = LinearEasing,
                ),
            ) +
                slideOutHorizontally(
                    targetOffsetX = { fullWidth ->
                        val offset = ((fullWidth * 0.05f) - eightDpInPixels)
                            .coerceAtLeast(0f)
                            .roundToInt()
                        if (isRightEdge) -offset else offset
                    },
                    animationSpec = tween(
                        durationMillis = 300,
                        easing = LinearEasing,
                    ),
                )
        )
    }

    val routeEntryProvider = entryProvider<NavKey> {
        entry<HomeDestination>(clazzContentKey = { key -> navigationContentKey(key) }) {
            val wrappedCards by produceState(
                initialValue = emptyList<WrappedHomeCardData>(),
            ) {
                val statistics = appContainer.playbackStatisticsRepository
                value = WrappedPeriod.entries.mapNotNull { period ->
                    val (start, end) = wrappedPeriodRange(period)
                    val eventCount = statistics.getPlaybackEventCount(
                        startDate = start,
                        endDateExclusive = end,
                    )
                    if (eventCount <= 0) {
                        null
                    } else {
                        val summary = statistics.getSummary(start, end)
                        WrappedHomeCardData(
                            period = period,
                            minutes = summary.totalListeningDurationMs / 60_000L,
                            topTrack = statistics.getTopTracks(
                                startDate = start,
                                endDateExclusive = end,
                                limit = 1,
                            ).firstOrNull()?.displayTitle,
                            topArtist = statistics.getTopArtists(
                                startDate = start,
                                endDateExclusive = end,
                                limit = 1,
                            ).firstOrNull()?.displayName,
                            topAlbum = statistics.getTopAlbums(
                                startDate = start,
                                endDateExclusive = end,
                                limit = 1,
                            ).firstOrNull()?.displayTitle,
                        )
                    }
                }
            }

            val homeViewModel: HomeViewModel = viewModel(
                factory = remember(
                    appContainer.mediaStoreAudioRepository,
                    appContainer.libraryRepository,
                    appContainer.mixRepository,
                ) {
                    HomeViewModelFactory(
                        audioRepository = appContainer.mediaStoreAudioRepository,
                        libraryRepository = appContainer.libraryRepository,
                        mixRepository = appContainer.mixRepository,
                    )
                },
            )

            NavigationDestinationSurface {
                HomeScreen(
                    homeViewModel = homeViewModel,
                    playbackController =
                        appContainer.playbackController,
                    onOpenRecentlyAdded = {
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = HomeRecentlyAddedDestination,
                        )
                    },
                    onOpenHistory = {
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = HistoryDestination,
                        )
                    },
                    onOpenSettings = {
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = SettingsDestination(TopLevelSection.HOME),
                        )
                    },
                    onOpenWrapped = { period ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = WrappedDestination(period),
                        )
                    },
                    onOpenMix = { descriptor ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = MixDestination(
                                mixType = descriptor.type.name,
                                mixKey = descriptor.key,
                            ),
                        )
                    },
                    onOpenSingle = { releaseKey ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = SingleDestination(
                                releaseKey = releaseKey,
                                owner = TopLevelSection.HOME,
                            ),
                        )
                    },
                    onOpenAlbum = { releaseKey ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = AlbumDestination(
                                releaseKey = releaseKey,
                                owner = TopLevelSection.HOME,
                            ),
                        )
                    },
                    wrappedCards = wrappedCards,
                )
            }
        }

        entry<WrappedDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val periodPhrase = when (destination.period) {
                WrappedPeriod.YEAR -> stringResource(
                    R.string.wrapped_period_in_year,
                    LocalDate.now().year,
                )
                WrappedPeriod.TODAY ->
                    stringResource(R.string.wrapped_period_phrase_today)
                WrappedPeriod.WEEK ->
                    stringResource(R.string.wrapped_period_phrase_week)
                WrappedPeriod.MONTH ->
                    stringResource(R.string.wrapped_period_phrase_month)
            }
            val recapPhrase = when (destination.period) {
                WrappedPeriod.YEAR -> LocalDate.now().year.toString()
                WrappedPeriod.TODAY ->
                    stringResource(R.string.wrapped_period_label_today)
                WrappedPeriod.WEEK ->
                    stringResource(R.string.wrapped_period_label_week)
                WrappedPeriod.MONTH ->
                    stringResource(R.string.wrapped_period_label_month)
            }
            val fileTag = when (destination.period) {
                WrappedPeriod.YEAR -> LocalDate.now().year.toString()
                WrappedPeriod.TODAY -> "today"
                WrappedPeriod.WEEK -> "week"
                WrappedPeriod.MONTH -> "month"
            }
            val wrappedData by produceState<WrappedData?>(
                initialValue = null,
            ) {
                val statistics = appContainer.playbackStatisticsRepository
                val (start, end) = wrappedPeriodRange(destination.period)
                val summary = statistics.getSummary(start, end)
                if (summary.eventCount == 0L) {
                    value = WrappedData(
                        period = destination.period,
                        periodPhrase = periodPhrase,
                        recapPhrase = recapPhrase,
                        fileTag = fileTag,
                        hasData = false,
                        totalMinutes = 0,
                        totalPlays = 0,
                        uniqueTracks = 0,
                        uniqueArtists = 0,
                        uniqueAlbums = 0,
                        topArtists = emptyList(),
                        topTracks = emptyList(),
                        topAlbums = emptyList(),
                    )
                } else {
                    val catalog = appContainer.libraryRepository
                        .observeCatalog()
                        .first()
                    val artistAggregates = statistics.getTopArtists(
                        startDate = start,
                        endDateExclusive = end,
                        limit = 5,
                    )
                    val artists = artistAggregates.map { aggregate ->
                        val detail = appContainer.libraryRepository
                            .observeArtistDetail(aggregate.displayName)
                            .first()
                        val artworkUri = CatalogArtworkSelector
                            .artistArtworkTrack(
                                artistName = aggregate.displayName,
                                releases = detail.releases,
                                ungroupedArtistTracks = detail.tracks.filter {
                                    it.album.isNullOrBlank()
                                },
                            )?.uri?.toString()
                        val genre = detail.tracks
                            .flatMap { it.genres }
                            .groupingBy { it }
                            .eachCount()
                            .maxByOrNull { it.value }
                            ?.key
                        WrappedArtist(
                            name = aggregate.displayName,
                            artworkUri = artworkUri,
                            genre = genre,
                            minutes =
                                aggregate.totalListenedDurationMs / 60_000,
                            plays = aggregate.qualifiedPlayCount,
                        )
                    }
                    val trackDao = appContainer.database.trackDao()
                    val tracks = statistics.getTopTracks(
                        startDate = start,
                        endDateExclusive = end,
                        limit = 5,
                    ).map { aggregate ->
                        val entity = aggregate.trackId?.let { trackId ->
                            trackDao.getById(trackId)
                        }
                        val track = entity?.mediaStoreId?.let { mediaStoreId ->
                            catalog.tracks.firstOrNull { candidate ->
                                candidate.id == mediaStoreId &&
                                    candidate.volumeName == entity.volumeName
                            }
                        }
                        WrappedTrack(
                            title = track?.title ?: aggregate.displayTitle,
                            artist = track?.artist,
                            artworkUri = track?.uri?.toString(),
                            minutes =
                                aggregate.totalListenedDurationMs / 60_000,
                            plays = aggregate.qualifiedPlayCount,
                        )
                    }
                    val albumDao = appContainer.database.albumDao()
                    val albums = statistics.getTopAlbums(
                        startDate = start,
                        endDateExclusive = end,
                        limit = 5,
                    ).map { aggregate ->
                        val entity = aggregate.albumId?.let { albumId ->
                            albumDao.getById(albumId)
                        }
                        val title = entity?.title ?: aggregate.displayTitle
                        val albumTracks = catalog.tracks.filter { candidate ->
                            candidate.album.equals(title, ignoreCase = true)
                        }
                        WrappedAlbum(
                            title = title,
                            artist = entity?.albumArtistCreditRaw,
                            artworkUri = CatalogArtworkSelector
                                .albumArtworkTrack(albumTracks)
                                ?.uri?.toString(),
                            minutes =
                                aggregate.totalListenedDurationMs / 60_000,
                            plays = aggregate.qualifiedPlayCount,
                        )
                    }
                    value = WrappedData(
                        period = destination.period,
                        periodPhrase = periodPhrase,
                        recapPhrase = recapPhrase,
                        fileTag = fileTag,
                        hasData = true,
                        totalMinutes =
                            summary.totalListeningDurationMs / 60_000,
                        totalPlays = summary.qualifiedPlayCount,
                        uniqueTracks = summary.uniqueTrackCount.toInt(),
                        uniqueArtists = statistics.getTopArtists(
                            startDate = start,
                            endDateExclusive = end,
                            limit = 1000,
                        ).size,
                        uniqueAlbums = statistics.getTopAlbums(
                            startDate = start,
                            endDateExclusive = end,
                            limit = 1000,
                        ).size,
                        topArtists = artists,
                        topTracks = tracks,
                        topAlbums = albums,
                    )
                }
            }

            NavigationDestinationSurface {
                WrappedScreen(
                    data = wrappedData,
                    onBack = {
                        navigationState.goBack(TopLevelSection.HOME)
                    },
                )
            }
        }

        entry<HomeRecentlyAddedDestination>(clazzContentKey = { key -> navigationContentKey(key) }) {
            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            NavigationDestinationSurface {
                HomeRecentlyAddedScreen(
                    userLibraryMenu = userLibraryMenu,
                    audioRepository =
                        appContainer.mediaStoreAudioRepository,
                    playbackController =
                        appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(TopLevelSection.HOME)
                    },
                )
            }
        }

        entry<HistoryDestination>(clazzContentKey = { key -> navigationContentKey(key) }) {
            val historyRepository = appContainer.playbackHistoryRepository
            val historyViewModel: HistoryViewModel = viewModel(
                factory = remember(historyRepository) {
                    HistoryViewModelFactory(historyRepository)
                },
            )
            val historyState by historyViewModel.state.collectAsStateWithLifecycle()
            val coroutineScope = rememberCoroutineScope()
            val trackInfoState = rememberTrackInfoState()

            val trackTypeLabel = stringResource(R.string.history_type_track)
            val artistTypeLabel = stringResource(R.string.history_type_artist)
            val albumTypeLabel = stringResource(R.string.history_type_album)
            val genreTypeLabel = stringResource(R.string.history_type_genre)
            val playlistTypeLabel = stringResource(R.string.history_type_playlist)
            val likesTypeLabel = stringResource(R.string.history_type_likes)
            val singleTypeLabel = stringResource(R.string.artist_release_type_single)
            val epTypeLabel = stringResource(R.string.artist_release_type_ep)

            val historyItems = remember(
                historyState.activities,
                historyState.dailyTrackPlayCounts,
                trackTypeLabel,
                artistTypeLabel,
                albumTypeLabel,
                genreTypeLabel,
                playlistTypeLabel,
                likesTypeLabel,
                singleTypeLabel,
                epTypeLabel,
            ) {
                historyState.activities.mapNotNull { activity ->
                    val type = HistoryActivityType.entries.firstOrNull {
                        it.name == activity.entityType
                    } ?: when (activity.entityType) {
                        "SINGLE", "EP" -> HistoryActivityType.ALBUM
                        else -> return@mapNotNull null
                    }
                    val typeLabel = when (activity.entityType) {
                        "SINGLE" -> singleTypeLabel
                        "EP" -> epTypeLabel
                        else -> when (type) {
                            HistoryActivityType.TRACK -> trackTypeLabel
                            HistoryActivityType.ARTIST -> artistTypeLabel
                            HistoryActivityType.ALBUM -> albumTypeLabel
                            HistoryActivityType.GENRE -> genreTypeLabel
                            HistoryActivityType.PLAYLIST -> playlistTypeLabel
                            HistoryActivityType.LIKES -> likesTypeLabel
                        }
                    }
                    HistoryActivityUiModel(
                        activityId = activity.activityId,
                        activityKey = activity.activityKey,
                        entityKey = activity.entityKey,
                        type = type,
                        title = activity.titleSnapshot.ifBlank { typeLabel },
                        subtitle = activity.subtitleSnapshot,
                        typeLabel = typeLabel,
                        timestampEpochMillis = activity.timestampEpochMillis,
                        timeZoneIdAtEvent = activity.timeZoneIdAtEvent,
                        artworkUri = activity.artworkSourceUriSnapshot,
                        trackId = activity.triggerTrackId,
                        playCount = historyState.dailyTrackPlayCounts[activity.activityKey] ?: 1L,
                        entityTypeName = activity.entityType,
                    )
                }
            }

            val mediaController by appContainer.playbackController.mediaController
                .collectAsStateWithLifecycle()
            var currentMediaId by remember(mediaController) {
                mutableStateOf(mediaController?.currentMediaItem?.mediaId)
            }

            DisposableEffect(mediaController) {
                val controller = mediaController
                if (controller == null) {
                    currentMediaId = null
                    onDispose {}
                } else {
                    val listener = object : Player.Listener {
                        override fun onEvents(
                            player: Player,
                            events: Player.Events,
                        ) {
                            currentMediaId = player.currentMediaItem?.mediaId
                        }
                    }
                    controller.addListener(listener)
                    currentMediaId = controller.currentMediaItem?.mediaId
                    onDispose { controller.removeListener(listener) }
                }
            }

            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            NavigationDestinationSurface {
                HistoryScreen(
                    userLibraryMenu = userLibraryMenu,
                    items = historyItems,
                    title = stringResource(R.string.history_title),
                    emptyMessage = stringResource(R.string.history_empty),
                    errorMessage = stringResource(R.string.history_load_error),
                    retryLabel = stringResource(R.string.library_retry),
                    backContentDescription = stringResource(R.string.player_back),
                    isLoading = historyState.isLoading,
                    loadFailed = historyState.loadFailed,
                    canLoadMore = historyState.canLoadMore,
                    isLoadingMore = historyState.isLoadingMore,
                    miniPlayerVisible = currentMediaId != null,
                    onBack = {
                        navigationState.goBack(TopLevelSection.HOME)
                    },
                    onRetry = historyViewModel::retry,
                    onLoadMore = historyViewModel::loadMore,
                    onActivityClick = { item ->
                        when (item.entityTypeName) {
                            "SINGLE", "EP" -> {
                                navigationState.navigateWithin(
                                    owner = TopLevelSection.HOME,
                                    destination = SingleDestination(
                                        releaseKey = item.entityKey,
                                        owner = TopLevelSection.HOME,
                                    ),
                                )
                            }

                            else -> when (item.type) {
                                HistoryActivityType.TRACK -> {
                                    coroutineScope.launch {
                                        val track = historyRepository.getPlayableTrackForActivity(
                                            item.activityKey,
                                        )
                                        if (track != null) {
                                            appContainer.playbackController.playQueue(
                                                tracks = listOf(track),
                                                startIndex = 0,
                                            )
                                        }
                                    }
                                }

                                HistoryActivityType.ARTIST -> {
                                    navigationState.navigateWithin(
                                        owner = TopLevelSection.HOME,
                                        destination = ArtistDestination(
                                            artistName = item.entityKey,
                                            owner = TopLevelSection.HOME,
                                        ),
                                    )
                                }

                                HistoryActivityType.ALBUM -> {
                                    navigationState.navigateWithin(
                                        owner = TopLevelSection.HOME,
                                        destination = AlbumDestination(
                                            releaseKey = item.entityKey,
                                            owner = TopLevelSection.HOME,
                                        ),
                                    )
                                }

                                HistoryActivityType.GENRE -> {
                                    navigationState.navigateWithin(
                                        owner = TopLevelSection.HOME,
                                        destination = GenreDestination(
                                            genreKey = item.entityKey,
                                            owner = TopLevelSection.HOME,
                                        ),
                                    )
                                }

                                HistoryActivityType.PLAYLIST,
                                HistoryActivityType.LIKES -> Unit
                            }
                        }
                    },
                    onTrackInfoClick = { item ->
                        coroutineScope.launch {
                            val audioRepository = appContainer.mediaStoreAudioRepository
                            val catalogTrack = audioRepository.catalogState.value.tracks
                                .firstOrNull { track ->
                                    track.uri.toString() == item.artworkUri
                                }

                            val trackForInfo = catalogTrack ?: run {
                                val sourceTrack = historyRepository.getPlayableTrackForActivity(
                                    item.activityKey,
                                ) ?: return@launch
                                audioRepository.loadTrackMetadata(sourceTrack)
                            }

                            trackInfoState.show(trackForInfo)
                        }
                    },
                )
                TrackInfoSheetHost(trackInfoState, onStopPlayback = appContainer.playbackController::stopPlayback)
            }
        }

        entry<SearchDestination>(clazzContentKey = { key -> navigationContentKey(key) }) {
            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            NavigationDestinationSurface {
                SearchScreen(
                    userLibraryMenu = userLibraryMenu,
                    audioRepository =
                        appContainer.mediaStoreAudioRepository,
                    databaseSearchRepository =
                        appContainer.databaseSearchRepository,
                    playbackController =
                        appContainer.playbackController,
                    onOpenSettings = {
                        navigationState.navigateWithin(
                            owner = TopLevelSection.SEARCH,
                            destination = SettingsDestination(TopLevelSection.SEARCH),
                        )
                    },
                    onOpenArtist = { artistName ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.SEARCH,
                            destination = ArtistDestination(
                                artistName = artistName,
                                owner = TopLevelSection.SEARCH,
                            ),
                        )
                    },
                    onOpenAlbum = { releaseKey ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.SEARCH,
                            destination = AlbumDestination(
                                releaseKey = releaseKey,
                                owner = TopLevelSection.SEARCH,
                            ),
                        )
                    },
                    onOpenGenre = { genreKey ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.SEARCH,
                            destination = GenreDestination(
                                genreKey = genreKey,
                                owner = TopLevelSection.SEARCH,
                            ),
                        )
                    },
                    onOpenPlaylist = { playlistId ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.SEARCH,
                            destination = PlaylistDestination(
                                playlistId = playlistId,
                                owner = TopLevelSection.SEARCH,
                            ),
                        )
                    },
                )
            }
        }

        entry<LibraryDestination>(clazzContentKey = { key -> navigationContentKey(key) }) {
            val libraryRepository = appContainer.libraryRepository
            val userLibraryRepository = appContainer.userLibraryRepository
            val libraryViewModel: LibraryViewModel = viewModel(
                factory = remember(libraryRepository, userLibraryRepository) {
                    LibraryViewModelFactory(
                        libraryRepository = libraryRepository,
                        userLibraryRepository = userLibraryRepository,
                    )
                },
            )

            NavigationDestinationSurface {
                LibraryScreen(
                    libraryViewModel = libraryViewModel,
                    playbackController =
                        appContainer.playbackController,
                    onOpenArtist = { artistName ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = ArtistDestination(artistName),
                        )
                    },
                    onOpenAlbum = { releaseKey ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = AlbumDestination(releaseKey),
                        )
                    },
                    onOpenSingle = { releaseKey ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = SingleDestination(releaseKey),
                        )
                    },
                    onOpenGenre = { genreKey ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = GenreDestination(genreKey),
                        )
                    },
                    onOpenPlaylist = { playlistId ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = PlaylistDestination(playlistId),
                        )
                    },
                    onOpenLiked = {
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = LikedDestination(),
                        )
                    },
                    onOpenSettings = {
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = SettingsDestination(TopLevelSection.LIBRARY),
                        )
                    },
                )
            }
        }

        entry<PlaylistDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val userLibraryRepository = appContainer.userLibraryRepository
            val playlistDetailFlow = remember(userLibraryRepository, destination.playlistId) {
                userLibraryRepository.observePlaylistDetail(destination.playlistId)
            }
            val playlistDetail by playlistDetailFlow.collectAsStateWithLifecycle(
                initialValue = null,
            )
            val playlistsFlow = remember(userLibraryRepository) {
                userLibraryRepository.observePlaylists()
            }
            val playlists by playlistsFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val likedKeysFlow = remember(userLibraryRepository) {
                userLibraryRepository.observeLikedTrackKeys()
            }
            val likedKeys by likedKeysFlow.collectAsStateWithLifecycle(
                initialValue = emptySet(),
            )
            val playlistScope = rememberCoroutineScope()

            NavigationDestinationSurface {
                PlaylistScreen(
                    detail = playlistDetail,
                    playlists = playlists,
                    likedTrackKeys = likedKeys,
                    playbackController = appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                    onRemoveTrack = { entryId ->
                        playlistScope.launch {
                            userLibraryRepository.removePlaylistTrack(entryId)
                        }
                    },
                    onRenamePlaylist = { name ->
                        playlistScope.launch {
                            userLibraryRepository.renamePlaylist(destination.playlistId, name)
                        }
                    },
                    onDeletePlaylist = {
                        playlistScope.launch {
                            userLibraryRepository.deletePlaylist(destination.playlistId)
                        }
                        navigationState.goBack(destination.owner)
                    },
                    onToggleLike = { track ->
                        playlistScope.launch {
                            userLibraryRepository.toggleLike(track)
                        }
                    },
                    onAddToPlaylist = { targetPlaylistId, track ->
                        playlistScope.launch {
                            userLibraryRepository.addTrackToPlaylist(targetPlaylistId, track)
                        }
                    },
                    onCreatePlaylistAndAdd = { name, track ->
                        playlistScope.launch {
                            val newPlaylistId = userLibraryRepository.createPlaylist(name)
                            userLibraryRepository.addTrackToPlaylist(newPlaylistId, track)
                        }
                    },
                )
            }
        }

        entry<LikedDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val userLibraryRepository = appContainer.userLibraryRepository
            val likedTracksFlow = remember(userLibraryRepository) {
                userLibraryRepository.observeLikedTracks()
            }
            val likedTracks by likedTracksFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val playlistsFlow = remember(userLibraryRepository) {
                userLibraryRepository.observePlaylists()
            }
            val playlists by playlistsFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val likedScope = rememberCoroutineScope()

            NavigationDestinationSurface {
                LikedScreen(
                    tracks = likedTracks,
                    playbackController = appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                    onToggleLike = { track ->
                        likedScope.launch {
                            userLibraryRepository.toggleLike(track)
                        }
                    },
                    playlists = playlists,
                    onAddToPlaylist = { playlistId, track ->
                        likedScope.launch {
                            userLibraryRepository.addTrackToPlaylist(playlistId, track)
                        }
                    },
                    onCreatePlaylist = { name, track ->
                        likedScope.launch {
                            val playlistId = userLibraryRepository.createPlaylist(name)
                            userLibraryRepository.addTrackToPlaylist(playlistId, track)
                        }
                    },
                )
            }
        }

        entry<ArtistDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val libraryRepository = appContainer.libraryRepository
            val artistDetailFlow = remember(libraryRepository, destination.artistName) {
                libraryRepository.observeArtistDetail(destination.artistName)
            }
            val artistDetail by artistDetailFlow.collectAsStateWithLifecycle(
                initialValue = ArtistDetailCatalog(),
            )
            val userLibraryRepository = appContainer.userLibraryRepository
            val likedEntitiesFlow = remember(userLibraryRepository) {
                userLibraryRepository.observeLikedEntities()
            }
            val likedEntities by likedEntitiesFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val scope = rememberCoroutineScope()
            val topTracks by produceState(
                initialValue = emptyList<LocalAudioTrack>(),
                destination.artistName,
                artistDetail.tracks,
            ) {
                val identityKey = "artist:" +
                    ArtistCreditParser.normalizeIdentity(destination.artistName)
                val aggregates = appContainer.playbackStatisticsRepository
                    .getTopTracksForArtist(identityKey, limit = 8)
                    .filter { aggregate -> aggregate.qualifiedPlayCount > 0 }
                value = aggregates.mapNotNull { aggregate ->
                    val roomTrackId = aggregate.trackId
                        ?: return@mapNotNull null
                    val entity = appContainer.database.trackDao()
                        .getById(roomTrackId)
                        ?: return@mapNotNull null
                    val mediaStoreId = entity.mediaStoreId
                        ?: return@mapNotNull null
                    artistDetail.tracks.firstOrNull { track ->
                        track.id == mediaStoreId &&
                            track.volumeName == entity.volumeName
                    }
                }.take(5)
            }

            NavigationDestinationSurface {
                ArtistPage(
                    artistName = destination.artistName,
                    tracks = artistDetail.tracks,
                    releases = artistDetail.releases,
                    topTracks = topTracks,
                    onLoadReleaseMetadata =
                        appContainer.mediaStoreAudioRepository::loadReleaseMetadata,
                    playbackController = appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                    onOpenSingle = { releaseKey ->
                        navigationState.navigateWithin(
                            owner = destination.owner,
                            destination = SingleDestination(
                                releaseKey = releaseKey,
                                owner = destination.owner,
                            ),
                        )
                    },
                    onOpenAlbum = { releaseKey ->
                        navigationState.navigateWithin(
                            owner = destination.owner,
                            destination = AlbumDestination(
                                releaseKey = releaseKey,
                                owner = destination.owner,
                            ),
                        )
                    },
                    onOpenGenre = { genreKey ->
                        navigationState.navigateWithin(
                            owner = destination.owner,
                            destination = ArtistGenreDestination(
                                artistName = destination.artistName,
                                genreKey = genreKey,
                                owner = destination.owner,
                            ),
                        )
                    },
                    songsAndEpsTitleRes = R.string.artist_songs_and_eps,
                    entityLiked = UserLibraryRepository.isEntityLiked(
                        entities = likedEntities,
                        type = LikedEntityType.ARTIST,
                        key = destination.artistName,
                    ),
                    onToggleEntityLike = {
                        val artworkUri = CatalogArtworkSelector.artistArtworkTrack(
                            artistName = destination.artistName,
                            releases = artistDetail.releases,
                            ungroupedArtistTracks = artistDetail.tracks.filter { track ->
                                track.album.isNullOrBlank()
                            }
                        )?.uri?.toString()
                        scope.launch {
                            userLibraryRepository.toggleLikedEntity(
                                type = LikedEntityType.ARTIST,
                                key = destination.artistName,
                                title = destination.artistName,
                                subtitle = null,
                                artworkUri = artworkUri,
                            )
                        }
                    },
                )
            }
        }

        entry<SingleDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val libraryRepository = appContainer.libraryRepository
            val releaseFlow = remember(libraryRepository, destination.releaseKey) {
                libraryRepository.observeRelease(destination.releaseKey)
            }
            val release by releaseFlow.collectAsStateWithLifecycle(initialValue = null)

            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            val likedEntitiesFlow = remember(appContainer.userLibraryRepository) {
                appContainer.userLibraryRepository.observeLikedEntities()
            }
            val likedEntities by likedEntitiesFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val scope = rememberCoroutineScope()

            NavigationDestinationSurface {
                SinglePage(
                    userLibraryMenu = userLibraryMenu,
                    entityLiked = release?.let { current ->
                        UserLibraryRepository.isEntityLiked(
                            entities = likedEntities,
                            type = current.type.toLikedEntityType(),
                            key = current.key,
                        )
                    } ?: false,
                    onToggleEntityLike = {
                        release?.let { current ->
                            scope.launch {
                                appContainer.userLibraryRepository.toggleLikedEntity(
                                    type = current.type.toLikedEntityType(),
                                    key = current.key,
                                    title = current.title,
                                    subtitle = current.albumArtist
                                        ?: current.artists.joinToString(", "),
                                    artworkUri = current.artworkUri,
                                )
                            }
                        }
                    },
                    releaseKey = destination.releaseKey,
                    releaseData = release,
                    onLoadReleaseMetadata =
                        appContainer.mediaStoreAudioRepository::loadReleaseMetadata,
                    playbackController = appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                )
            }
        }

        entry<AlbumDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val libraryRepository = appContainer.libraryRepository
            val releaseFlow = remember(libraryRepository, destination.releaseKey) {
                libraryRepository.observeRelease(destination.releaseKey)
            }
            val release by releaseFlow.collectAsStateWithLifecycle(initialValue = null)

            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            val likedEntitiesFlow = remember(appContainer.userLibraryRepository) {
                appContainer.userLibraryRepository.observeLikedEntities()
            }
            val likedEntities by likedEntitiesFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val scope = rememberCoroutineScope()

            NavigationDestinationSurface {
                AlbumPage(
                    userLibraryMenu = userLibraryMenu,
                    entityLiked = release?.let { current ->
                        UserLibraryRepository.isEntityLiked(
                            entities = likedEntities,
                            type = current.type.toLikedEntityType(),
                            key = current.key,
                        )
                    } ?: false,
                    onToggleEntityLike = {
                        release?.let { current ->
                            scope.launch {
                                appContainer.userLibraryRepository.toggleLikedEntity(
                                    type = current.type.toLikedEntityType(),
                                    key = current.key,
                                    title = current.title,
                                    subtitle = current.albumArtist
                                        ?: current.artists.joinToString(", "),
                                    artworkUri = current.artworkUri,
                                )
                            }
                        }
                    },
                    releaseKey = destination.releaseKey,
                    release = release,
                    onLoadReleaseMetadata =
                        appContainer.mediaStoreAudioRepository::loadReleaseMetadata,
                    playbackController = appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                )
            }
        }

        entry<GenreDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val libraryRepository = appContainer.libraryRepository
            val genreDetailFlow = remember(libraryRepository, destination.genreKey) {
                libraryRepository.observeGenreDetail(destination.genreKey)
            }
            val genreDetail by genreDetailFlow.collectAsStateWithLifecycle(
                initialValue = GenreDetailCatalog(),
            )

            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            val likedEntitiesFlow = remember(appContainer.userLibraryRepository) {
                appContainer.userLibraryRepository.observeLikedEntities()
            }
            val likedEntities by likedEntitiesFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val scope = rememberCoroutineScope()
            val genreLikeKey = "genre:" + ArtistCreditParser.normalizeIdentity(
                destination.genreKey.removePrefix("genre:")
            )

            NavigationDestinationSurface {
                GenrePage(
                    userLibraryMenu = userLibraryMenu,
                    entityLiked = UserLibraryRepository.isEntityLiked(
                        entities = likedEntities,
                        type = LikedEntityType.GENRE,
                        key = genreLikeKey,
                    ),
                    onToggleEntityLike = {
                        scope.launch {
                            appContainer.userLibraryRepository.toggleLikedEntity(
                                type = LikedEntityType.GENRE,
                                key = genreLikeKey,
                                title = genreDetail.title.ifBlank { destination.genreKey },
                                subtitle = null,
                                artworkUri = CatalogArtworkSelector.latestReleaseTrack(
                                    genreDetail.tracks
                                )?.uri?.toString(),
                            )
                        }
                    },
                    genreKey = destination.genreKey,
                    genreData = genreDetail,
                    playbackController = appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                )
            }
        }

        entry<ArtistGenreDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val libraryRepository = appContainer.libraryRepository
            val genreDetailFlow = remember(
                libraryRepository,
                destination.genreKey,
                destination.artistName,
            ) {
                libraryRepository.observeGenreDetail(
                    genreKey = destination.genreKey,
                    artistName = destination.artistName,
                )
            }
            val genreDetail by genreDetailFlow.collectAsStateWithLifecycle(
                initialValue = GenreDetailCatalog(),
            )

            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            val likedEntitiesFlow = remember(appContainer.userLibraryRepository) {
                appContainer.userLibraryRepository.observeLikedEntities()
            }
            val likedEntities by likedEntitiesFlow.collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val scope = rememberCoroutineScope()
            val genreLikeKey = "genre:" + ArtistCreditParser.normalizeIdentity(
                destination.genreKey.removePrefix("genre:")
            )

            NavigationDestinationSurface {
                GenrePage(
                    userLibraryMenu = userLibraryMenu,
                    entityLiked = UserLibraryRepository.isEntityLiked(
                        entities = likedEntities,
                        type = LikedEntityType.GENRE,
                        key = genreLikeKey,
                    ),
                    onToggleEntityLike = {
                        scope.launch {
                            appContainer.userLibraryRepository.toggleLikedEntity(
                                type = LikedEntityType.GENRE,
                                key = genreLikeKey,
                                title = genreDetail.title.ifBlank { destination.genreKey },
                                subtitle = destination.artistName,
                                artworkUri = CatalogArtworkSelector.latestReleaseTrack(
                                    genreDetail.tracks
                                )?.uri?.toString(),
                            )
                        }
                    },
                    genreKey = destination.genreKey,
                    artistName = destination.artistName,
                    genreData = genreDetail,
                    playbackController = appContainer.playbackController,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                )
            }
        }

        entry<MixDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            val mixDescriptor = MixDescriptor(
                type = MixType.valueOf(destination.mixType),
                key = destination.mixKey,
            )
            var mixDetail by remember {
                mutableStateOf<MixDetail?>(null)
            }
            var mixLoaded by remember {
                mutableStateOf(false)
            }
            LaunchedEffect(mixDescriptor) {
                mixDetail = appContainer.mixRepository.getMixDetail(mixDescriptor)
                mixLoaded = true
            }

            val userLibraryMenu = rememberUserLibraryMenuState(appContainer.userLibraryRepository)

            NavigationDestinationSurface {
                MixPage(
                    mixDetail = mixDetail,
                    isLoading = !mixLoaded,
                    playbackController = appContainer.playbackController,
                    mixRepository = appContainer.mixRepository,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                    onOpenPlaylist = { playlistId ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.HOME,
                            destination = PlaylistDestination(
                                playlistId = playlistId,
                                owner = TopLevelSection.HOME,
                            ),
                        )
                    },
                    userLibraryMenu = userLibraryMenu,
                )
            }
        }

        entry<SettingsDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            NavigationDestinationSurface {
                SettingsScreen(
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                    onAudioClick = {
                        navigationState.navigateWithin(
                            owner = destination.owner,
                            destination = AudioDestination(destination.owner),
                        )
                    },
                    onFolderFilterClick = {
                        navigationState.navigateWithin(
                            owner = destination.owner,
                            destination = FolderFilterDestination(destination.owner),
                        )
                    },
                    onAboutClick = {
                        navigationState.navigateWithin(
                            owner = destination.owner,
                            destination = AboutDestination(destination.owner),
                        )
                    },
                )
            }
        }

        entry<AudioDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            NavigationDestinationSurface {
                AudioScreen(
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                )
            }
        }

        entry<FolderFilterDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            NavigationDestinationSurface {
                FolderFilterScreen(
                    folderFilterRepository =
                        appContainer.folderFilterRepository,
                    folderScannerRepository =
                        appContainer.mediaStoreFolderRepository,
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                )
            }
        }

        entry<AboutDestination>(clazzContentKey = { key -> navigationContentKey(key) }) { destination ->
            NavigationDestinationSurface {
                AboutScreen(
                    onBack = {
                        navigationState.goBack(destination.owner)
                    },
                )
            }
        }

    }
    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        NavDisplay(
            entries = navigationState.toDecoratedEntries(routeEntryProvider),
            onBack = {
                navigationState.goBack()
            },
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val initialContentKey = initialState.entries.lastOrNull()?.contentKey
                val targetContentKey = targetState.entries.lastOrNull()?.contentKey
                val topLevelDirection = if (
                    isTopLevelDestination(initialContentKey) &&
                    isTopLevelDestination(targetContentKey)
                ) {
                    val initialSection = destinationSection(initialContentKey)
                    val targetSection = destinationSection(targetContentKey)

                    if (initialSection != null && targetSection != null) {
                        targetSection.ordinal > initialSection.ordinal
                    } else {
                        null
                    }
                } else {
                    null
                }
                val enterFromRight = topLevelDirection ?: true

                slideInHorizontally(
                    initialOffsetX = { fullWidth ->
                        if (enterFromRight) fullWidth else -fullWidth
                    },
                    animationSpec = motionScheme.defaultSpatialSpec(),
                ) togetherWith slideOutHorizontally(
                    targetOffsetX = { fullWidth ->
                        if (enterFromRight) -fullWidth else fullWidth
                    },
                    animationSpec = motionScheme.defaultSpatialSpec(),
                )
            },
            popTransitionSpec = {
                val initialContentKey = initialState.entries.lastOrNull()?.contentKey
                val targetContentKey = targetState.entries.lastOrNull()?.contentKey
                val topLevelDirection = if (
                    isTopLevelDestination(initialContentKey) &&
                    isTopLevelDestination(targetContentKey)
                ) {
                    val initialSection = destinationSection(initialContentKey)
                    val targetSection = destinationSection(targetContentKey)

                    if (initialSection != null && targetSection != null) {
                        targetSection.ordinal > initialSection.ordinal
                    } else {
                        null
                    }
                } else {
                    null
                }
                val enterFromRight = topLevelDirection ?: false

                slideInHorizontally(
                    initialOffsetX = { fullWidth ->
                        if (enterFromRight) fullWidth else -fullWidth
                    },
                    animationSpec = motionScheme.defaultSpatialSpec(),
                ) togetherWith slideOutHorizontally(
                    targetOffsetX = { fullWidth ->
                        if (enterFromRight) -fullWidth else fullWidth
                    },
                    animationSpec = motionScheme.defaultSpatialSpec(),
                )
            },
            predictivePopTransitionSpec = { swipeEdge ->
                predictiveBackTransition(swipeEdge)
            },
        )

        if (!navigationState.isWrappedActive) {
            HorizontalFloatingToolbar(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp),
            expanded = true,
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            content = {
                val shouldHideLabels = LocalDensity.current.fontScale > 1.25f

                FloatingNavigationItem(
                    selected = navigationState.isTopLevelSectionSelected(TopLevelSection.HOME),
                    iconRes = R.drawable.ic_home,
                    labelRes = R.string.navigation_home,
                    shouldHideLabel = shouldHideLabels,
                    onClick = {
                        navigationState.selectTopLevel(TopLevelSection.HOME)
                    },
                )

                Spacer(Modifier.width(8.dp))

                FloatingNavigationItem(
                    selected = navigationState.isTopLevelSectionSelected(TopLevelSection.SEARCH),
                    iconRes = R.drawable.ic_search,
                    labelRes = R.string.navigation_search,
                    shouldHideLabel = shouldHideLabels,
                    onClick = {
                        navigationState.selectTopLevel(TopLevelSection.SEARCH)
                    },
                )

                Spacer(Modifier.width(8.dp))

                FloatingNavigationItem(
                    selected = navigationState.isTopLevelSectionSelected(TopLevelSection.LIBRARY),
                    iconRes = R.drawable.ic_library,
                    labelRes = R.string.navigation_library,
                    shouldHideLabel = shouldHideLabels,
                    onClick = {
                        navigationState.selectTopLevel(TopLevelSection.LIBRARY)
                    },
                )
            },
        )

        }

        if (sheetProgress < 1f && !navigationState.isSettingsFlowActive &&
            !navigationState.isWrappedActive
        ) {
            MiniPlayer(
                playbackController = appContainer.playbackController,
                onOpenPlayer = {
                    showPlayerSheet = true
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        bottom = FloatingToolbarOverlayHeight +
                            navigationBarBottomInset,
                    )
                    .graphicsLayer {
                        alpha = 1f - sheetProgress
                        translationY = -sheetProgress * miniPlayerLiftPx
                        val scale = 1f + sheetProgress * 0.06f
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }

        val userLibraryRepository = appContainer.userLibraryRepository
        val playerLikedKeysFlow = remember(userLibraryRepository) {
            userLibraryRepository.observeLikedTrackKeys()
        }
        val playerLikedKeys by playerLikedKeysFlow.collectAsStateWithLifecycle(
            initialValue = emptySet(),
        )
        val playerPlaylistsFlow = remember(userLibraryRepository) {
            userLibraryRepository.observePlaylists()
        }
        val playerPlaylists by playerPlaylistsFlow.collectAsStateWithLifecycle(
            initialValue = emptyList(),
        )
        val playerScope = rememberCoroutineScope()

        if (showPlayerSheet) {
            ModalBottomSheet(
                onDismissRequest = {
                    showPlayerSheet = false
                },
                modifier = Modifier.fillMaxSize(),
                sheetState = playerSheetState,
                sheetMaxWidth = Dp.Unspecified,
                dragHandle = null,
                contentWindowInsets = {
                    WindowInsets(0, 0, 0, 0)
                },
            ) {
                PlayerScreen(
                    playbackController = appContainer.playbackController,
                    audioRepository = appContainer.mediaStoreAudioRepository,
                    playlists = playerPlaylists,
                    likedTrackKeys = playerLikedKeys,
                    onToggleLike = { track ->
                        playerScope.launch {
                            userLibraryRepository.toggleLike(track)
                        }
                    },
                    onAddToPlaylist = { playlistId, track ->
                        playerScope.launch {
                            userLibraryRepository.addTrackToPlaylist(playlistId, track)
                        }
                    },
                    onCreatePlaylist = { name, track ->
                        playerScope.launch {
                            val playlistId = userLibraryRepository.createPlaylist(name)
                            userLibraryRepository.addTrackToPlaylist(playlistId, track)
                        }
                    },
                    onOpenArtist = { artistName ->
                        navigationState.navigateWithin(
                            owner = TopLevelSection.LIBRARY,
                            destination = ArtistDestination(artistName),
                        )
                        navigationState.selectTopLevel(TopLevelSection.LIBRARY)
                        showPlayerSheet = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingNavigationItem(
    selected: Boolean,
    iconRes: Int,
    labelRes: Int,
    shouldHideLabel: Boolean,
    onClick: () -> Unit,
) {
    val labelWidth by animateDpAsState(
        targetValue = if (selected && !shouldHideLabel) 80.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "floatingNavigationLabelWidth",
    )
    val hapticFeedback = LocalHapticFeedback.current
    val colorScheme = MaterialTheme.colorScheme

    IconButton(
        onClick = {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
            onClick()
        },
        modifier = Modifier
            .width(48.dp + labelWidth)
            .height(48.dp)
            .semantics { this.selected = selected },
        colors = if (selected) {
            IconButtonDefaults.filledIconButtonColors(
                contentColor = colorScheme.onPrimaryContainer,
                containerColor = colorScheme.primaryContainer,
            )
        } else {
            IconButtonDefaults.iconButtonColors(
                contentColor = colorScheme.onSurfaceVariant,
            )
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = stringResource(labelRes),
                modifier = Modifier.size(24.dp),
            )

            if (selected && !shouldHideLabel) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 80.dp),
                )
            }
        }
    }
}

@Composable
private fun NavigationDestinationSurface(
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        content()
    }
}

private fun navigationContentKey(key: NavKey): String =
    when (key) {
        HomeDestination -> "home"
        HomeRecentlyAddedDestination -> "home:recently-added"
        HistoryDestination -> "home:history"
        SearchDestination -> "search"
        LibraryDestination -> "library"
        is ArtistDestination -> "${key.owner.contentKeyPrefix()}:artist:${key.artistName}"
        is SingleDestination -> "${key.owner.contentKeyPrefix()}:single:${key.releaseKey}"
        is AlbumDestination -> "${key.owner.contentKeyPrefix()}:album:${key.releaseKey}"
        is GenreDestination -> "${key.owner.contentKeyPrefix()}:genre:${key.genreKey}"
        is ArtistGenreDestination ->
            "${key.owner.contentKeyPrefix()}:artist-genre:${key.artistName}:${key.genreKey}"
        is SettingsDestination -> "${key.owner.contentKeyPrefix()}:settings"
        is AudioDestination -> "${key.owner.contentKeyPrefix()}:audio"
        is FolderFilterDestination -> "${key.owner.contentKeyPrefix()}:folder-filter"
        is AboutDestination -> "${key.owner.contentKeyPrefix()}:about"
        else -> "unknown:${key::class.qualifiedName}:${key}"
    }

private fun TopLevelSection.contentKeyPrefix(): String =
    when (this) {
        TopLevelSection.HOME -> "home"
        TopLevelSection.SEARCH -> "search"
        TopLevelSection.LIBRARY -> "library"
    }

private fun NavKey?.isSettingsFlowDestination(): Boolean =
    when (this) {
        is SettingsDestination,
        is AudioDestination,
        is FolderFilterDestination,
        is AboutDestination -> true
        else -> false
    }

private fun destinationSection(destinationContentKey: Any?): TopLevelSection? {
    val contentKey = destinationContentKey as? String ?: return null

    return when {
        contentKey == "home" || contentKey.startsWith("home:") -> TopLevelSection.HOME
        contentKey == "search" || contentKey.startsWith("search:") -> TopLevelSection.SEARCH
        contentKey == "library" || contentKey.startsWith("library:") -> TopLevelSection.LIBRARY
        else -> null
    }
}

private fun isTopLevelDestination(destinationContentKey: Any?): Boolean =
    destinationContentKey == "home" ||
        destinationContentKey == "search" ||
        destinationContentKey == "library"

@Composable
private fun rememberRoviaNavigationState(): RoviaNavigationState {
    val homeBackStack: NavBackStack<NavKey> = rememberNavBackStack(HomeDestination)
    val searchBackStack: NavBackStack<NavKey> = rememberNavBackStack(SearchDestination)
    val libraryBackStack: NavBackStack<NavKey> = rememberNavBackStack(LibraryDestination)
    val topLevelSectionState = rememberSaveable {
        mutableStateOf(TopLevelSection.HOME)
    }

    val backStacks = remember(homeBackStack, searchBackStack, libraryBackStack) {
        linkedMapOf<NavKey, NavBackStack<NavKey>>(
            HomeDestination to homeBackStack,
            SearchDestination to searchBackStack,
            LibraryDestination to libraryBackStack,
        )
    }

    return remember(backStacks, topLevelSectionState) {
        RoviaNavigationState(
            backStacks = backStacks,
            topLevelSectionState = topLevelSectionState,
        )
    }
}

private class RoviaNavigationState(
    val backStacks: Map<NavKey, NavBackStack<NavKey>>,
    private val topLevelSectionState: MutableState<TopLevelSection>,
) {
    val topLevelSection: TopLevelSection
        get() = topLevelSectionState.value

    val topLevelRoute: NavKey
        get() = topLevelSection.asDestination()

    private val activeBackStack: NavBackStack<NavKey>?
        get() = backStacks[topLevelRoute]

    val isSettingsFlowActive: Boolean
        get() = activeBackStack?.lastOrNull().isSettingsFlowDestination() == true

    val isWrappedActive: Boolean
        get() = activeBackStack?.lastOrNull() is WrappedDestination

    fun isTopLevelSectionSelected(section: TopLevelSection): Boolean =
        topLevelSection == section && !isSettingsFlowActive

    fun selectTopLevel(section: TopLevelSection) {
        clearSettingsFlowFromStack(topLevelSection)
        topLevelSectionState.value = section
    }

    private fun clearSettingsFlowFromStack(section: TopLevelSection) {
        val stack = backStacks[section.asDestination()] ?: return

        while (stack.size > 1 && stack.lastOrNull().isSettingsFlowDestination()) {
            stack.removeLastOrNull()
        }
    }

    fun navigateWithin(
        owner: TopLevelSection,
        destination: NavKey,
    ) {
        val stack = backStacks[owner.asDestination()] ?: return
        if (stack.lastOrNull() != destination) {
            stack.add(destination)
        }
    }

    fun goBack(owner: TopLevelSection = topLevelSection) {
        val stack = backStacks[owner.asDestination()] ?: return
        if (stack.size > 1) {
            stack.removeLastOrNull()
        } else if (topLevelSection == owner && owner != TopLevelSection.HOME) {
            topLevelSectionState.value = TopLevelSection.HOME
        }
    }

    @Composable
    fun toDecoratedEntries(
        entryProvider: (NavKey) -> NavEntry<NavKey>,
    ): List<NavEntry<NavKey>> {
        val decoratedEntries = backStacks.mapValues { (_, stack) ->
            rememberDecoratedNavEntries(
                backStack = stack,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                ),
                entryProvider = entryProvider,
            )
        }

        val activeRoute = topLevelRoute
        val routesInUse = if (activeRoute == HomeDestination) {
            listOf(HomeDestination)
        } else {
            listOf(HomeDestination, activeRoute)
        }

        return routesInUse.flatMap { route ->
            decoratedEntries[route].orEmpty()
        }
    }
}

private fun TopLevelSection.asDestination(): NavKey = when (this) {
    TopLevelSection.HOME -> HomeDestination
    TopLevelSection.SEARCH -> SearchDestination
    TopLevelSection.LIBRARY -> LibraryDestination
}