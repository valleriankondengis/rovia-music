package com.rovia.music.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rovia.music.R
import com.rovia.music.playback.controller.SleepTimerManager
import com.rovia.music.playback.controller.SleepTimerState
import com.rovia.music.ui.theme.ArtworkContentTheme
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val SLEEP_TIMER_MIN_MINUTES = 5
private const val SLEEP_TIMER_MAX_MINUTES = 60
private const val SLEEP_TIMER_STEP_MINUTES = 5
private const val SLEEP_TIMER_DEFAULT_MINUTES = 30

/**
 * Sleep timer bottom sheet, built on the same sheet as the other short
 * sheets in this package: the same sheet state, the same back handling,
 * and the same content padding and title style. The center of the sheet
 * is a countdown: the remaining time of the active timer, or the picked
 * duration when no timer is running. It rolls with an AnimatedContent
 * counter, sliding and fading on the theme's expressive motion scheme.
 * The picked duration sits small on the left above the slider, which
 * starts the timer as soon as it is released, and the connected button
 * group below it holds Cancel and Custom.
 *
 * The sheet follows the artwork color when [seedColor] is provided, as on
 * the player screen, and falls back to the ambient Material 3 colors when
 * it is null, as on any other page.
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun SleepTimerSheet(
    manager: SleepTimerManager,
    onDismissRequest: () -> Unit,
    seedColor: Color? = null,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(
            SheetValue.Hidden,
            SheetValue.PartiallyExpanded,
            SheetValue.Expanded,
        ),
    )
    val timerState by manager.state.collectAsStateWithLifecycle()
    val active = timerState as? SleepTimerState.Active

    val initialMinutes = active?.durationMinutes
        ?.takeIf { it in SLEEP_TIMER_MIN_MINUTES..SLEEP_TIMER_MAX_MINUTES }
        ?: SLEEP_TIMER_DEFAULT_MINUTES
    var selectedMinutes by rememberSaveable { mutableIntStateOf(initialMinutes) }
    var showCustomDialog by remember { mutableStateOf(false) }

    val sliderState = rememberSliderState(
        value = selectedMinutes.toFloat(),
        steps = ((SLEEP_TIMER_MAX_MINUTES - SLEEP_TIMER_MIN_MINUTES) /
            SLEEP_TIMER_STEP_MINUTES) - 1,
        trackRange = SLEEP_TIMER_MIN_MINUTES.toFloat()..SLEEP_TIMER_MAX_MINUTES.toFloat(),
    )

    LaunchedEffect(selectedMinutes) {
        val target = selectedMinutes.toFloat()
        if (sliderState.value != target) {
            sliderState.value = target
        }
    }

    ArtworkContentTheme(seedColor = seedColor) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
        ) {
            val sheetBackScope = rememberCoroutineScope()
            PredictiveBackHandler(enabled = sheetState.currentValue == SheetValue.Expanded) { progress ->
                progress.collect { }
                sheetBackScope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) onDismissRequest()
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.sleep_timer_title),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Spacer(modifier = Modifier.height(20.dp))

                if (active?.endOfTrack == true) {
                    Text(
                        text = stringResource(R.string.sleep_timer_stops_end_of_track),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    val motionScheme = MaterialTheme.motionScheme
                    val countdownSlideSpec = motionScheme.defaultSpatialSpec<IntOffset>()
                    val countdownFadeSpec = motionScheme.defaultEffectsSpec<Float>()
                    val countdownSeconds = (
                        (active?.remainingMillis ?: selectedMinutes * 60_000L) / 1_000L
                    ).coerceAtLeast(0L)
                    val countdownText = formatSleepTimerRemaining(countdownSeconds * 1_000L)
                    val countdownStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        countdownText.forEachIndexed { index, char ->
                            key(countdownText.length - 1 - index) {
                                AnimatedContent(
                                    targetState = char,
                                    transitionSpec = {
                                        val transform = if (targetState > initialState) {
                                            (slideInVertically(
                                                initialOffsetY = { height -> height },
                                                animationSpec = countdownSlideSpec,
                                            ) + fadeIn(animationSpec = countdownFadeSpec)) togetherWith
                                                (slideOutVertically(
                                                    targetOffsetY = { height -> -height },
                                                    animationSpec = countdownSlideSpec,
                                                ) + fadeOut(animationSpec = countdownFadeSpec))
                                        } else {
                                            (slideInVertically(
                                                initialOffsetY = { height -> -height },
                                                animationSpec = countdownSlideSpec,
                                            ) + fadeIn(animationSpec = countdownFadeSpec)) togetherWith
                                                (slideOutVertically(
                                                    targetOffsetY = { height -> height },
                                                    animationSpec = countdownSlideSpec,
                                                ) + fadeOut(animationSpec = countdownFadeSpec))
                                        }
                                        transform.using(SizeTransform(clip = false))
                                    },
                                    label = "Sleep timer countdown digit",
                                ) { digit ->
                                    Text(
                                        text = digit.toString(),
                                        style = countdownStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(
                        R.string.sleep_timer_minutes,
                        selectedMinutes,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )

                Slider(
                    state = sliderState,
                    onValueChange = { value ->
                        selectedMinutes = (value / SLEEP_TIMER_STEP_MINUTES)
                            .roundToInt() * SLEEP_TIMER_STEP_MINUTES
                    },
                    onValueChangeFinished = { manager.start(selectedMinutes) },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(16.dp))

                val groupColors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    checkedContentColor = MaterialTheme.colorScheme.primary,
                )
                ButtonGroup(
                    overflowIndicator = { state ->
                        ButtonGroupDefaults.OverflowIndicator(state)
                    },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    customItem(
                        buttonGroupContent = {
                            val interactionSource = remember { MutableInteractionSource() }
                            ToggleButton(
                                checked = false,
                                onCheckedChange = { manager.cancel() },
                                enabled = active != null,
                                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                colors = groupColors,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                interactionSource = interactionSource,
                                modifier = Modifier
                                    .animateWidth(interactionSource)
                                    .weight(1f),
                            ) {
                                Text(text = stringResource(R.string.common_cancel))
                            }
                        },
                        menuContent = { state ->
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.common_cancel)) },
                                enabled = active != null,
                                onClick = {
                                    manager.cancel()
                                    state.dismiss()
                                },
                            )
                        },
                    )
                    customItem(
                        buttonGroupContent = {
                            val interactionSource = remember { MutableInteractionSource() }
                            ToggleButton(
                                checked = false,
                                onCheckedChange = { showCustomDialog = true },
                                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                colors = groupColors,
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                interactionSource = interactionSource,
                                modifier = Modifier
                                    .animateWidth(interactionSource)
                                    .weight(1f),
                            ) {
                                Text(text = stringResource(R.string.sleep_timer_custom))
                            }
                        },
                        menuContent = { state ->
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.sleep_timer_custom)) },
                                onClick = {
                                    showCustomDialog = true
                                    state.dismiss()
                                },
                            )
                        },
                    )
                }
            }
        }
    }

    if (showCustomDialog) {
        CustomSleepTimerDialog(
            initialMinutes = selectedMinutes,
            onStart = { totalMinutes ->
                if (totalMinutes in SLEEP_TIMER_MIN_MINUTES..SLEEP_TIMER_MAX_MINUTES) {
                    selectedMinutes = totalMinutes
                }
                manager.start(totalMinutes)
                showCustomDialog = false
            },
            onDismissRequest = { showCustomDialog = false },
        )
    }
}

/**
 * Manual timer dialog: a Material 3 time picker. It opens on the input
 * fields, like the system clock's time picker, and the clock toggle
 * switches to the dial, where the time is picked by dragging around
 * the clock face. The timer starts only when the picked time is above
 * zero.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomSleepTimerDialog(
    initialMinutes: Int,
    onStart: (Int) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initialMinutes / 60,
        initialMinute = initialMinutes % 60,
        is24Hour = true,
    )
    var showDial by rememberSaveable { mutableStateOf(false) }
    val displayMode = if (showDial) {
        TimePickerDisplayMode.Picker
    } else {
        TimePickerDisplayMode.Input
    }
    val configuration = LocalConfiguration.current

    TimePickerDialog(
        title = { TimePickerDialogDefaults.Title(displayMode = displayMode) },
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(
                enabled = state.isInputValid &&
                    state.hour * 60 + state.minute > 0,
                onClick = { onStart(state.hour * 60 + state.minute) },
            ) {
                Text(text = stringResource(R.string.sleep_timer_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(R.string.common_cancel))
            }
        },
        modeToggleButton = {
            if (configuration.screenHeightDp.dp > TimePickerDialogDefaults.MinHeightForTimePicker) {
                TimePickerDialogDefaults.DisplayModeToggle(
                    onDisplayModeChange = { showDial = !showDial },
                    displayMode = displayMode,
                )
            }
        },
    ) {
        if (
            displayMode == TimePickerDisplayMode.Picker &&
            configuration.screenHeightDp.dp > TimePickerDialogDefaults.MinHeightForTimePicker
        ) {
            TimePicker(state = state)
        } else {
            TimeInput(state = state)
        }
    }
}

private fun formatSleepTimerRemaining(remainingMillis: Long?): String {
    val totalSeconds = ((remainingMillis ?: 0L) / 1_000L).coerceAtLeast(0L)
    return if (totalSeconds >= 3_600L) {
        String.format(
            Locale.US,
            "%d:%02d:%02d",
            totalSeconds / 3_600,
            (totalSeconds % 3_600) / 60,
            totalSeconds % 60,
        )
    } else {
        String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
    }
}
