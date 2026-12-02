package io.github.aedev.flow.data.scrobble.override

/**
 * Counts one listen at a time for the video player the way the music service counts a song:
 * wall-clock time while playing, so pauses add nothing and seeks neither add nor take away.
 * [elapsedMs] is a monotonic clock; the caller passes the wall-clock start for the scrobble.
 */
class VideoListenTracker(
    private val elapsedMs: () -> Long,
) {
    var itemId: String? = null
        private set

    /** When the current listen started, in epoch milliseconds, as a scrobble's timestamp. */
    var startedAtMs: Long = 0L
        private set

    private var playedMs = 0L
    private var playingSinceMs = -1L
    private var announced = false
    private var scrobbled = false

    /** Starts a new listen when [id] is not the current item; true when it did. Null ends the listen. */
    fun onItem(
        id: String?,
        nowMs: Long,
    ): Boolean {
        if (id == itemId) return false
        itemId = id
        startedAtMs = nowMs
        playedMs = 0L
        playingSinceMs = -1L
        announced = false
        scrobbled = false
        return true
    }

    fun onPlaying(playing: Boolean) {
        val now = elapsedMs()
        if (playing && itemId != null) {
            if (playingSinceMs < 0) playingSinceMs = now
        } else if (playingSinceMs >= 0) {
            playedMs += now - playingSinceMs
            playingSinceMs = -1L
        }
    }

    fun playedMs(): Long = playedMs + if (playingSinceMs >= 0) elapsedMs() - playingSinceMs else 0L

    /** Playing time still needed to reach [thresholdMs]; null while paused or once scrobbled. */
    fun remainingMs(thresholdMs: Long): Long? {
        if (scrobbled || playingSinceMs < 0) return null
        return (thresholdMs - playedMs()).coerceAtLeast(0L)
    }

    /** True the first time it is called for a listen. */
    fun markAnnounced(): Boolean {
        if (announced || itemId == null) return false
        announced = true
        return true
    }

    /** True the first time it is called for a listen. */
    fun markScrobbled(): Boolean {
        if (scrobbled || itemId == null) return false
        scrobbled = true
        return true
    }
}
