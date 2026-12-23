package io.github.aedev.flow.data.video.downloader.work

import kotlin.math.ceil

/**
 * How fast the download queue asks YouTube for new videos, shared by every download.
 *
 * YouTube allows a guest session about 300 videos an hour (yt-dlp's wiki, Extractors page) and
 * answers past that with "This content isn't available, try again later". A download that met the
 * limit used to fail for good after walking every client, and the next queued download did the same,
 * which kept the network limited. Now starts are paced with a token bucket ([BURST] at once, then one
 * every [INTERVAL_MS]), and a limit pauses every start together: 10, 20, 40, then 60 minutes per
 * limit in a row. When a pause ends a single download goes first to see whether the limit has passed.
 * Kept in memory only, like [DownloadWaits]: a restarted app starts with a full bucket.
 */
class YouTubePace internal constructor(
    private val clock: () -> Long,
) {
    private var tokens = BURST.toDouble()
    private var refilledAtMs = clock()
    private var pausedUntilMs = 0L
    private var strikes = 0

    // Fork: after a pause the bucket holds one start at most until a download gets its streams, so a
    // queue that looks late (Doze) still sends one probe, not a burst.
    private var probing = false

    /** How many downloads may start now: none while paused. */
    @Synchronized
    fun startBudget(): Int {
        val now = clock()
        if (now < pausedUntilMs) return 0
        refill(now)
        return tokens.toInt()
    }

    /** The queue started [count] downloads. */
    @Synchronized
    fun took(count: Int) {
        if (count <= 0) return
        refill(clock())
        tokens = (tokens - count).coerceAtLeast(0.0)
    }

    /** How long until another download may start, or null when one may start now. */
    @Synchronized
    fun nextStartInMs(): Long? {
        val now = clock()
        if (now < pausedUntilMs) return pausedUntilMs - now
        refill(now)
        if (tokens >= 1.0) return null
        return ceil((1.0 - tokens) * INTERVAL_MS).toLong().coerceAtLeast(1L)
    }

    /** How long the pause after a limit still has to run, or null when there is none. */
    @Synchronized
    fun pauseLeftMs(): Long? = (pausedUntilMs - clock()).takeIf { it > 0L }

    /**
     * YouTube limited a download. Pauses every start and returns when the pause ends. A limit met
     * while already paused (a download that was running when the pause began) does not lengthen it.
     */
    @Synchronized
    fun limited(): Long {
        val now = clock()
        if (now < pausedUntilMs) return pausedUntilMs
        strikes++
        pausedUntilMs = now + pauseMs(strikes)
        // One token waiting at the end of the pause: exactly one download tries first.
        tokens = 1.0
        refilledAtMs = pausedUntilMs
        probing = true
        return pausedUntilMs
    }

    /**
     * A download got its streams, so the limit has passed: the next one pauses from 10 minutes again.
     * A download finishing during a pause got its streams before the limit, so it says nothing.
     */
    @Synchronized
    fun served() {
        if (clock() < pausedUntilMs) return
        strikes = 0
        probing = false
    }

    private fun refill(now: Long) {
        if (now <= refilledAtMs) return
        val cap = if (probing) 1.0 else BURST.toDouble()
        tokens = (tokens + (now - refilledAtMs).toDouble() / INTERVAL_MS).coerceAtMost(cap)
        refilledAtMs = now
    }

    internal companion object {
        /** Enough for an album at full speed. */
        const val BURST = 20

        /** 240 an hour once the burst is spent, under the guest limit with room left for playback. */
        const val INTERVAL_MS = 15_000L

        const val FIRST_PAUSE_MS = 10 * 60_000L
        const val MAX_PAUSE_MS = 60 * 60_000L

        fun pauseMs(strike: Int): Long = (FIRST_PAUSE_MS shl (strike - 1).coerceIn(0, 3)).coerceAtMost(MAX_PAUSE_MS)
    }
}
