package com.rovia.music.feature.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val EXPAND_DURATION_MILLIS = 350
private val DRAG_THRESHOLD = 36.dp
private val STOP_THRESHOLD = 36.dp
private const val VELOCITY_THRESHOLD_PX_PER_SECOND = 150f
private const val OVERDRAG_FRACTION = 0.2f
private const val SETTLE_FRACTION_THRESHOLD = 0.5f

/**
 * Logical state of the unified player sheet. The mini player and the full
 * player are two layers of one sheet, so the state is a single collapsed or
 * expanded value instead of a separate sheet visibility flag.
 */
enum class PlayerSheetState {
    COLLAPSED,
    EXPANDED,
}

/**
 * Holds the motion state of the unified player sheet.
 *
 * Two animatables drive the transition: [sheetTranslationY] positions the
 * sheet on screen and [expansionFraction] morphs its size, from 0 (mini
 * player) to 1 (full player). Both are animated together so the card never
 * moves without growing, and never grows without moving. [overshootScaleY]
 * adds the expressive bounce on expand and collapse.
 *
 * Dragging writes through [onDragStart], [onVerticalDrag], [onDragEnd] and
 * [onDragCancel]. Each drag frame snaps the animatables instead of animating
 * them, so the card follows the finger exactly; the settle step then animates
 * to the nearest state.
 */
