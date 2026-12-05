package com.rovia.music.feature.library

import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.rovia.music.R
import com.rovia.music.data.mediastore.LocalAudioTrack
import com.rovia.music.data.repository.LibraryCollection
import com.rovia.music.data.repository.LikedEntityItem
import com.rovia.music.data.repository.LikedEntityType
import com.rovia.music.data.repository.PlaylistSummary
import com.rovia.music.data.repository.LibraryFolder
import com.rovia.music.playback.controller.PlaybackController
import com.rovia.music.data.repository.UserLibraryRepository
import com.rovia.music.ui.components.AddToPlaylistDialog
import com.rovia.music.ui.components.AlbumArtwork
import com.rovia.music.ui.components.CreatePlaylistDialog
import com.rovia.music.ui.components.LikedArtwork
import com.rovia.music.ui.components.PlaylistArtwork
import com.rovia.music.ui.components.ScrollBar
import com.rovia.music.ui.components.animatedScrollbarInset
import com.rovia.music.ui.components.collectionScrollLabel
import com.rovia.music.ui.components.folderContentScrollLabel
import com.rovia.music.ui.components.likedEntityScrollLabel
import com.rovia.music.ui.components.playlistScrollLabel
import com.rovia.music.ui.components.trackScrollLabel
import com.rovia.music.ui.components.TrackInfoSheetHost
import com.rovia.music.ui.components.TrackList
import com.rovia.music.ui.components.rememberTrackInfoState
import com.rovia.music.ui.components.TrackListItem
import com.rovia.music.ui.permissions.rememberAudioPermissionGranted

private val LibraryNavigationBarHeight = 80.dp
private val MiniPlayerReservedHeight = 80.dp
private val LibraryFolderHeaderHeight = 48.dp
private val LibraryHorizontalContentPadding = 18.dp
private val LibraryHeaderControlsTopSpacing = 4.dp
private val LibraryBreadcrumbContentSpacing = 12.dp

private enum class LibraryCategory(
    @StringRes val labelResource: Int
) {
    ALL_SONGS(R.string.library_category_all_songs),
    ARTISTS(R.string.library_category_artists),
    ALBUMS(R.string.library_category_albums),
    GENRES(R.string.library_category_genres),
    PLAYLISTS(R.string.library_category_playlists),
    LIKED(R.string.library_category_liked),
    FOLDERS(R.string.library_category_folders)
}

