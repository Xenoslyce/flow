package io.github.aedev.flow.data.live

/**
 * One chat line as the live screen draws it: Twitch style, name and message on one line, no avatar.
 * [notice] is the platform's own sentence for subs, gifts and raids; [text] is then what the person
 * added, if anything.
 */
data class LiveLine(
    val id: String,
    val author: String,
    val authorArgb: Int?,
    val text: String,
    val pieces: List<ChatPiece>,
    val isOwner: Boolean = false,
    val isModerator: Boolean = false,
    val isSubscriber: Boolean = false,
    val isAction: Boolean = false,
    val notice: String? = null,
)

/** What a Twitch or Kick chat connection tells the screen. Nothing here is kept once the screen closes. */
sealed interface LiveChatEvent {
    /** A new line. [authorKey] is the sender's numeric id, so a ban can find their lines. */
    data class Message(
        val line: LiveLine,
        val authorKey: String?,
    ) : LiveChatEvent

    /** A moderator removed one line. */
    data class Deleted(
        val messageId: String,
    ) : LiveChatEvent

    /** A moderator timed out or banned someone, which removes their lines. */
    data class UserCleared(
        val authorKey: String,
    ) : LiveChatEvent

    /** A moderator cleared the whole chat. */
    data object Cleared : LiveChatEvent

    /** The chat is joined and lines will follow. */
    data object Connected : LiveChatEvent

    /** The connection dropped; Flow is trying again. */
    data object Reconnecting : LiveChatEvent

    /** The platform turned the chat request away; Flow stops trying until the screen opens again. */
    data object Unavailable : LiveChatEvent
}

/** Turns `#RRGGBB` into an opaque ARGB int, or null for anything else. */
internal fun hexColor(value: String?): Int? {
    if (value == null || value.length != 7 || value[0] != '#') return null
    val rgb = value.substring(1).toIntOrNull(16) ?: return null
    return (0xFF shl 24) or rgb
}
