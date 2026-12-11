package io.github.aedev.flow.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
 * Keeps the A-B loop the buttons show and hands each change to the music service, which plays it next
 * to the player (see [AbLoopPlayer]). A loop ends when its song does, here and in the service alike.
 */
internal class MusicAbLoop(
    private val positionMs: () -> Long?,
    private val currentId: () -> String?,
    private val send: (AbLoop?) -> Unit,
) {
    private val _state = MutableStateFlow<AbLoop?>(null)
    val state: StateFlow<AbLoop?> = _state.asStateFlow()

    fun advance() {
        val id = currentId() ?: return
        val position = positionMs() ?: return
        val next = AbLoopSteps.next(_state.value, id, position)
        _state.value = next
        send(next)
    }

    /** The service drops its loop on the same song change, so only the buttons need telling. */
    fun songChanged(id: String?) {
        if (_state.value?.videoId != id) _state.value = null
    }
}
