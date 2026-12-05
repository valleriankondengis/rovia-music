package com.rovia.music.feature.genre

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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.rovia.music.data.repository.GenreDetailCatalog
import com.rovia.music.playback.controller.PlaybackController
import com.rovia.music.playback.queue.PlaybackOrigin
import com.rovia.music.playback.queue.PlaybackOriginType
import com.rovia.music.ui.theme.ArtworkContentTheme
import com.rovia.music.ui.theme.BackdropContentTheme
import com.rovia.music.ui.components.AlbumArtwork
import com.rovia.music.ui.components.ArtworkBackdrop
import com.rovia.music.ui.components.TrackInfoSheetHost
import com.rovia.music.ui.components.TrackList
import com.rovia.music.ui.components.UserLibraryMenuDialogHost
import com.rovia.music.ui.components.UserLibraryMenuState
import com.rovia.music.ui.components.rememberTrackInfoState
import java.text.Normalizer
private val GenrePageNavigationBarHeight = 80.dp
private val GenrePageMiniPlayerHeight = 80.dp

/** Genre detail page with an artwork-led layout and a playback track list. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GenrePage(
    genreKey: String,
    genreData: GenreDetailCatalog,
    playbackController: PlaybackController,
    onBack: () -> Unit,
    artistName: String? = null,
    entityLiked: Boolean = false,
    onToggleEntityLike: (() -> Unit)? = null,
    userLibraryMenu: UserLibraryMenuState? = null,
) {
    val normalizedArtistKey = remember(artistName) {
        artistName
            ?.takeIf(String::isNotBlank)
            ?.let(::normalizeGenreKey)
    }

    val pageTracks = genreData.tracks
    val genreTitle = genreData.title.ifBlank { genreKey }
    val pageTitle = genreTitle.ifBlank { stringResource(R.string.library_category_genres) }
    val subtitleArtist = artistName?.trim()?.takeIf(String::isNotBlank)
    val artworkUri = CatalogArtworkSelector.latestReleaseTrack(pageTracks)?.uri?.toString()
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
    val contentBottomPadding = navigationBarBottomInset + GenrePageNavigationBarHeight + 16.dp +
        if (currentMediaId != null) GenrePageMiniPlayerHeight else 0.dp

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

                    if (pageTracks.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = contentTopPadding, bottom = contentBottomPadding)
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = stringResource(R.string.library_no_tracks),
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    } else {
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
                                    } else {
                                        playbackController.playQueue(
                                            tracks = pageTracks,
                                            startIndex = index,
                                            origin = PlaybackOrigin(
                                                type = PlaybackOriginType.GENRE,
                                                entityKey = genreKey,
                                                title = pageTitle,
                                                subtitle = subtitleArtist,
                                                artworkSourceUri = artworkUri,
                                            ),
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
                                item(key = "genre-hero-$genreKey-${normalizedArtistKey.orEmpty()}") {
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

                                        if (subtitleArtist != null) {
                                            Text(
                                                text = subtitleArtist,
                                                modifier = Modifier.fillMaxWidth(),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Color.White.copy(alpha = 0.7f),
                                                textAlign = TextAlign.Center,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(3.dp))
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

                                        PlayAndLikeButtonGroup(
                                            onPlay = {
                                                if (mediaController != null) {
                                                    playbackController.playQueue(
                                                        tracks = pageTracks,
                                                        startIndex = 0,
                                                        origin = PlaybackOrigin(
                                                            type = PlaybackOriginType.GENRE,
                                                            entityKey = genreKey,
                                                            title = pageTitle,
                                                            subtitle = subtitleArtist,
                                                            artworkSourceUri = artworkUri,
                                                        ),
                                                    )
                                                }
                                            },
                                            onShufflePlay = {
                                                if (mediaController != null) {
                                                    playbackController.playQueue(
                                                        tracks = pageTracks,
                                                        startIndex = 0,
                                                        origin = PlaybackOrigin(
                                                            type = PlaybackOriginType.GENRE,
                                                            entityKey = genreKey,
                                                            title = pageTitle,
                                                            subtitle = subtitleArtist,
                                                            artworkSourceUri = artworkUri,
                                                        ),
                                                        shuffle = true,
                                                    )
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            playEnabled = mediaController != null && pageTracks.isNotEmpty(),
                                            liked = entityLiked,
                                            onToggleLike = onToggleEntityLike
                                        )

                                        Spacer(modifier = Modifier.height(24.dp))
                                    }
                                }
                            }
                        )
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
                }
            }
        }
    }

    TrackInfoSheetHost(trackInfoState, onStopPlayback = playbackController::stopPlayback)

    if (userLibraryMenu != null) {
        UserLibraryMenuDialogHost(userLibraryMenu)
    }
}

private fun normalizeGenreKey(value: String): String =
    Normalizer.normalize(value.trim(), Normalizer.Form.NFC).lowercase()


/**
 * The page's primary actions as a Material 3 Expressive button group:
 * a Shuffle circle, a large Play circle, and a Liked toggle circle.
 * Pressing a circle expands it and compresses its neighbours.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayAndLikeButtonGroup(
    onPlay: () -> Unit,
    onShufflePlay: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    playEnabled: Boolean = true,
    liked: Boolean = false,
    onToggleLike: (() -> Unit)? = null,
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
        if (onToggleLike != null) {
            customItem(
                buttonGroupContent = {
                    val interactionSource = remember { MutableInteractionSource() }
                    FilledIconButton(
                        onClick = onToggleLike,
                        interactionSource = interactionSource,
                        modifier = Modifier
                            .animateWidth(interactionSource)
                            .size(52.dp),
                        colors = if (liked) {
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    ) {
                        Icon(
                            painter = painterResource(
                                if (liked) {
                                    R.drawable.ic_favorite
                                } else {
                                    R.drawable.ic_favorite_border
                                }
                            ),
                            contentDescription = stringResource(R.string.entity_like),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                },
                menuContent = { state ->
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.entity_like)) },
                        onClick = {
                            onToggleLike()
                            state.dismiss()
                        },
                    )
                },
            )
        }
    }
}
