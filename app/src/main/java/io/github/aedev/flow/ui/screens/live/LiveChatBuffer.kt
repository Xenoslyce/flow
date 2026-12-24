package io.github.aedev.flow.ui.screens.live

import io.github.aedev.flow.data.live.LiveChatEvent
import io.github.aedev.flow.data.live.LiveLine

/** Where the chat connection stands, for the line above the chat. */
enum class LiveChatStatus { CONNECTING, CONNECTED, RECONNECTING, UNAVAILABLE }

/**
 * The last [limit] chat lines with the sender of each, so a timeout or ban can take that person's
 * lines away as Twitch's and Kick's own chats do. Lives only in memory, for as long as the screen.
 * Not thread safe: one coroutine applies events and reads [lines].
 */
internal class LiveChatBuffer(
    private val limit: Int = DEFAULT_LIMIT,
) {
    private val entries = ArrayDeque<Pair<LiveLine, String?>>()

    var status: LiveChatStatus = LiveChatStatus.CONNECTING
        private set

    /** Applies one event; true when what's on screen changes. */
    fun apply(event: LiveChatEvent): Boolean =
        when (event) {
            is LiveChatEvent.Message -> {
                if (entries.any { it.first.id == event.line.id }) {
                    false
                } else {
                    entries.addLast(event.line to event.authorKey)
                    while (entries.size > limit) entries.removeFirst()
                    true
                }
            }

            is LiveChatEvent.Deleted -> {
                entries.removeAll { it.first.id == event.messageId }
            }

            is LiveChatEvent.UserCleared -> {
                entries.removeAll { it.second == event.authorKey }
            }

            LiveChatEvent.Cleared -> {
                (entries.isNotEmpty()).also { entries.clear() }
            }

            LiveChatEvent.Connected -> {
                setStatus(LiveChatStatus.CONNECTED)
            }

            LiveChatEvent.Reconnecting -> {
                setStatus(LiveChatStatus.RECONNECTING)
            }

            LiveChatEvent.Unavailable -> {
                setStatus(LiveChatStatus.UNAVAILABLE)
            }
        }

    fun lines(): List<LiveLine> = entries.map { it.first }

    /** A new read has started; true when the line above the chat changes. */
    fun connecting(): Boolean = setStatus(LiveChatStatus.CONNECTING)

    private fun setStatus(value: LiveChatStatus): Boolean = (status != value).also { status = value }

    private companion object {
        const val DEFAULT_LIMIT = 200
    }
}
