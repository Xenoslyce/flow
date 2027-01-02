package io.github.aedev.flow.player.error

/**
 * Fork (Jan 2, Milestone 2 B4, relay #66 item 1.3): how many blind reloads one video gets for errors the player has no
 * specific recovery for (a timeout, an unknown error code, a network error under a quality the listener pinned). Past
 * the budget the player stops and says why, or steps the pinned quality down, instead of reloading forever.
 */
internal class PlaybackRetryBudget(
    private val limit: Int = LIMIT,
) {
    private var spent = 0

    /** Takes one reload from the budget; false when none is left. */
    fun spend(): Boolean = ++spent <= limit

    fun reset() {
        spent = 0
    }

    companion object {
        const val LIMIT = 3
    }
}
