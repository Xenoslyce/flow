package io.github.aedev.flow.data.live

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What Flow reads from kick.com's channel API (`kick.com/api/v2/channels/<slug>`), the one the
 * website uses while logged out: a plain GET with no cookies and no challenge solving. Pure, so the
 * tests read the same shapes the app does.
 *
 * The playlist check follows DuoX-TV (Apache-2.0): a channel answer only ever names an HTTPS
 * playlist on Kick's own video hosts, so anything else is refused rather than handed to the player.
 */
internal object KickJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun channelUrl(slug: String): String = "https://kick.com/api/v2/channels/$slug"

    /**
     * The channel as a stream. Throws [LiveStreamError.Offline] when the channel answers with no
     * livestream, and [LiveStreamError.Refused] when its playlist is not on a Kick video host.
     */
    fun stream(
        body: String,
        channel: LiveChannel,
    ): LiveStream {
        val root = parse(body) as? JsonObject ?: throw LiveStreamError.Refused("Kick sent something that is not a channel")
        val live = root["livestream"] as? JsonObject ?: throw LiveStreamError.Offline()
        val playlist = root.string("playback_url")
        if (playlist == null || !isKickPlaylist(playlist)) throw LiveStreamError.Refused("Kick named no playlist Flow can play")
        val user = root["user"] as? JsonObject
        return LiveStream(
            channel = channel,
            displayName = user?.string("username") ?: channel.login,
            title = live.string("session_title"),
            avatarUrl = user?.string("profile_pic")?.takeIf { it.startsWith("https://") },
            viewerCount = (live["viewer_count"] as? JsonPrimitive)?.intOrNull,
            category = (live["categories"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.string("name") },
            playlistUrl = playlist,
            channelUserId = root.long("user_id")?.toString() ?: user?.long("id")?.toString(),
            chatroomId = (root["chatroom"] as? JsonObject)?.long("id"),
        )
    }

    /** HTTPS on the default port, no credentials, a Kick video host, and an `.m3u8` path. */
    fun isKickPlaylist(value: String): Boolean {
        val url = value.toHttpUrlOrNull() ?: return false
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host
        return (host.endsWith(".playback.live-video.net") || host == "stream.kick.com") && url.encodedPath.endsWith(".m3u8")
    }

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString && it !is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
}
