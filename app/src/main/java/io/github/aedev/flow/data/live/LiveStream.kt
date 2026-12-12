package io.github.aedev.flow.data.live

/**
 * What the player and the header need for one channel. [channelUserId] is the platform's numeric
 * id for the channel's owner, which the third party emote services key their sets by; it is null
 * when the platform's answer left it out. [chatroomId] is Kick's own chat id (Twitch chat joins by
 * login, so it has none). Nothing here is stored.
 */
data class LiveStream(
    val channel: LiveChannel,
    val displayName: String,
    val title: String?,
    val avatarUrl: String?,
    val viewerCount: Int?,
    val category: String?,
    val playlistUrl: String,
    val channelUserId: String?,
    val chatroomId: Long? = null,
)

/** Why a channel could not be played, each with its own message on screen. */
sealed class LiveStreamError : Exception() {
    /** The channel exists and is not live right now. */
    class Offline : LiveStreamError()

    /** No such channel, or the platform hides it (banned, deleted). */
    class NotFound : LiveStreamError()

    /** The platform refused, or answered with something Flow can't use, such as a playlist on a host it doesn't expect. */
    class Refused(
        override val message: String,
    ) : LiveStreamError()
}
