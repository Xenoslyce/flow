package io.github.aedev.flow.player

/**
 * The timing behind a seamless A-B loop. A seek rebuilds Android's audio output, so the song goes
 * quiet for a moment before A is heard. That moment is the restart. A loop long enough to line a tail
 * player up beside the song hands the tail the last restart's worth before B, and the song seeks back
 * that early, so A comes in as the tail reaches B. Positions are song milliseconds, times are wall
 * milliseconds; the two differ by the playback speed.
 */
internal object AbLoopTiming {
    /** The first guess at the restart, before a loop has measured the device's own. */
    const val DEFAULT_RESTART_MS = 250L
    private const val MIN_RESTART_MS = 20L
    private const val MAX_RESTART_MS = 1_000L

    /** How long the tail gets to line up with the song before it takes over. */
    const val LINE_UP_MS = 1_200L

    /** How long the song needs after A before its position can be trusted again. */
    private const val SETTLE_MS = 300L

    /** How far past its head start the tail waits, so it is buffered when the lining up starts. */
    private const val TAIL_SPARE_MS = 150L

    /** The tail is told to stop pulling at its speed this long before it takes over. */
    const val SETTLE_BEFORE_HAND_OFF_MS = 100L

    /** Whether one pass of the loop has room to line a tail up and still settle after A. */
    fun seamless(
        startMs: Long,
        endMs: Long,
        speed: Float,
        restartMs: Long,
    ): Boolean = wallMs(endMs - startMs, speed) >= restartMs + LINE_UP_MS + SETTLE_MS

    /** Where in the song the tail takes over: one restart before B. */
    fun handOffMs(
        endMs: Long,
        restartMs: Long,
        speed: Float,
    ): Long = endMs - songMs(restartMs, speed)

    /** Where in the song the tail starts lining up. */
    fun lineUpMs(
        endMs: Long,
        restartMs: Long,
        speed: Float,
    ): Long = handOffMs(endMs, restartMs, speed) - songMs(LINE_UP_MS, speed)

    /** Where the tail waits: ahead of the line-up point by its head start, so it starts level. */
    fun tailWaitsAtMs(
        lineUpMs: Long,
        headStartMs: Long,
        speed: Float,
    ): Long = lineUpMs + songMs(headStartMs + TAIL_SPARE_MS, speed)

    /**
     * Where the song seeks at the hand-off. A hand-off that ran late leaves the tail less than a restart
     * to cover, so the song comes back that much past A and the beat stays where it was.
     */
    fun seekTargetMs(
        startMs: Long,
        endMs: Long,
        sessionMs: Long,
        restartMs: Long,
        speed: Float,
    ): Long {
        val tailCoversMs = (endMs - sessionMs).coerceAtLeast(0L)
        val lateMs = songMs(restartMs, speed) - tailCoversMs
        return (startMs + lateMs.coerceAtLeast(0L)).coerceAtMost(endMs)
    }

    /** How long the song took to be heard again after a seek, from where it was first seen moving. */
    fun measuredRestartMs(
        seekAtMs: Long,
        seenAtMs: Long,
        seenPositionMs: Long,
        targetMs: Long,
        speed: Float,
    ): Long = ((seenAtMs - seekAtMs) - wallMs(seenPositionMs - targetMs, speed)).coerceAtLeast(0L)

    /** The restart the next pass plans for: halfway to the last one measured, so one odd seek can't throw it. */
    fun learnedRestartMs(
        previousMs: Long,
        measuredMs: Long,
    ): Long = ((previousMs + measuredMs) / 2).coerceIn(MIN_RESTART_MS, MAX_RESTART_MS)

    private fun songMs(
        wallMs: Long,
        speed: Float,
    ): Long = (wallMs * speed.coerceAtLeast(MIN_SPEED)).toLong()

    private fun wallMs(
        songMs: Long,
        speed: Float,
    ): Long = (songMs / speed.coerceAtLeast(MIN_SPEED)).toLong()

    private const val MIN_SPEED = 0.1f
}
