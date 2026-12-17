package io.github.aedev.flow.ui.components.musicplayer.queue

import io.github.aedev.flow.data.music.model.MusicTrack

/**
 * The queued part of a listening estimate, read once per queue or current-index change.
 * Durations at or below zero are unknown, not silent zero-length tracks.
 */
internal data class QueueTimeBase(
    val tailKnownSeconds: Long,
    val tailUnknownTracks: Int,
    val hasCurrentTrack: Boolean,
)

/** The sum of every queue entry after [currentIndex], each occurrence counted separately. */
internal fun queueTimeBase(
    queue: List<MusicTrack>,
    currentIndex: Int,
): QueueTimeBase {
    val hasCurrentTrack = currentIndex in queue.indices
    var knownSeconds = 0L
    var unknownTracks = 0
    for (index in (currentIndex + 1).coerceAtLeast(0) until queue.size) {
        val duration = queue[index].duration
        if (duration > 0) knownSeconds += duration else unknownTracks++
    }
    return QueueTimeBase(
        tailKnownSeconds = knownSeconds,
        tailUnknownTracks = unknownTracks,
        hasCurrentTrack = hasCurrentTrack,
    )
}

/** Estimated listening time left from the current song to the end of the queue. */
internal data class QueueTimeEstimate(
    val knownMillis: Long,
    val hasKnownDuration: Boolean,
    val unknownTracks: Int,
)

/** Display-sized estimate: whole minutes so periodic position updates rarely change it. */
internal data class QueueTimeDisplay(
    val knownMinutes: Long?,
    val unknownTracks: Int,
) {
    val isEmpty: Boolean get() = knownMinutes == null && unknownTracks == 0
}

internal fun QueueTimeBase.estimate(
    currentDurationMs: Long,
    currentPositionMs: Long,
): QueueTimeEstimate {
    var knownMillis = tailKnownSeconds * MILLIS_PER_SECOND
    var hasKnownDuration = tailKnownSeconds > 0L
    var unknownTracks = tailUnknownTracks
    if (hasCurrentTrack) {
        if (currentDurationMs > 0L) {
            hasKnownDuration = true
            knownMillis += (currentDurationMs - currentPositionMs.coerceAtLeast(0L)).coerceAtLeast(0L)
        } else {
            unknownTracks++
        }
    }
    return QueueTimeEstimate(
        knownMillis = knownMillis,
        hasKnownDuration = hasKnownDuration,
        unknownTracks = unknownTracks,
    )
}

internal fun QueueTimeEstimate.display(): QueueTimeDisplay =
    QueueTimeDisplay(
        knownMinutes = if (hasKnownDuration) knownMillis / MILLIS_PER_MINUTE else null,
        unknownTracks = unknownTracks,
    )

private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_PER_MINUTE = 60_000L
