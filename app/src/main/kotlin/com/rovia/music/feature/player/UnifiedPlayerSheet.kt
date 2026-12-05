package com.rovia.music.feature.player

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.rovia.music.playback.controller.PlaybackController
import com.rovia.music.ui.components.MiniPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val MINI_PLAYER_ESTIMATED_HEIGHT = 72.dp
private val COLLAPSED_CORNER_RADIUS = 28.dp
private val COLLAPSED_SIDE_INSET = 18.dp
private val FULL_PLAYER_SLIDE_UP = 24.dp
private const val FULL_PLAYER_FADE_START = 0.25f
private const val MINI_PLAYER_FADE_END = 0.5f

/**
 * Card shape whose corner radius follows the expansion fraction. The radius
 * is resolved inside [Shape.createOutline], so it updates in the draw phase
 * without recomposing the sheet on every frame.
 */
private class PlayerSheetCardShape(
    private val collapsedCornerRadius: Dp,
    private val expansionFraction: () -> Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val collapsedPx = with(density) { collapsedCornerRadius.toPx() }
        val radius = lerp(collapsedPx, 0f, expansionFraction()).coerceAtLeast(0f)
        return Outline.Rounded(
            RoundRect(
                rect = Rect(0f, 0f, size.width, size.height),
                topLeft = CornerRadius(radius, radius),
                topRight = CornerRadius(radius, radius),
                bottomRight = CornerRadius(radius, radius),
                bottomLeft = CornerRadius(radius, radius),
            ),
        )
    }
}

/**
 * One persistent sheet that holds both the mini player and the full player.
 *
 * The card never leaves the composition while a track is loaded. Its height
 * morphs from the mini player height to the full container height, driven by
 * the same expansion fraction as its vertical position, corner radius, and
 * the crossfade between the two layers. The full player content is always
 * measured at the full container height and only clipped by the card, so it
 * never re-measures during the transition and the mini player reads as
 * growing into the full player instead of opening a new page.
 *
 * The vertical drag is a single gesture on the card. Inner scrollable
 * content wins the gesture first through pointer dispatch order, so a
 * scrollable section still scrolls and the sheet only moves once that
 * content reaches its edge.
 *
 * @param state motion state created by [rememberUnifiedPlayerSheetState].
 * @param bottomOffset distance from the bottom of the screen to the resting
 * collapsed card, usually the floating navigation bar height plus the
 * navigation bar inset.
 * @param hideCollapsedSheet hides the collapsed card, for example while a
 * settings flow is active. An expanded sheet is never hidden by this.
 * @param playerContent the full player screen, rendered inside the sheet.
 */