private enum class LibraryRowKind {
    ARTIST,
    ALBUM,
    GENRE
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen(
    libraryViewModel: LibraryViewModel,
    playbackController: PlaybackController,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenSingle: (String) -> Unit,
    onOpenGenre: (String) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenLiked: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val hasAudioPermission = rememberAudioPermissionGranted()
    val libraryState by libraryViewModel.state.collectAsStateWithLifecycle()
    val catalog = libraryState.catalog
    val tracks = catalog.tracks
    val isLoading = hasAudioPermission && (libraryState.isLoading || !libraryState.isCatalogLoaded)
    val loadFailed = libraryState.loadFailed

    val mediaController by playbackController.mediaController
        .collectAsStateWithLifecycle()

    LaunchedEffect(hasAudioPermission) {
        libraryViewModel.onAudioPermissionChanged(hasAudioPermission)
    }

    var selectedCategory by rememberSaveable {
        mutableStateOf(LibraryCategory.ALL_SONGS)
    }

    var selectedFolderPath by rememberSaveable {
        mutableStateOf("")
    }

    BackHandler(
        enabled = selectedCategory == LibraryCategory.FOLDERS &&
            selectedFolderPath.isNotBlank()
    ) {
        selectedFolderPath = selectedFolderPath
            .trim('/')
            .substringBeforeLast('/', "")
    }

    val categoryScrollState = rememberScrollState()
    val allSongsListState = rememberLazyListState()

    LaunchedEffect(Unit) {
        categoryScrollState.scrollTo(0)
    }

    var currentMediaId by remember(mediaController) {
        mutableStateOf(mediaController?.currentMediaItem?.mediaId)
    }
    val trackInfoState = rememberTrackInfoState()

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var playlistPickerTrack by remember { mutableStateOf<LocalAudioTrack?>(null) }

    val statusBarTopInset = WindowInsets.statusBars
        .asPaddingValues()
        .calculateTopPadding()

    val systemNavigationBarBottomInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()

    val contentTopPadding =
        statusBarTopInset +
            TopAppBarDefaults.TopAppBarExpandedHeight +
            LibraryHeaderControlsTopSpacing

    val categoryContentTopPadding = contentTopPadding

    val folderContentTopPadding =
        statusBarTopInset +
            TopAppBarDefaults.TopAppBarExpandedHeight +
            LibraryFolderHeaderHeight +
            LibraryBreadcrumbContentSpacing

    val miniPlayerBottomPadding = if (currentMediaId != null) {
        MiniPlayerReservedHeight
    } else {
        0.dp
    }

    val contentBottomPadding =
        systemNavigationBarBottomInset +
            LibraryNavigationBarHeight +
            16.dp +
            miniPlayerBottomPadding

    val artistItems = catalog.artists
    val albumItems = catalog.albums
    val genreItems = catalog.genres
    val folderItems = catalog.folderChildren[selectedFolderPath].orEmpty()
    val selectedFolderTracks = catalog.folderTracks[selectedFolderPath].orEmpty()

    DisposableEffect(mediaController) {
        val controller = mediaController

        if (controller == null) {
            currentMediaId = null

            onDispose {}
        } else {
            val listener = object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events
                ) {
                    currentMediaId = player.currentMediaItem?.mediaId
                }
            }

            controller.addListener(listener)
            currentMediaId = controller.currentMediaItem?.mediaId

            onDispose {
                controller.removeListener(listener)
            }
        }
    }

    fun handleTrackClick(
        queueTracks: List<LocalAudioTrack>,
        track: LocalAudioTrack,
        index: Int
    ) {
        val controller = mediaController ?: return

        val isCurrentTrack = currentMediaId == track.id.toString()

        if (isCurrentTrack) {
            if (controller.isPlaying) {
                controller.pause()
            } else {
                if (controller.playbackState == Player.STATE_ENDED) {
                    controller.seekToDefaultPosition()
                }

                controller.play()
            }
        } else {
            playbackController.playQueue(
                tracks = queueTracks,
                startIndex = index
            )
        }
    }

    val allSongsCategoryLabel = stringResource(LibraryCategory.ALL_SONGS.labelResource)
    val artistsCategoryLabel = stringResource(LibraryCategory.ARTISTS.labelResource)
    val albumsCategoryLabel = stringResource(LibraryCategory.ALBUMS.labelResource)
    val genresCategoryLabel = stringResource(LibraryCategory.GENRES.labelResource)
    val playlistsCategoryLabel = stringResource(LibraryCategory.PLAYLISTS.labelResource)
    val likedCategoryLabel = stringResource(LibraryCategory.LIKED.labelResource)
    val foldersCategoryLabel = stringResource(LibraryCategory.FOLDERS.labelResource)

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            !hasAudioPermission -> {
                LibraryMessage(
                    message = stringResource(R.string.library_no_tracks),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = categoryContentTopPadding,
                            bottom = contentBottomPadding
                        )
                )
            }

            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = categoryContentTopPadding,
                            bottom = contentBottomPadding
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    ContainedLoadingIndicator()
                }
            }

            loadFailed -> {
                LibraryMessage(
                    message = stringResource(R.string.library_load_error),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = categoryContentTopPadding,
                            bottom = contentBottomPadding
                        ),
                    actionLabel = stringResource(R.string.library_retry),
                    onAction = libraryViewModel::retry
                )
            }

            tracks.isEmpty() -> {
                LibraryMessage(
                    message = stringResource(R.string.library_no_tracks),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = categoryContentTopPadding,
                            bottom = contentBottomPadding
                        )
                )
            }

            selectedCategory == LibraryCategory.ALL_SONGS -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    TrackList(
                        tracks = tracks,
                        listState = allSongsListState,
                        onTrackClick = { track, index ->
                            handleTrackClick(
                                queueTracks = tracks,
                                track = track,
                                index = index
                            )
                        },
                        modifier = Modifier
                            .fillMaxSize(),
                        outerPadding = PaddingValues(
                            horizontal = 0.dp,
                            vertical = 1.dp
                        ),
                        contentInsetPadding = PaddingValues(
                            top = categoryContentTopPadding,
                            bottom = contentBottomPadding,
                            end = animatedScrollbarInset(
                                allSongsListState.canScrollForward || allSongsListState.canScrollBackward,
                                14.dp,
                                0.dp,
                            ),
                        ),
                        horizontalPadding = 18.dp,
                        verticalSpacing = 1.dp,
                        currentTrackId = currentMediaId,
                        itemsEnabled = mediaController != null,
                        onTrackInfoClick = trackInfoState::show,
                        likedTrackKeys = libraryState.likedTrackKeys,
                        onToggleLike = libraryViewModel::toggleLike,
                        onAddToPlaylistClick = { track -> playlistPickerTrack = track },
                    )
                    ScrollBar(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = categoryContentTopPadding, bottom = contentBottomPadding),
                        listState = allSongsListState,
                        dragLabelProvider = { index -> trackScrollLabel(tracks.getOrNull(index)) },
                    )
                }
            }

            selectedCategory == LibraryCategory.ARTISTS -> {
                if (artistItems.isEmpty()) {
                    LibraryMessage(
                        message = stringResource(R.string.library_artists_empty),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = categoryContentTopPadding,
                                bottom = contentBottomPadding
                            )
                    )
                } else {
                    LibraryEntityList(
                        items = artistItems,
                        kind = LibraryRowKind.ARTIST,
                        modifier = Modifier
                            .fillMaxSize(),
                        contentTopPadding = categoryContentTopPadding,
                        contentBottomPadding = contentBottomPadding,
                        onItemClick = onOpenArtist
                    )
                }
            }

            selectedCategory == LibraryCategory.ALBUMS -> {
                if (albumItems.isEmpty()) {
                    LibraryMessage(
                        message = stringResource(R.string.library_albums_empty),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = categoryContentTopPadding,
                                bottom = contentBottomPadding
                            )
                    )
                } else {
                    LibraryEntityList(
                        items = albumItems,
                        kind = LibraryRowKind.ALBUM,
                        modifier = Modifier
                            .fillMaxSize(),
                        contentTopPadding = categoryContentTopPadding,
                        contentBottomPadding = contentBottomPadding,
                        onItemClick = onOpenAlbum
                    )
                }
            }

            selectedCategory == LibraryCategory.GENRES -> {
                if (genreItems.isEmpty()) {
                    LibraryMessage(
                        message = stringResource(R.string.library_genres_empty),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = categoryContentTopPadding,
                                bottom = contentBottomPadding
                            )
                    )
                } else {
                    LibraryEntityList(
                        items = genreItems,
                        kind = LibraryRowKind.GENRE,
                        modifier = Modifier
                            .fillMaxSize(),
                        contentTopPadding = categoryContentTopPadding,
                        contentBottomPadding = contentBottomPadding,
                        onItemClick = onOpenGenre
                    )
                }
            }

            selectedCategory == LibraryCategory.PLAYLISTS -> {
                LibraryPlaylistList(
                    playlists = libraryState.playlists,
                    modifier = Modifier
                        .fillMaxSize(),
                    contentTopPadding = categoryContentTopPadding,
                    contentBottomPadding = contentBottomPadding,
                    onOpenPlaylist = onOpenPlaylist,
                    onCreatePlaylistClick = { showCreatePlaylistDialog = true }
                )
            }

            selectedCategory == LibraryCategory.LIKED -> {
                LibraryLikedList(
                    likedCount = libraryState.likedCount,
                    likedEntities = libraryState.likedEntities,
                    modifier = Modifier
                        .fillMaxSize(),
                    contentTopPadding = categoryContentTopPadding,
                    contentBottomPadding = contentBottomPadding,
                    onOpenLiked = onOpenLiked,
                    onOpenArtist = onOpenArtist,
                    onOpenAlbum = onOpenAlbum,
                    onOpenSingle = onOpenSingle,
                    onOpenGenre = onOpenGenre
                )
            }

            selectedCategory == LibraryCategory.FOLDERS -> {
                if (folderItems.isEmpty() && selectedFolderTracks.isEmpty()) {
                    LibraryMessage(
                        message = stringResource(R.string.library_folders_empty),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = folderContentTopPadding,
                                bottom = contentBottomPadding
                            )
                    )
                } else {
                    LibraryFolderContentList(
                        folderItems = folderItems,
                        tracks = selectedFolderTracks,
                        modifier = Modifier
                            .fillMaxSize(),
                        contentTopPadding = folderContentTopPadding,
                        contentBottomPadding = contentBottomPadding,
                        currentTrackId = currentMediaId,
                        itemsEnabled = mediaController != null,
                        onFolderClick = { path -> selectedFolderPath = path },
                        onTrackInfoClick = trackInfoState::show,
                        onTrackClick = { track, index ->
                            handleTrackClick(
                                queueTracks = selectedFolderTracks,
                                track = track,
                                index = index
                            )
                        },
                        likedTrackKeys = libraryState.likedTrackKeys,
                        onToggleLike = libraryViewModel::toggleLike,
                        onAddToPlaylistClick = { track -> playlistPickerTrack = track }
                    )
                }
            }

        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .background(MaterialTheme.colorScheme.surface)
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(TopAppBarDefaults.TopAppBarExpandedHeight)
                    .padding(
                        end = LibraryHorizontalContentPadding - 4.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(categoryScrollState)
                    .padding(start = LibraryHorizontalContentPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val buttonGroupColorScheme = MaterialTheme.colorScheme.copy(
                    surfaceContainer = MaterialTheme.colorScheme.surfaceContainerHigh,
                )

                MaterialTheme(colorScheme = buttonGroupColorScheme) {
                    ButtonGroup(
                        expandedRatio = 0.4f,
                        overflowIndicator = { menuState ->
                            ButtonGroupDefaults.OverflowIndicator(
                                menuState = menuState,
                            )
                        },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LibraryCategory.values().forEach { category ->
                            val categoryLabel = when (category) {
                                LibraryCategory.ALL_SONGS -> allSongsCategoryLabel
                                LibraryCategory.ARTISTS -> artistsCategoryLabel
                                LibraryCategory.ALBUMS -> albumsCategoryLabel
                                LibraryCategory.GENRES -> genresCategoryLabel
                                LibraryCategory.PLAYLISTS -> playlistsCategoryLabel
                                LibraryCategory.LIKED -> likedCategoryLabel
                                LibraryCategory.FOLDERS -> foldersCategoryLabel
                            }

                            toggleableItem(
                                checked = selectedCategory == category,
                                label = categoryLabel,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        selectedCategory = category
                                        selectedFolderPath = ""
                                    }
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.width(LibraryHorizontalContentPadding))
            }

            FilledIconButton(
                onClick = onOpenSettings,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.settings_title),
                )
            }
            }

            if (
                hasAudioPermission &&
                libraryState.isCatalogLoaded &&
                !loadFailed &&
                selectedCategory == LibraryCategory.FOLDERS
            ) {
                FolderBreadcrumb(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(LibraryFolderHeaderHeight),
                    selectedFolderPath = selectedFolderPath,
                    onNavigateToFolder = { path ->
                        selectedFolderPath = path
                    },
                )
            }
        }
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = { name ->
                showCreatePlaylistDialog = false
                libraryViewModel.createPlaylist(name)
            }
        )
    }

    playlistPickerTrack?.let { track ->
        AddToPlaylistDialog(
            playlists = libraryState.playlists,
            onDismiss = { playlistPickerTrack = null },
            onSelectPlaylist = { playlistId ->
                playlistPickerTrack = null
                libraryViewModel.addTrackToPlaylist(playlistId, track)
            },
            onCreatePlaylist = { name ->
                playlistPickerTrack = null
                libraryViewModel.createPlaylistAndAdd(name, track)
            }
        )
    }

    TrackInfoSheetHost(trackInfoState, onStopPlayback = playbackController::stopPlayback)
}

