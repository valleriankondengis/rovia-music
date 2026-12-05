package com.rovia.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rovia.music.R
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

private data class ScrollBarMetrics(
    val progress: Float,
    val totalItemsCount: Int,
    val maxScrollIndex: Int,
    val scrollableHeight: Float,
)

private fun estimateFallbackStridePx(
    visibleItems: List<LazyListItemInfo>,
    spacingPx: Int,
): Float {
    val strideSamples = visibleItems
        .zipWithNext()
        .mapNotNull { (current, next) ->
            (next.offset - current.offset)
                .takeIf { next.index == current.index + 1 && it > 0 }
                ?.toFloat()
        }
    return medianOrNull(strideSamples)
        ?: medianOrNull(visibleItems.map { it.size.toFloat() + spacingPx })
        ?: 1f
}

private fun observeListMetrics(
    layoutInfo: LazyListLayoutInfo,
    tracker: ScrollAxisTracker,
) {
    tracker.resetIfNeeded(
        totalItemsCount = layoutInfo.totalItemsCount,
        spacingPx = layoutInfo.mainAxisItemSpacing,
    )

    val visibleItems = layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return

    tracker.observeRepresentativeSample(
        strideSamplePx = estimateFallbackStridePx(
            visibleItems = visibleItems,
            spacingPx = layoutInfo.mainAxisItemSpacing,
        ),
        itemSizeSamplePx = medianOrNull(visibleItems.map { it.size.toFloat() }),
    )

    visibleItems.forEach { item ->
        tracker.observeItemSize(index = item.index, sizePx = item.size.toFloat())
    }

    visibleItems
        .zipWithNext()
        .forEach { (current, next) ->
            if (next.index == current.index + 1) {
                tracker.observeStride(
                    index = current.index,
                    stridePx = (next.offset - current.offset).toFloat(),
                )
            }
        }

    val lastVisibleItem = visibleItems.last()
    if (lastVisibleItem.index < layoutInfo.totalItemsCount - 1) {
        tracker.observeStride(
            index = lastVisibleItem.index,
            stridePx = (lastVisibleItem.size + layoutInfo.mainAxisItemSpacing).toFloat(),
        )
    }
}

/**
 * End inset a list reserves for [ScrollBar]. The bar only exists once the list
 * can scroll, which is known a frame after first layout, so switching the
 * inset directly made the whole list jump sideways; animating it lets the
 * rows slide instead.
 */
@Composable
fun animatedScrollbarInset(visible: Boolean, shown: Dp, hidden: Dp = 0.dp): Dp {
    val inset by animateDpAsState(
        targetValue = if (visible) shown else hidden,
        label = "scrollbarInset",
    )
    return inset
}

/**
 * A draggable scrollbar for a lazy list, drawn with Material 3 Expressive
 * styling and motion. The thumb is a pill that widens while pressed or
 * dragged, revealing a double-chevron grip, and dragging shows a circular
 * bubble with the label for the section the thumb is over (for example the
 * first letter of the song title), provided by [dragLabelProvider].
 *
 * The thumb position is estimated from the sizes of the items the list has
 * laid out, so it stays accurate when rows have different heights. The bar
 * is only drawn while the list can actually scroll.
 */