@Composable
fun UnifiedPlayerSheet(
    state: UnifiedPlayerSheetState,
    playbackController: PlaybackController,
    bottomOffset: Dp,
    hideCollapsedSheet: Boolean,
    playerContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val backScope = rememberCoroutineScope()

    val mediaController by playbackController.mediaController
        .collectAsStateWithLifecycle()
    var hasMedia by remember(mediaController) {
        mutableStateOf(mediaController?.currentMediaItem != null)
    }
    DisposableEffect(mediaController) {
        val controller = mediaController
        if (controller == null) {
            hasMedia = false
            onDispose {}
        } else {
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    hasMedia = player.currentMediaItem != null
                }
            }
            controller.addListener(listener)
            hasMedia = controller.currentMediaItem != null
            onDispose { controller.removeListener(listener) }
        }
    }

    var miniPlayerHeightPx by remember {
        mutableFloatStateOf(with(density) { MINI_PLAYER_ESTIMATED_HEIGHT.toPx() })
    }
    var geometryReady by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val bottomOffsetPx = with(density) { bottomOffset.toPx() }

        LaunchedEffect(containerHeightPx, miniPlayerHeightPx, bottomOffsetPx) {
            state.updateGeometry(containerHeightPx, miniPlayerHeightPx, bottomOffsetPx)
            geometryReady = true
        }

        val sheetExpanded = state.state == PlayerSheetState.EXPANDED
        BackHandler(enabled = hasMedia && sheetExpanded) {
            scope.launch { state.collapse() }
        }
        PredictiveBackHandler(enabled = hasMedia && sheetExpanded) { backEvents ->
            try {
                backEvents.collect { backEvent ->
                    state.snapToPredictiveBack(backEvent.progress)
                }
                backScope.launch { state.collapse() }
            } catch (e: CancellationException) {
                backScope.launch { state.expand() }
            }
        }

        val sheetVisible = hasMedia && geometryReady &&
            (sheetExpanded || !hideCollapsedSheet)
        if (sheetVisible) {
            val expansionFraction = state.expansionFraction
            val sheetTranslationY = state.sheetTranslationY
            val overshootScaleY = state.overshootScaleY
            val cardShape = remember(state) {
                PlayerSheetCardShape(COLLAPSED_CORNER_RADIUS) {
                    expansionFraction.value
                }
            }
            val miniPlayerZIndex by remember {
                derivedStateOf {
                    if (expansionFraction.value < MINI_PLAYER_FADE_END) 1f else 0f
                }
            }
            val fullPlayerZIndex by remember {
                derivedStateOf {
                    if (expansionFraction.value >= MINI_PLAYER_FADE_END) 1f else 0f
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, sheetTranslationY.value.roundToInt()) }
                    .graphicsLayer {
                        scaleY = overshootScaleY.value
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .layout { measurable, constraints ->
                        val targetHeightPx = lerp(
                            miniPlayerHeightPx,
                            containerHeightPx,
                            expansionFraction.value,
                        ).roundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(
                            constraints.copy(
                                minHeight = targetHeightPx,
                                maxHeight = targetHeightPx,
                            ),
                        )
                        layout(constraints.maxWidth, targetHeightPx) {
                            placeable.placeRelative(0, 0)
                        }
                    }
                    .clip(cardShape)
                    .pointerInput(state) {
                        detectVerticalDragGestures(
                            onDragStart = { state.onDragStart() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                state.onVerticalDrag(
                                    change.uptimeMillis,
                                    change.position,
                                    dragAmount,
                                )
                            },
                            onDragEnd = { state.onDragEnd() },
                            onDragCancel = { state.onDragCancel() },
                        )
                    },
            ) {
                Box(
                    modifier = Modifier.layout { measurable, constraints ->
                        val placeable = measurable.measure(
                            Constraints.fixed(
                                constraints.maxWidth,
                                containerHeightPx.roundToInt(),
                            ),
                        )
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.placeRelative(0, 0)
                        }
                    },
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = (1f - expansionFraction.value * 2f)
                                    .coerceIn(0f, 1f)
                            }
                            .zIndex(miniPlayerZIndex)
                            .onGloballyPositioned { coordinates ->
                                val measuredHeight = coordinates.size.height.toFloat()
                                if (
                                    measuredHeight > 0f &&
                                    measuredHeight != miniPlayerHeightPx
                                ) {
                                    miniPlayerHeightPx = measuredHeight
                                }
                            },
                    ) {
                        MiniPlayer(
                            playbackController = playbackController,
                            onOpenPlayer = { scope.launch { state.expand() } },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { containerHeightPx.toDp() })
                            .layout { measurable, constraints ->
                                val sideInsetPx = lerp(
                                    with(density) { COLLAPSED_SIDE_INSET.toPx() },
                                    0f,
                                    expansionFraction.value,
                                )
                                val contentWidth = (constraints.maxWidth - 2 * sideInsetPx)
                                    .roundToInt()
                                    .coerceAtLeast(0)
                                val placeable = measurable.measure(
                                    Constraints.fixed(contentWidth, constraints.maxHeight),
                                )
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    placeable.placeRelative(sideInsetPx.roundToInt(), 0)
                                }
                            }
                            .graphicsLayer {
                                val fullAlpha = (
                                    expansionFraction.value - FULL_PLAYER_FADE_START
                                    ).coerceIn(0f, 1f - FULL_PLAYER_FADE_START) /
                                    (1f - FULL_PLAYER_FADE_START)
                                alpha = fullAlpha
                                translationY = lerp(
                                    with(density) { FULL_PLAYER_SLIDE_UP.toPx() },
                                    0f,
                                    fullAlpha,
                                )
                            }
                            .zIndex(fullPlayerZIndex),
                    ) {
                        playerContent()
                    }
                }
            }
        }
    }
}
