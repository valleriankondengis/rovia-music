package com.rovia.music.playback.controller

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State of the sleep timer: off, or counting down to a pause. */
sealed interface SleepTimerState {
    data object Inactive : SleepTimerState

    data class Active(
        val durationMinutes: Int?,
        val endsAtEpochMillis: Long?,
        val remainingMillis: Long?,
        val endOfTrack: Boolean,
    ) : SleepTimerState
}

/**
 * App-scoped sleep timer. A duration timer pauses playback when its wall
 * clock expires; an end-of-track timer pauses when the track that was
 * playing when it was set finishes. Skipping to another track cancels an
 * end-of-track timer instead. The timer lives only while the app process
 * is alive: it is not persisted across restarts.
 */
class SleepTimerManager(
    private val playbackController: PlaybackController,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Inactive)
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var countdownJob: Job? = null
    private var tickerJob: Job? = null
    private var endOfTrackMediaId: String? = null

    private var observedController: Player? = null

    private val endOfTrackListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val armedId = endOfTrackMediaId ?: return
            when (reason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> fire()
                else -> {
                    if (mediaItem?.mediaId != armedId) cancel()
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (endOfTrackMediaId != null && playbackState == Player.STATE_ENDED) {
                fire()
            }
        }
    }

    init {
        scope.launch {
            playbackController.mediaController.collect { controller ->
                val previous = observedController
                if (previous !== controller) {
                    previous?.removeListener(endOfTrackListener)
                    observedController = controller
                    controller?.addListener(endOfTrackListener)
                }
            }
        }
    }

    /** Starts a wall-clock timer that pauses playback after [minutes]. */
    fun start(minutes: Int) {
        cancel()
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        _state.value = SleepTimerState.Active(
            durationMinutes = minutes,
            endsAtEpochMillis = endsAt,
            remainingMillis = minutes * 60_000L,
            endOfTrack = false,
        )
        countdownJob = scope.launch {
            delay(endsAt - System.currentTimeMillis())
            fire()
        }
        tickerJob = scope.launch {
            while (true) {
                delay(1_000L)
                _state.update { current ->
                    if (current is SleepTimerState.Active && !current.endOfTrack) {
                        val remaining = (current.endsAtEpochMillis ?: 0L) -
                            System.currentTimeMillis()
                        current.copy(remainingMillis = remaining.coerceAtLeast(0L))
                    } else {
                        current
                    }
                }
            }
        }
    }

    /**
     * Arms a timer that pauses playback when the track playing now
     * finishes. Does nothing when nothing is playing.
     */
    fun startEndOfTrack() {
        val mediaId = playbackController.mediaController.value
            ?.currentMediaItem?.mediaId ?: return
        cancel()
        endOfTrackMediaId = mediaId
        _state.value = SleepTimerState.Active(
            durationMinutes = null,
            endsAtEpochMillis = null,
            remainingMillis = null,
            endOfTrack = true,
        )
    }

    fun cancel() {
        countdownJob?.cancel()
        countdownJob = null
        tickerJob?.cancel()
        tickerJob = null
        endOfTrackMediaId = null
        _state.value = SleepTimerState.Inactive
    }

    private fun fire() {
        countdownJob?.cancel()
        countdownJob = null
        tickerJob?.cancel()
        tickerJob = null
        endOfTrackMediaId = null
        _state.value = SleepTimerState.Inactive
        playbackController.mediaController.value?.pause()
    }
}
