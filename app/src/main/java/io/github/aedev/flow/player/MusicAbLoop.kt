package io.github.aedev.flow.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Part of one song that plays over and over: [startMs] is A, [endMs] is B, null while only A is set. */
data class AbLoop(
    val videoId: String,
    val startMs: Long,
    val endMs: Long? = null,
)

/** The three taps of the A-B button: the first sets A, the second B, the third stops the loop. */
internal object AbLoopSteps {
    /** Closer taps than this are a slip, not a loop. */
    const val MIN_LENGTH_MS = 1_000L

    fun next(
        loop: AbLoop?,
        videoId: String,
        positionMs: Long,
    ): AbLoop? =
        when {
            loop == null || loop.videoId != videoId -> AbLoop(videoId, positionMs)

            loop.endMs != null -> null

            positionMs >= loop.startMs + MIN_LENGTH_MS -> loop.copy(endMs = positionMs)

            // B before A: the listener went back, so the two marks swap.
            positionMs <= loop.startMs - MIN_LENGTH_MS -> AbLoop(videoId, positionMs, loop.startMs)

            else -> loop
        }
}

/**
 * Plays an [AbLoop] by sleeping until the player should reach B and seeking back to A. It wakes only
 * while the loop is set and music plays, at most once a second, and a paused player costs nothing.
 */
internal class MusicAbLoop(
    private val scope: CoroutineScope,
    private val positionMs: () -> Long?,
    private val currentId: () -> String?,
    private val playing: Flow<Boolean>,
    private val speed: () -> Float,
    private val seekTo: (Long) -> Unit,
) {
    private val _state = MutableStateFlow<AbLoop?>(null)
    val state: StateFlow<AbLoop?> = _state.asStateFlow()
    private var job: Job? = null

    fun advance() {
        val id = currentId() ?: return
        val position = positionMs() ?: return
        _state.value = AbLoopSteps.next(_state.value, id, position)
        arm()
    }

    fun clear() {
        job?.cancel()
        _state.value = null
    }

    private fun arm() {
        job?.cancel()
        val loop = _state.value ?: return
        val end = loop.endMs ?: return
        job =
            scope.launch {
                while (isActive) {
                    playing.first { it }
                    if (currentId() != loop.videoId) {
                        _state.value = null
                        return@launch
                    }
                    val position = positionMs() ?: return@launch
                    if (position >= end - EARLY_MS) {
                        seekTo(loop.startMs)
                        delay(MIN_WAIT_MS)
                    } else {
                        delay(((end - position) / speed().coerceAtLeast(MIN_SPEED)).toLong().coerceIn(MIN_WAIT_MS, MAX_WAIT_MS))
                    }
                }
            }
    }

    private companion object {
        /** A seek takes a moment to land, so B is met this early rather than heard past. */
        const val EARLY_MS = 30L
        const val MIN_WAIT_MS = 20L

        /** A seek inside the loop is noticed within this long. */
        const val MAX_WAIT_MS = 1_000L
        const val MIN_SPEED = 0.25f
    }
}