@Composable
fun ScrollBar(
    modifier: Modifier = Modifier,
    listState: LazyListState,
    minHeight: Dp = 48.dp,
    thickness: Dp = 8.dp,
    expandedWidth: Dp = 24.dp,
    expandedWidthBoost: Dp = 4.dp,
    rightCornerRadius: Dp = 6.dp,
    paddingEnd: Dp = 4.dp,
    trackGap: Dp = 8.dp,
    dragLabelProvider: ((Int) -> String?)? = null,
    dragLabelSize: Dp = 40.dp,
    dragLabelGap: Dp = 10.dp,
) {
    val canScrollForward by remember(listState) {
        derivedStateOf { listState.canScrollForward }
    }
    val canScrollBackward by remember(listState) {
        derivedStateOf { listState.canScrollBackward }
    }
    val canScroll = canScrollForward || canScrollBackward

    val metricsTracker = remember(listState) { ScrollAxisTracker() }
    val fullIndicatorWidth = (expandedWidth + expandedWidthBoost).coerceAtLeast(thickness)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(if (canScroll) fullIndicatorWidth + paddingEnd else 0.dp),
    ) {
        val density = LocalDensity.current
        val constraintsMaxWidth = maxWidth
        val constraintsMaxHeight = maxHeight
        val coarseJumpThresholdPx = with(density) { 16.dp.toPx() }
        val smoothJumpMinDistancePx = with(density) { 10.dp.toPx() }
        if (!canScroll) return@BoxWithConstraints

        var isPressed by remember(listState) { mutableStateOf(false) }
        var isDragging by remember(listState) { mutableStateOf(false) }
        var dragProgress by remember(listState) { mutableFloatStateOf(-1f) }
        var pendingScrollIndex by remember(listState) { mutableIntStateOf(-1) }
        var retainedDragLabel by remember(listState) { mutableStateOf<String?>(null) }
        val displayedProgress = remember(listState) { Animatable(0f) }
        var hasSyncedDisplayedProgress by remember(listState) { mutableStateOf(false) }

        val primaryColor = MaterialTheme.colorScheme.primary
        val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
        val trackColor = MaterialTheme.colorScheme.secondaryContainer
        val rightCornerRadiusPx = with(density) { rightCornerRadius.toPx() }

        val isInteracting = isPressed || isDragging

        val animatedWidth by animateDpAsState(
            targetValue = if (isInteracting) fullIndicatorWidth else thickness,
            animationSpec = tween(durationMillis = 200),
            label = "ScrollBarWidth",
        )

        val gripAlpha by animateFloatAsState(
            targetValue = if (isInteracting) 1f else 0f,
            animationSpec = tween(durationMillis = 200),
            label = "ScrollBarGripAlpha",
        )

        fun computeStats(): ScrollBarMetrics {
            val layoutInfo = listState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            val totalItemsCount = layoutInfo.totalItemsCount

            if (visibleItems.isEmpty() || totalItemsCount == 0) {
                return ScrollBarMetrics(
                    progress = 0f,
                    totalItemsCount = totalItemsCount,
                    maxScrollIndex = 1,
                    scrollableHeight = 1f,
                )
            }

            observeListMetrics(layoutInfo, metricsTracker)

            val viewportHeightPx =
                (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).toFloat()
                    .coerceAtLeast(1f)
            val itemStridePx = metricsTracker.representativeStridePx(
                fallbackStridePx = estimateFallbackStridePx(
                    visibleItems = visibleItems,
                    spacingPx = layoutInfo.mainAxisItemSpacing,
                ),
            )
            val representativeItemSizePx = metricsTracker.representativeItemSizePx(
                fallbackItemSizePx = medianOrNull(visibleItems.map { it.size.toFloat() }) ?: 1f,
            )
            val estimatedVisibleItems = (viewportHeightPx / itemStridePx).coerceAtLeast(1f)
            val lastItemIndex = (totalItemsCount - 1).coerceAtLeast(0)

            val currentScrollPx = (
                metricsTracker.distanceBeforeIndex(
                    index = listState.firstVisibleItemIndex,
                    representativeStridePx = itemStridePx,
                ) + listState.firstVisibleItemScrollOffset
                ).coerceAtLeast(0f)
            val totalScrollableContentPx = (
                layoutInfo.beforeContentPadding +
                    layoutInfo.afterContentPadding
                ).toFloat()
                .plus(
                    metricsTracker.distanceBeforeIndex(
                        index = lastItemIndex,
                        representativeStridePx = itemStridePx,
                    ) + metricsTracker.itemSizePx(
                        index = lastItemIndex,
                        representativeItemSizePx = representativeItemSizePx,
                    ) - viewportHeightPx,
                )
                .coerceAtLeast(1f)
            val approximateMaxScrollIndex =
                (totalItemsCount - estimatedVisibleItems).toInt().coerceAtLeast(1)

            val boundedScrollPx = currentScrollPx.coerceIn(0f, totalScrollableContentPx)
            val realProgress = if (!listState.canScrollForward && totalItemsCount > 0) {
                1f
            } else if (!listState.canScrollBackward) {
                0f
            } else {
                (boundedScrollPx / totalScrollableContentPx).coerceIn(0f, 0.999f)
            }

            val availableHeight = with(density) { constraintsMaxHeight.toPx() }
            val handleHeightPx = with(density) { minHeight.toPx() }
            val scrollableHeight = (availableHeight - handleHeightPx).coerceAtLeast(1f)

            return ScrollBarMetrics(
                progress = realProgress,
                totalItemsCount = totalItemsCount,
                maxScrollIndex = approximateMaxScrollIndex,
                scrollableHeight = scrollableHeight,
            )
        }

        fun updateProgressFromTouch(touchY: Float, grabOffset: Float) {
            val stats = computeStats()
            val targetHandleTop = touchY - grabOffset
            val newProgress = (targetHandleTop / stats.scrollableHeight).coerceIn(0f, 1f)
            dragProgress = newProgress
            pendingScrollIndex = dragTargetIndex(
                progress = newProgress,
                maxScrollIndex = stats.maxScrollIndex,
                totalItemsCount = stats.totalItemsCount,
            )
        }

        LaunchedEffect(listState) {
            snapshotFlow { pendingScrollIndex }
                .distinctUntilChanged()
                .collectLatest { index ->
                    if (index >= 0) {
                        listState.scrollToItem(index)
                    }
                }
        }

        LaunchedEffect(listState, constraintsMaxHeight, minHeight, isDragging) {
            if (isDragging) return@LaunchedEffect

            snapshotFlow { computeStats() }
                .distinctUntilChanged()
                .collectLatest { stats ->
                    val targetProgress = stats.progress
                    if (!hasSyncedDisplayedProgress) {
                        displayedProgress.snapTo(targetProgress)
                        hasSyncedDisplayedProgress = true
                    } else {
                        val sourceIsScrolling = listState.isScrollInProgress
                        val handleDeltaPx =
                            abs(targetProgress - displayedProgress.value) * stats.scrollableHeight
                        val estimatedStepPx =
                            stats.scrollableHeight / stats.maxScrollIndex.coerceAtLeast(1).toFloat()
                        val shouldSmoothJump =
                            !sourceIsScrolling &&
                                estimatedStepPx >= coarseJumpThresholdPx &&
                                handleDeltaPx >= smoothJumpMinDistancePx

                        if (shouldSmoothJump) {
                            displayedProgress.animateTo(
                                targetValue = targetProgress,
                                animationSpec = tween(
                                    durationMillis = 70,
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                        } else {
                            displayedProgress.snapTo(targetProgress)
                        }
                    }
                }
        }

        LaunchedEffect(isDragging, dragProgress) {
            if (isDragging && dragProgress >= 0f) {
                displayedProgress.snapTo(dragProgress)
                hasSyncedDisplayedProgress = true
            }
        }

        val dragLabelTargetIndex = when {
            pendingScrollIndex >= 0 -> pendingScrollIndex
            else -> listState.firstVisibleItemIndex
        }
        val activeDragLabel =
            if (isDragging && dragLabelProvider != null && dragLabelTargetIndex >= 0) {
                dragLabelProvider(dragLabelTargetIndex)
            } else {
                null
            }
        val showDragLabel = isDragging && !activeDragLabel.isNullOrBlank()

        LaunchedEffect(activeDragLabel) {
            if (!activeDragLabel.isNullOrBlank()) {
                retainedDragLabel = activeDragLabel
            }
        }

        val dragLabelAlpha by animateFloatAsState(
            targetValue = if (showDragLabel) 1f else 0f,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
            label = "ScrollBarDragLabelAlpha",
        )
        val dragLabelScale by animateFloatAsState(
            targetValue = if (showDragLabel) 1f else 0.82f,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
            label = "ScrollBarDragLabelScale",
        )
        val dragLabelSlide by animateDpAsState(
            targetValue = if (showDragLabel) 0.dp else 8.dp,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
            label = "ScrollBarDragLabelSlide",
        )

        val thumbPath = remember { Path() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            isPressed = true
                            try {
                                awaitRelease()
                            } finally {
                                isPressed = false
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    var grabOffset = 0f

                    detectDragGestures(
                        onDragStart = { offset ->
                            isDragging = true

                            val stats = computeStats()
                            val scrollableHeight = stats.scrollableHeight
                            val handleHeightPx = with(density) { minHeight.toPx() }

                            val visualProgress = displayedProgress.value
                            val handleY = visualProgress * scrollableHeight

                            val isTouchOnHandle =
                                offset.y >= handleY && offset.y <= (handleY + handleHeightPx)

                            if (isTouchOnHandle) {
                                grabOffset = offset.y - handleY
                                dragProgress = visualProgress
                                pendingScrollIndex = listState.firstVisibleItemIndex
                            } else {
                                grabOffset = handleHeightPx / 2f
                                updateProgressFromTouch(offset.y, grabOffset)
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            dragProgress = -1f
                            pendingScrollIndex = -1
                        },
                        onDragCancel = {
                            isDragging = false
                            dragProgress = -1f
                            pendingScrollIndex = -1
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            updateProgressFromTouch(change.position.y, grabOffset)
                        },
                    )
                },
        ) {
            val rightAnchorX = with(density) { (constraintsMaxWidth - paddingEnd).toPx() }
            val trackX = rightAnchorX - with(density) { thickness.toPx() / 2 }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val stats = computeStats()
                val scrollableHeight = stats.scrollableHeight

                val visualProgress = displayedProgress.value
                val displayProgress =
                    if (isDragging && dragProgress >= 0f) dragProgress else visualProgress
                val handleY = displayProgress * scrollableHeight
                val handleHeightPx = minHeight.toPx()

                val trackStrokeWidth = thickness.toPx()
                val indicatorWidthPx = animatedWidth.toPx()
                val gapPx = trackGap.toPx()
                val indicatorLeftCornerRadius = indicatorWidthPx / 2f
                val maxAllowedRightCornerRadius = minOf(indicatorWidthPx / 2f, handleHeightPx / 2f)
                val resolvedRightCornerRadius = rightCornerRadiusPx
                    .coerceIn(0f, maxAllowedRightCornerRadius)

                val currentIndicatorX = rightAnchorX - indicatorWidthPx

                if (handleY > gapPx) {
                    drawLine(
                        color = trackColor,
                        start = Offset(trackX, 0f),
                        end = Offset(trackX, handleY - gapPx),
                        strokeWidth = trackStrokeWidth,
                        cap = StrokeCap.Round,
                    )
                }

                if (handleY + handleHeightPx + gapPx < size.height) {
                    drawLine(
                        color = trackColor,
                        start = Offset(trackX, handleY + handleHeightPx + gapPx),
                        end = Offset(trackX, size.height),
                        strokeWidth = trackStrokeWidth,
                        cap = StrokeCap.Round,
                    )
                }

                thumbPath.reset()
                thumbPath.addRoundRect(
                    RoundRect(
                        rect = Rect(
                            offset = Offset(currentIndicatorX, handleY),
                            size = Size(indicatorWidthPx, handleHeightPx),
                        ),
                        topLeft = CornerRadius(indicatorLeftCornerRadius, indicatorLeftCornerRadius),
                        topRight = CornerRadius(resolvedRightCornerRadius, resolvedRightCornerRadius),
                        bottomRight = CornerRadius(resolvedRightCornerRadius, resolvedRightCornerRadius),
                        bottomLeft = CornerRadius(indicatorLeftCornerRadius, indicatorLeftCornerRadius),
                    ),
                )
                drawPath(
                    path = thumbPath,
                    color = primaryColor,
                )
            }

            Icon(
                painter = painterResource(R.drawable.ic_unfold_more),
                contentDescription = null,
                tint = onPrimaryColor,
                modifier = Modifier
                    .offset {
                        val stats = computeStats()
                        val displayProgress =
                            if (isDragging && dragProgress >= 0f) dragProgress else displayedProgress.value
                        val handleY = displayProgress * stats.scrollableHeight
                        val handleHeightPx = with(density) { minHeight.toPx() }
                        val iconSizePx = with(density) { 24.dp.toPx() }
                        val indicatorWidthPx = with(density) { animatedWidth.toPx() }
                        val centerX = rightAnchorX - indicatorWidthPx / 2f
                        val centerY = handleY + handleHeightPx / 2f
                        androidx.compose.ui.unit.IntOffset(
                            (centerX - iconSizePx / 2f).toInt(),
                            (centerY - iconSizePx / 2f).toInt(),
                        )
                    }
                    .size(24.dp)
                    .graphicsLayer {
                        alpha = gripAlpha
                    },
            )

            val displayedDragLabel = activeDragLabel ?: retainedDragLabel
            if (dragLabelAlpha > 0f && !displayedDragLabel.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .offset {
                            val stats = computeStats()
                            val scrollableHeight = stats.scrollableHeight
                            val visualProgress = displayedProgress.value
                            val displayProgress =
                                if (isDragging && dragProgress >= 0f) dragProgress else visualProgress
                            val handleY = displayProgress * scrollableHeight
                            val handleHeightPx = with(density) { minHeight.toPx() }
                            val dragLabelSizePx = with(density) { dragLabelSize.toPx() }
                            val dragLabelGapPx = with(density) { dragLabelGap.toPx() }
                            val dragLabelSlidePx = with(density) { dragLabelSlide.toPx() }
                            val paddingEndPx = with(density) { paddingEnd.toPx() }
                            val animatedWidthPx = with(density) { animatedWidth.toPx() }
                            val maxWidthPx = with(density) { constraintsMaxWidth.toPx() }

                            val indicatorX = maxWidthPx - paddingEndPx - animatedWidthPx
                            val x = indicatorX - dragLabelSizePx - dragLabelGapPx - dragLabelSlidePx
                            val y = handleY + (handleHeightPx / 2f) - (dragLabelSizePx / 2f)

                            androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt())
                        }
                        .size(dragLabelSize)
                        .graphicsLayer {
                            alpha = dragLabelAlpha
                            scaleX = dragLabelScale
                            scaleY = dragLabelScale
                        },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    tonalElevation = 6.dp,
                    shadowElevation = 2.dp,
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) {
                        Text(
                            text = displayedDragLabel,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
