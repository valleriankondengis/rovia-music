package com.rovia.music.feature.mix

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.rovia.music.R
import com.rovia.music.data.mediastore.CatalogArtworkSelector
import com.rovia.music.data.mix.MixDetail
import com.rovia.music.data.repository.MixRepository
import com.rovia.music.playback.controller.PlaybackController
import com.rovia.music.playback.queue.PlaybackOrigin
import com.rovia.music.playback.queue.PlaybackOriginType
import com.rovia.music.ui.components.AlbumArtwork
import com.rovia.music.ui.components.ArtworkBackdrop
import com.rovia.music.ui.components.TrackInfoSheetHost
import com.rovia.music.ui.components.TrackList
import com.rovia.music.ui.components.UserLibraryMenuDialogHost
import com.rovia.music.ui.components.UserLibraryMenuState
import com.rovia.music.ui.components.rememberTrackInfoState
import com.rovia.music.ui.theme.ArtworkContentTheme
import com.rovia.music.ui.theme.BackdropContentTheme
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val MixPageNavigationBarHeight = 80.dp
private val MixPageMiniPlayerHeight = 80.dp

/** Mix detail page with an artwork-led layout and a playback track list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MixPage(
    mixDetail: MixDetail?,
    isLoading: Boolean,
    playbackController: PlaybackController,
    mixRepository: MixRepository,
    onBack: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    userLibraryMenu: UserLibraryMenuState? = null,
) {
    val pageTracks = mixDetail?.tracks.orEmpty()
    val pageTitle = mixDetail?.displayTitle().orEmpty()
    val pageSubtitle = mixDetail?.displaySubtitle().orEmpty()
    val artworkUri = mixDetail?.artworkUri
        ?: CatalogArtworkSelector.latestReleaseTrack(pageTracks)?.uri?.toString()
    val trackCountLabel = pluralStringResource(
        R.plurals.library_track_count,
        pageTracks.size,
        pageTracks.size
    )

    val backContentDescription = stringResource(R.string.player_back)
    val mediaController by playbackController.mediaController
        .collectAsStateWithLifecycle()

    var currentMediaId by remember(mediaController) {
        mutableStateOf(mediaController?.currentMediaItem?.mediaId)
    }
    val trackInfoState = rememberTrackInfoState()

    val statusBarTopInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val contentTopPadding = statusBarTopInset + TopAppBarDefaults.TopAppBarExpandedHeight + 12.dp
    val contentBottomPadding = navigationBarBottomInset + MixPageNavigationBarHeight + 16.dp +
        if (currentMediaId != null) MixPageMiniPlayerHeight else 0.dp

    DisposableEffect(mediaController) {
        val controller = mediaController
        if (controller == null) {
            currentMediaId = null
            onDispose {}
        } else {
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    currentMediaId = player.currentMediaItem?.mediaId
                }
            }
            controller.addListener(listener)
            currentMediaId = controller.currentMediaItem?.mediaId
            onDispose { controller.removeListener(listener) }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var isSaving by remember { mutableStateOf(false) }
    val savedMessage = stringResource(R.string.mix_saved_as_playlist)
    val saveFailedMessage = stringResource(R.string.mix_save_failed)
    val viewLabel = stringResource(R.string.mix_view_playlist)
    val saveTitle = mixDetail?.displayTitle().orEmpty()
    val saveDateLabel = formatMixDate(mixDetail?.date ?: LocalDate.now())

    val playOrigin = mixDetail?.let { detail ->
        PlaybackOrigin(
            type = PlaybackOriginType.MIX,
            entityKey = detail.descriptor.key,
            title = pageTitle,
            subtitle = pageSubtitle.takeIf { it.isNotBlank() },
            artworkSourceUri = artworkUri,
        )
    }

    val onSaveClick: () -> Unit = {
        val detail = mixDetail
        if (detail != null && !isSaving) {
            isSaving = true
            scope.launch {
                try {
                    val playlistId = mixRepository.saveMixAsPlaylist(
                        descriptor = detail.descriptor,
                        displayTitle = saveTitle,
                        dateLabel = saveDateLabel,
                    )
                    val result = snackbarHostState.showSnackbar(
                        message = savedMessage,
                        actionLabel = viewLabel,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        onOpenPlaylist(playlistId)
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    snackbarHostState.showSnackbar(message = saveFailedMessage)
                } finally {
                    isSaving = false
                }
            }
        }
    }

    var artworkSeedColor by remember { mutableStateOf<Color?>(null) }

    BackdropContentTheme {
        ArtworkContentTheme(
            seedColor = artworkSeedColor,
            darkTheme = true,
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val artworkSize = minOf(maxWidth * 0.78f, 340.dp, maxHeight * 0.36f).coerceAtLeast(150.dp)

                Box(modifier = Modifier.fillMaxSize()) {
                    ArtworkBackdrop(
                        artworkUri = artworkUri,
                        foregroundArtworkHeight = 0.dp,
                        modifier = Modifier.fillMaxSize(),
                        onSeedColor = { artworkSeedColor = it }
                    )

                    when {
                        isLoading -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                ContainedLoadingIndicator()
                            }
                        }

                        pageTracks.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = contentTopPadding, bottom = contentBottomPadding)
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = stringResource(R.string.mix_empty),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White.copy(alpha = 0.7f)
                                )
                            }
                        }

                        else -> {
                            TrackList(
                                tracks = pageTracks,
                                onTrackClick = { track, index ->
                                    val controller = mediaController
                                    if (controller != null) {
                                        if (currentMediaId == track.id.toString()) {
                                            if (controller.isPlaying) {
                                                controller.pause()
                                            } else {
                                                if (controller.playbackState == Player.STATE_ENDED) {
                                                    controller.seekToDefaultPosition()
                                                }
                                                controller.play()
                                            }
                                        } else if (playOrigin != null) {
                                            playbackController.playQueue(
                                                tracks = pageTracks,
                                                startIndex = index,
                                                origin = playOrigin,
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize(),
                                outerPadding = PaddingValues(
                                    top = contentTopPadding,
                                    bottom = contentBottomPadding
                                ),
                                horizontalPadding = 18.dp,
                                verticalSpacing = 1.dp,
                                currentTrackId = currentMediaId,
                                itemsEnabled = mediaController != null,
                                onTrackInfoClick = trackInfoState::show,
                                likedTrackKeys = userLibraryMenu?.likedTrackKeys ?: emptySet(),
                                onToggleLike = userLibraryMenu?.onToggleLike,
                                onAddToPlaylistClick = userLibraryMenu?.onShowPlaylistPicker,
                                headerContent = {
                                    item(key = "mix-hero-${mixDetail?.descriptor?.key.orEmpty()}") {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            AlbumArtwork(
                                                artworkUri = artworkUri,
                                                fallbackText = pageTitle,
                                                contentDescription = pageTitle,
                                                modifier = Modifier.size(artworkSize),
                                                size = artworkSize,
                                                shape = MaterialTheme.shapes.large
                                            )

                                            Spacer(modifier = Modifier.height(18.dp))

                                            Text(
                                                text = pageTitle,
                                                modifier = Modifier.fillMaxWidth(),
                                                style = MaterialTheme.typography.headlineMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                textAlign = TextAlign.Center,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )

                                            if (pageSubtitle.isNotBlank()) {
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = pageSubtitle,
                                                    modifier = Modifier.fillMaxWidth(),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = Color.White.copy(alpha = 0.7f),
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            Text(
                                                text = trackCountLabel,
                                                modifier = Modifier.fillMaxWidth(),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = Color.White.copy(alpha = 0.7f),
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )

                                            Spacer(modifier = Modifier.height(22.dp))

                                            MixActionButtonGroup(
                                                onPlay = {
                                                    if (mediaController != null && playOrigin != null) {
                                                        playbackController.playQueue(
                                                            tracks = pageTracks,
                                                            startIndex = 0,
                                                            origin = playOrigin,
                                                        )
                                                    }
                                                },
                                                onShufflePlay = {
                                                    if (mediaController != null && playOrigin != null) {
                                                        playbackController.playQueue(
                                                            tracks = pageTracks,
                                                            startIndex = 0,
                                                            origin = playOrigin,
                                                            shuffle = true,
                                                        )
                                                    }
                                                },
                                                onSave = onSaveClick,
                                                playEnabled = mediaController != null && pageTracks.isNotEmpty(),
                                                saveEnabled = mediaController != null &&
                                                    pageTracks.isNotEmpty() && !isSaving,
                                            )

                                            Spacer(modifier = Modifier.height(24.dp))
                                        }
                                    }
                                }
                            )
                        }
                    }

                    TopAppBar(
                        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding(),
                        title = {},
                        navigationIcon = {
                            FilledIconButton(
                                onClick = onBack,
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_back),
                                    contentDescription = backContentDescription
                                )
                            }
                        },
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    )

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = contentBottomPadding),
                    )
                }
            }
        }
    }

    TrackInfoSheetHost(trackInfoState, onStopPlayback = playbackController::stopPlayback)

    if (userLibraryMenu != null) {
        UserLibraryMenuDialogHost(userLibraryMenu)
    }
}

/**
 * The page's primary actions as a Material 3 Expressive button group:
 * a Shuffle circle, a large Play circle, and a Save-as-playlist circle.
 * Pressing a circle expands it and compresses its neighbours.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MixActionButtonGroup(
    onPlay: () -> Unit,
    onShufflePlay: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    playEnabled: Boolean = true,
    saveEnabled: Boolean = true,
) {
    ButtonGroup(
        overflowIndicator = { state ->
            ButtonGroupDefaults.OverflowIndicator(state)
        },
        modifier = modifier,
        expandedRatio = 0.4f,
        horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onShufflePlay != null) {
            customItem(
                buttonGroupContent = {
                    val interactionSource = remember { MutableInteractionSource() }
                    FilledIconButton(
                        onClick = onShufflePlay,
                        enabled = playEnabled,
                        interactionSource = interactionSource,
                        modifier = Modifier
                            .animateWidth(interactionSource)
                            .size(52.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_shuffle),
                            contentDescription = stringResource(R.string.player_shuffle),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                },
                menuContent = { state ->
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.player_shuffle)) },
                        onClick = {
                            onShufflePlay()
                            state.dismiss()
                        },
                    )
                },
            )
        }
        customItem(
            buttonGroupContent = {
                val interactionSource = remember { MutableInteractionSource() }
                FilledIconButton(
                    onClick = onPlay,
                    enabled = playEnabled,
                    interactionSource = interactionSource,
                    modifier = Modifier
                        .animateWidth(interactionSource)
                        .size(70.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = stringResource(R.string.player_play),
                        modifier = Modifier.size(32.dp),
                    )
                }
            },
            menuContent = { state ->
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.player_play)) },
                    onClick = {
                        onPlay()
                        state.dismiss()
                    },
                )
            },
        )
        if (onSave != null) {
            customItem(
                buttonGroupContent = {
                    val interactionSource = remember { MutableInteractionSource() }
                    FilledIconButton(
                        onClick = onSave,
                        enabled = saveEnabled,
                        interactionSource = interactionSource,
                        modifier = Modifier
                            .animateWidth(interactionSource)
                            .size(52.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = stringResource(R.string.mix_save_as_playlist),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                },
                menuContent = { state ->
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.mix_save_as_playlist)) },
                        onClick = {
                            onSave()
                            state.dismiss()
                        },
                    )
                },
            )
        }
    }
}