@Composable
private fun FolderBreadcrumb(
    modifier: Modifier = Modifier,
    selectedFolderPath: String,
    onNavigateToFolder: (String) -> Unit,
) {
    val foldersLabel = stringResource(LibraryCategory.FOLDERS.labelResource)
    val segments = selectedFolderPath
        .trim('/')
        .split('/')
        .filter(String::isNotBlank)

    val breadcrumbColorScheme = MaterialTheme.colorScheme.copy(
        surfaceContainer = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
    val breadcrumbScrollState = rememberScrollState()

    LaunchedEffect(selectedFolderPath, breadcrumbScrollState.maxValue) {
        breadcrumbScrollState.animateScrollTo(breadcrumbScrollState.maxValue)
    }

    Row(
        modifier = modifier
            .horizontalScroll(breadcrumbScrollState)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MaterialTheme(colorScheme = breadcrumbColorScheme) {
            ButtonGroup(
                expandedRatio = 0.4f,
                overflowIndicator = { menuState ->
                    ButtonGroupDefaults.OverflowIndicator(
                        menuState = menuState,
                    )
                },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                toggleableItem(
                    checked = selectedFolderPath.isBlank(),
                    label = foldersLabel,
                    onCheckedChange = { checked ->
                        if (checked && selectedFolderPath.isNotBlank()) {
                            onNavigateToFolder("")
                        }
                    },
                )

                segments.forEachIndexed { index, segment ->
                    val folderPath = segments
                        .take(index + 1)
                        .joinToString("/")
                    val isCurrentFolder = index == segments.lastIndex

                    toggleableItem(
                        checked = isCurrentFolder,
                        label = segment,
                        onCheckedChange = { checked ->
                            if (checked && !isCurrentFolder) {
                                onNavigateToFolder(folderPath)
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LibraryEntityList(
    items: List<LibraryCollection>,
    kind: LibraryRowKind,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp,
    contentBottomPadding: Dp,
    onItemClick: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val canScroll = listState.canScrollForward || listState.canScrollBackward
    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(top = contentTopPadding),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp + animatedScrollbarInset(canScroll, 14.dp, 0.dp),
                bottom = contentBottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> item.key },
            ) { index, item ->
                val countLabel = pluralStringResource(
                    R.plurals.library_track_count,
                    item.trackCount,
                    item.trackCount,
                )
                val supportingText = when (kind) {
                    LibraryRowKind.ARTIST,
                    LibraryRowKind.GENRE -> countLabel

                    LibraryRowKind.ALBUM -> stringResource(
                        R.string.library_album_supporting,
                        countLabel,
                        item.detail ?: stringResource(R.string.player_unknown_artist),
                    )
                }

                SegmentedListItem(
                    selected = false,
                    onClick = { onItemClick(item.destinationKey) },
                    shapes = ListItemDefaults.segmentedShapes(
                        index = index,
                        count = items.size,
                    ),
                    leadingContent = {
                        AlbumArtwork(
                            artworkUri = item.artworkUri,
                            fallbackText = item.title,
                            contentDescription = item.title,
                            modifier = Modifier.size(52.dp),
                            size = 52.dp,
                            shape = if (kind == LibraryRowKind.ARTIST) {
                                CircleShape
                            } else {
                                RoundedCornerShape(14.dp)
                            },
                        )
                    },
                    supportingContent = {
                        Text(
                            text = supportingText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    content = {
                        Text(
                            text = item.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        ScrollBar(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = contentTopPadding, bottom = contentBottomPadding),
            listState = listState,
            dragLabelProvider = { index -> collectionScrollLabel(items.getOrNull(index)) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LibraryFolderContentList(
    folderItems: List<LibraryFolder>,
    tracks: List<LocalAudioTrack>,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp,
    contentBottomPadding: Dp,
    currentTrackId: String?,
    itemsEnabled: Boolean,
    onFolderClick: (String) -> Unit,
    onTrackInfoClick: (LocalAudioTrack) -> Unit,
    onTrackClick: (LocalAudioTrack, Int) -> Unit,
    likedTrackKeys: Set<String> = emptySet(),
    onToggleLike: ((LocalAudioTrack) -> Unit)? = null,
    onAddToPlaylistClick: ((LocalAudioTrack) -> Unit)? = null
) {
    val totalItemCount = folderItems.size + tracks.size
    val trackColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        leadingContentColor = MaterialTheme.colorScheme.onSurface,
        trailingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedContentColor = MaterialTheme.colorScheme.onSurface,
        selectedLeadingContentColor = MaterialTheme.colorScheme.onSurface,
        selectedTrailingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )

    val listState = rememberLazyListState()
    val canScroll = listState.canScrollForward || listState.canScrollBackward
    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 18.dp,
                top = contentTopPadding,
                end = 18.dp + animatedScrollbarInset(canScroll, 14.dp, 0.dp),
                bottom = contentBottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            itemsIndexed(
                items = folderItems,
                key = { _, item -> "folder:${item.path}" }
            ) { index, item ->
                SegmentedListItem(
                    selected = false,
                    onClick = { onFolderClick(item.path) },
                    shapes = ListItemDefaults.segmentedShapes(
                        index = index,
                        count = totalItemCount
                    ),
                    colors = trackColors,
                    verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    leadingContent = {
                        Box(
                            modifier = Modifier.size(52.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_folder),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    },
                    content = {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(
                                R.string.library_folder_supporting,
                                pluralStringResource(
                                    R.plurals.library_track_count,
                                    item.trackCount,
                                    item.trackCount,
                                ),
                                item.path,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            itemsIndexed(
                items = tracks,
                key = { _, track -> "track:${track.uri}" }
            ) { index, track ->
                val title = track.title.orEmpty()
                    .trim()
                    .ifBlank { stringResource(R.string.player_unknown_track) }
                val supportingText = track.artist.orEmpty()
                    .trim()
                    .ifBlank { track.album.orEmpty().trim() }
                    .ifBlank { stringResource(R.string.player_unknown_artist) }

                TrackListItem(
                    title = title,
                    supportingText = supportingText,
                    artworkUri = track.uri.toString(),
                    durationMs = track.durationMs,
                    selected = currentTrackId == track.id.toString(),
                    enabled = itemsEnabled,
                    onClick = { onTrackClick(track, index) },
                    index = folderItems.size + index,
                    count = totalItemCount,
                    horizontalPadding = 0.dp,
                    onTrackInfoClick = { onTrackInfoClick(track) },
                    track = track,
                    isLiked = UserLibraryRepository.likedTrackKey(track) in likedTrackKeys,
                    onToggleLike = onToggleLike?.let { callback ->
                        { callback(track) }
                    },
                    onAddToPlaylist = onAddToPlaylistClick?.let { callback ->
                        { callback(track) }
                    },
                )
            }
        }
        ScrollBar(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = contentTopPadding, bottom = contentBottomPadding),
            listState = listState,
            dragLabelProvider = { index -> folderContentScrollLabel(folderItems, tracks, index) },
        )
    }
}

@Composable
private fun LibraryMessage(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = message)

        if (actionLabel != null && onAction != null) {
            Button(
                onClick = onAction,
                modifier = Modifier.padding(top = 16.dp)
            ) {
                Text(text = actionLabel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LibraryPlaylistList(
    playlists: List<PlaylistSummary>,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp,
    contentBottomPadding: Dp,
    onOpenPlaylist: (Long) -> Unit,
    onCreatePlaylistClick: () -> Unit,
) {
    val totalCount = playlists.size + 1

    val listState = rememberLazyListState()
    val canScroll = listState.canScrollForward || listState.canScrollBackward
    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(top = contentTopPadding),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp + animatedScrollbarInset(canScroll, 14.dp, 0.dp),
                bottom = contentBottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            item(key = "library-playlists-create") {
                SegmentedListItem(
                    selected = false,
                    onClick = onCreatePlaylistClick,
                    shapes = ListItemDefaults.segmentedShapes(
                        index = 0,
                        count = totalCount,
                    ),
                    leadingContent = {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    content = {
                        Text(
                            text = stringResource(R.string.playlist_create),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            itemsIndexed(
                items = playlists,
                key = { _, playlist -> "library-playlist-${playlist.id}" },
            ) { index, playlist ->
                val supportingText = buildList {
                    add(
                        pluralStringResource(
                            R.plurals.library_track_count,
                            playlist.trackCount,
                            playlist.trackCount,
                        )
                    )
                    playlist.description
                        ?.takeIf(String::isNotBlank)
                        ?.let(::add)
                }.joinToString(" • ")

                SegmentedListItem(
                    selected = false,
                    onClick = { onOpenPlaylist(playlist.id) },
                    shapes = ListItemDefaults.segmentedShapes(
                        index = index + 1,
                        count = totalCount,
                    ),
                    leadingContent = {
                        PlaylistArtwork(
                            name = playlist.name,
                            modifier = Modifier.size(52.dp),
                            size = 52.dp,
                            shape = RoundedCornerShape(14.dp),
                        )
                    },
                    supportingContent = {
                        Text(
                            text = supportingText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    content = {
                        Text(
                            text = playlist.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        ScrollBar(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = contentTopPadding, bottom = contentBottomPadding),
            listState = listState,
            dragLabelProvider = { index -> playlistScrollLabel(playlists.getOrNull(index - 1)) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LibraryLikedList(
    likedCount: Int,
    likedEntities: List<LikedEntityItem>,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp,
    contentBottomPadding: Dp,
    onOpenLiked: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenSingle: (String) -> Unit,
    onOpenGenre: (String) -> Unit,
) {
    val totalCount = 1 + likedEntities.size
    val listState = rememberLazyListState()
    val canScroll = listState.canScrollForward || listState.canScrollBackward
    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(top = contentTopPadding),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp + animatedScrollbarInset(canScroll, 14.dp, 0.dp),
                bottom = contentBottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            item(key = "library-liked-entry") {
                SegmentedListItem(
                    selected = false,
                    onClick = onOpenLiked,
                    shapes = ListItemDefaults.segmentedShapes(
                        index = 0,
                        count = totalCount,
                    ),
                    leadingContent = {
                        LikedArtwork(
                            modifier = Modifier.size(52.dp),
                            size = 52.dp,
                            shape = RoundedCornerShape(14.dp),
                        )
                    },
                    supportingContent = {
                        Text(
                            text = pluralStringResource(
                                R.plurals.library_track_count,
                                likedCount,
                                likedCount,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    content = {
                        Text(
                            text = stringResource(R.string.liked_songs_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            itemsIndexed(
                items = likedEntities,
                key = { _, entity -> "liked-entity:${entity.type}:${entity.key}" }
            ) { entityIndex, entity ->
                val index = entityIndex + 1
                val typeLabel = stringResource(
                    when (entity.type) {
                        LikedEntityType.ARTIST -> R.string.library_category_artists
                        LikedEntityType.ALBUM -> R.string.library_category_albums
                        LikedEntityType.SINGLE -> R.string.artist_release_type_single
                        LikedEntityType.EP -> R.string.artist_release_type_ep
                        LikedEntityType.GENRE -> R.string.library_category_genres
                    }
                )
                val supportingText = entity.subtitle
                    ?.takeIf { subtitle -> subtitle.isNotBlank() }
                    ?.let { subtitle -> "$typeLabel \u2022 $subtitle" }
                    ?: typeLabel
                SegmentedListItem(
                    selected = false,
                    onClick = {
                        when (entity.type) {
                            LikedEntityType.ARTIST -> onOpenArtist(entity.key)
                            LikedEntityType.ALBUM -> onOpenAlbum(entity.key)
                            LikedEntityType.SINGLE,
                            LikedEntityType.EP -> onOpenSingle(entity.key)
                            LikedEntityType.GENRE -> onOpenGenre(entity.key)
                        }
                    },
                    shapes = ListItemDefaults.segmentedShapes(
                        index = index,
                        count = totalCount,
                    ),
                    leadingContent = {
                        AlbumArtwork(
                            artworkUri = entity.artworkUri,
                            fallbackText = entity.title,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp),
                            size = 52.dp,
                            shape = RoundedCornerShape(14.dp),
                        )
                    },
                    supportingContent = {
                        Text(
                            text = supportingText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    content = {
                        Text(
                            text = entity.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        ScrollBar(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = contentTopPadding, bottom = contentBottomPadding),
            listState = listState,
            dragLabelProvider = { index -> likedEntityScrollLabel(likedEntities.getOrNull(index - 1)) },
        )
    }
}
