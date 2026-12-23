package io.github.aedev.flow.player

import io.github.aedev.flow.data.local.QueuePersistence
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.radio.RadioEdits

/** What a saved music queue comes back as after the process was gone. */
internal data class RestoredMusicQueue(
    val queue: List<MusicTrack>,
    val index: Int,
    val track: MusicTrack?,
    val shuffleEnabled: Boolean,
    val automix: List<MusicTrack>,
    /** Copy-switch state by video id, for the reasons the restored songs come back with. */
    val radioCopies: Map<String, QueuePersistence.SavedRadioCopy> = emptyMap(),
    /** Where the restored track picks up; 0 starts it over. */
    val resumePositionMs: Long,
)

/** A song this close to its end starts over rather than playing only its last seconds. */
private const val RESUME_END_MARGIN_MS = 5_000L

internal fun restoredMusicQueue(saved: QueuePersistence.QueueState): RestoredMusicQueue? {
    if (saved.queue.isEmpty()) return null
    // Fork: the saved place wins when it holds the saved song, so a queue with that song twice resumes at the copy
    // that was playing; only a stale place falls back to the song's first copy.
    val savedIndex = saved.currentIndex.coerceIn(0, saved.queue.size - 1)
    val index =
        saved.currentTrackId
            ?.takeUnless { saved.queue[savedIndex].videoId == it }
            ?.let { id -> saved.queue.indexOfFirst { it.videoId == id }.takeIf { it >= 0 } }
            ?: savedIndex
    val track = saved.queue[index]
    val durationMs = track.duration * 1000L
    val position = saved.currentPosition.coerceAtLeast(0L)
    val resumesInside = durationMs <= 0L || position < durationMs - RESUME_END_MARGIN_MS
    return RestoredMusicQueue(
        queue = saved.queue,
        index = index,
        track = track,
        shuffleEnabled = saved.shuffleEnabled,
        // Fork: radio's waiting picks saved before the fan-edit rules don't come back with them.
        automix = RadioEdits.restoredPool(saved.automix),
        radioCopies = saved.radioCopies,
        resumePositionMs = if (resumesInside) position else 0L,
    )
}
