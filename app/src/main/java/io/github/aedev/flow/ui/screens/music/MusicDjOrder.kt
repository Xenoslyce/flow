package io.github.aedev.flow.ui.screens.music

import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.orderForBlend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fork: DJ order for what is still to come; the songs already played keep their places. The blend is
 * worked out off the main thread and applied only to the queue and the song it was worked out for. A
 * song change or a Play next meanwhile would otherwise lose the new song or skip the reordered ones.
 */
internal suspend fun orderUpcomingForDj(
    state: () -> MusicPlayerUiState,
    brain: MusicBrainEngine,
) {
    val asked = state()
    val split = (asked.currentQueueIndex + 1).coerceIn(0, asked.queue.size)
    val upcoming = asked.queue.drop(split)
    if (upcoming.size <= 1) return
    val snapshot = brain.blendSnapshot()
    val ordered = withContext(Dispatchers.Default) { orderForBlend(upcoming, asked.currentTrack, snapshot) }
    withContext(Dispatchers.Main.immediate) {
        val now = state()
        if (now.currentQueueIndex != asked.currentQueueIndex || now.queue != asked.queue) return@withContext
        EnhancedMusicPlayerManager.replaceQueue(asked.queue.take(split) + ordered)
    }
}