class UnifiedPlayerSheetState internal constructor(
    private val scope: CoroutineScope,
    private val density: Density,
    private val sheetState: MutableState<PlayerSheetState>,
    private val onStopPlayback: () -> Unit,
    val expansionFraction: Animatable<Float, AnimationVector1D>,
    val sheetTranslationY: Animatable<Float, AnimationVector1D>,
    val overshootScaleY: Animatable<Float, AnimationVector1D>,
) {
    var state: PlayerSheetState
        get() = sheetState.value
        private set(value) {
            sheetState.value = value
        }

    var containerHeightPx by mutableFloatStateOf(0f)
        private set
    var miniPlayerHeightPx by mutableFloatStateOf(0f)
        private set
    var bottomOffsetPx by mutableFloatStateOf(0f)
        private set

    /** Resting Y of the collapsed card, measured from the top of the screen. */
    val collapsedY: Float
        get() = (containerHeightPx - miniPlayerHeightPx - bottomOffsetPx)
            .coerceAtLeast(0f)

    /** Resting Y of the expanded sheet, always the top of the screen. */
    val expandedY: Float
        get() = 0f

    private val velocityTracker = VelocityTracker()
    private var initialFractionOnDragStart = 0f
    private var initialYOnDragStart = 0f
    private var accumulatedDragY = 0f
    private var dragSnapJob: Job? = null
    private var dragging = false

    private val motionSpec = tween<Float>(
        durationMillis = EXPAND_DURATION_MILLIS,
        easing = FastOutSlowInEasing,
    )
    private val dragThresholdPx = with(density) { DRAG_THRESHOLD.toPx() }
    private val stopThresholdPx = with(density) { STOP_THRESHOLD.toPx() }

    /**
     * Syncs the sheet geometry after the container size, the mini player
     * height, or the bottom offset changes. When collapsed, the card snaps to
     * the new resting position; when expanded it already sits at the top, so
     * only the fraction is confirmed.
     */
    suspend fun updateGeometry(
        containerHeight: Float,
        miniHeight: Float,
        bottomOffset: Float,
    ) {
        containerHeightPx = containerHeight
        miniPlayerHeightPx = miniHeight
        bottomOffsetPx = bottomOffset
        if (
            dragging ||
            sheetTranslationY.isRunning ||
            expansionFraction.isRunning
        ) {
            return
        }
        if (state == PlayerSheetState.COLLAPSED) {
            sheetTranslationY.snapTo(collapsedY)
            expansionFraction.snapTo(0f)
        } else {
            sheetTranslationY.snapTo(expandedY)
            expansionFraction.snapTo(1f)
        }
    }

    /** Expands the sheet with the overshoot bounce. */
    suspend fun expand(initialVelocity: Float = 0f) {
        state = PlayerSheetState.EXPANDED
        coroutineScope {
            launch { animateMotion(targetExpanded = true, initialVelocity = initialVelocity) }
            launch {
                overshootScaleY.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = EXPAND_DURATION_MILLIS
                        1.0f at 0
                        1.05f at 140
                        1.0f at EXPAND_DURATION_MILLIS
                    },
                )
            }
        }
    }

    /** Collapses the sheet with a soft spring bounce. */
    suspend fun collapse(initialVelocity: Float = 0f) {
        state = PlayerSheetState.COLLAPSED
        coroutineScope {
            launch { animateMotion(targetExpanded = false, initialVelocity = initialVelocity) }
            launch {
                overshootScaleY.snapTo(0.97f)
                overshootScaleY.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow,
                    ),
                )
            }
        }
    }

    private suspend fun animateMotion(targetExpanded: Boolean, initialVelocity: Float) {
        val targetFraction = if (targetExpanded) 1f else 0f
        val targetY = if (targetExpanded) expandedY else collapsedY
        val travelPx = (collapsedY - expandedY).coerceAtLeast(1f)
        if (
            sheetTranslationY.value == targetY &&
            expansionFraction.value == targetFraction &&
            !sheetTranslationY.isRunning &&
            !expansionFraction.isRunning
        ) {
            return
        }
        coroutineScope {
            launch {
                sheetTranslationY.animateTo(
                    targetValue = targetY,
                    animationSpec = motionSpec,
                    initialVelocity = initialVelocity,
                )
            }
            launch {
                expansionFraction.animateTo(
                    targetValue = targetFraction,
                    animationSpec = motionSpec,
                    initialVelocity = initialVelocity / travelPx,
                )
            }
        }
    }

    fun onDragStart() {
        dragSnapJob?.cancel()
        dragSnapJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            sheetTranslationY.stop()
            expansionFraction.stop()
        }
        dragging = true
        velocityTracker.resetTracking()
        initialFractionOnDragStart = expansionFraction.value
        initialYOnDragStart = sheetTranslationY.value
        accumulatedDragY = 0f
    }

    fun onVerticalDrag(uptimeMillis: Long, position: Offset, dragAmount: Float) {
        accumulatedDragY += dragAmount
        val newY = (sheetTranslationY.value + dragAmount).coerceIn(
            expandedY - miniPlayerHeightPx * OVERDRAG_FRACTION,
            collapsedY + miniPlayerHeightPx * OVERDRAG_FRACTION,
        )
        val travelPx = (collapsedY - expandedY).coerceAtLeast(1f)
        val dragRatio = (initialYOnDragStart - newY) / travelPx
        val newFraction = (initialFractionOnDragStart + dragRatio).coerceIn(0f, 1f)
        dragSnapJob?.cancel()
        dragSnapJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            sheetTranslationY.snapTo(newY)
            expansionFraction.snapTo(newFraction)
        }
        velocityTracker.addPosition(uptimeMillis, position)
    }

    fun onDragEnd() {
        settleDrag(cancelled = false)
    }

    fun onDragCancel() {
        settleDrag(cancelled = true)
    }

    private fun settleDrag(cancelled: Boolean) {
        val accumulated = accumulatedDragY
        accumulatedDragY = 0f
        dragging = false
        dragSnapJob?.cancel()
        dragSnapJob = null
        val velocityY = velocityTracker.calculateVelocity().y
        if (
            !cancelled &&
            state == PlayerSheetState.COLLAPSED &&
            accumulated > stopThresholdPx
        ) {
            onStopPlayback()
            return
        }
        val target = resolveSettleTarget(accumulated, velocityY)
        scope.launch {
            if (target == PlayerSheetState.EXPANDED) {
                expand(initialVelocity = velocityY)
            } else {
                collapse(initialVelocity = velocityY)
            }
        }
    }

    private fun resolveSettleTarget(
        accumulatedDragY: Float,
        velocityY: Float,
    ): PlayerSheetState {
        return when {
            state == PlayerSheetState.EXPANDED && accumulatedDragY <= 0f ->
                PlayerSheetState.EXPANDED

            abs(accumulatedDragY) > dragThresholdPx ->
                if (accumulatedDragY < 0f) {
                    PlayerSheetState.EXPANDED
                } else {
                    PlayerSheetState.COLLAPSED
                }

            abs(velocityY) > VELOCITY_THRESHOLD_PX_PER_SECOND ->
                if (velocityY < 0f) {
                    PlayerSheetState.EXPANDED
                } else {
                    PlayerSheetState.COLLAPSED
                }

            else ->
                if (expansionFraction.value > SETTLE_FRACTION_THRESHOLD) {
                    PlayerSheetState.EXPANDED
                } else {
                    PlayerSheetState.COLLAPSED
                }
        }
    }

    /** Scrubs the sheet toward collapsed while a predictive back gesture runs. */
    suspend fun snapToPredictiveBack(progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        expansionFraction.snapTo(1f - clamped)
        sheetTranslationY.snapTo(lerp(expandedY, collapsedY, clamped))
    }
}

/**
 * Creates the unified player sheet state. The logical collapsed or expanded
 * state survives configuration changes; the animatables are restored to it
 * the first time the geometry syncs.
 */
@Composable
fun rememberUnifiedPlayerSheetState(
    onStopPlayback: () -> Unit,
): UnifiedPlayerSheetState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val sheetState: MutableState<PlayerSheetState> = rememberSaveable(
        saver = Saver(
            save = { state -> state.value.name },
            restore = { name -> mutableStateOf(PlayerSheetState.valueOf(name)) },
        ),
    ) {
        mutableStateOf(PlayerSheetState.COLLAPSED)
    }
    val expansionFraction = remember { Animatable(0f) }
    val sheetTranslationY = remember { Animatable(0f) }
    val overshootScaleY = remember { Animatable(1f) }
    val latestOnStopPlayback by rememberUpdatedState(onStopPlayback)
    return remember(scope, density) {
        UnifiedPlayerSheetState(
            scope = scope,
            density = density,
            sheetState = sheetState,
            onStopPlayback = { latestOnStopPlayback() },
            expansionFraction = expansionFraction,
            sheetTranslationY = sheetTranslationY,
            overshootScaleY = overshootScaleY,
        )
    }
}
