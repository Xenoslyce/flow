package io.github.aedev.flow.data.live

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl

/**
 * What Flow sends to and reads from Twitch's web GraphQL endpoint (`gql.twitch.tv/gql`), the one
 * twitch.tv itself uses while logged out. Pure, so the tests read the same shapes the app does.
 *
 * Written from the request shapes, which Xtra and DuoX-TV both use as of December 2026; no code was
 * copied from either. The playback token is anonymous: the site's public client id, a random device
 * id per request, and no account.
 */
internal object TwitchJson {
    /** twitch.tv's own public web client id. Every logged out browser sends it. */
    const val WEB_CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
    const val GQL_URL = "https://gql.twitch.tv/gql"

    /** The persisted query twitch.tv's player runs to get a stream's playback token. */
    private const val PLAYBACK_TOKEN_HASH = "ed230aa1e33e07eebb8928504583da78a5173989fadfb1ac94be06a04f3cdbe9"

    private val json = Json { ignoreUnknownKeys = true }

    fun playbackTokenBody(login: String): String =
        buildJsonObject {
            put("operationName", "PlaybackAccessToken")
            putJsonObject("extensions") {
                putJsonObject("persistedQuery") {
                    put("version", 1)
                    put("sha256Hash", PLAYBACK_TOKEN_HASH)
                }
            }
            putJsonObject("variables") {
                put("isLive", true)
                put("login", login)
                put("isVod", false)
                put("vodID", "")
                put("playerType", "site")
                put("platform", "web")
            }
        }.toString()

    /** The channel's name, picture and current stream, read by login with a variable rather than pasted into the query. */
    fun channelBody(login: String): String =
        buildJsonObject {
            put(
                "query",
                "query(\$login: String!) { user(login: \$login) { id login displayName profileImageURL(width: 70) " +
                    "broadcastSettings { title } stream { id viewersCount game { displayName } } } }",
            )
            putJsonObject("variables") { put("login", login) }
        }.toString()

    /** Whether a GraphQL answer carries errors, as a partial failure does. */
    fun hasErrors(body: String): Boolean = ((parse(body) as? JsonObject)?.get("errors") as? JsonArray)?.isNotEmpty() == true

    /** The signature and token pair from a playback token answer; null when the channel has no live stream. */
    fun playbackToken(body: String): Pair<String, String>? {
        val root = parse(body) as? JsonObject ?: return null
        if (root["errors"] is JsonArray) throw LiveStreamError.Refused("Twitch refused the playback request")
        val token = root.obj("data")?.obj("streamPlaybackAccessToken") ?: return null
        val signature = token.string("signature") ?: return null
        val value = token.string("value") ?: return null
        return signature to value
    }

    /** The channel's own fields, or null for a login Twitch doesn't know. [hlsUrl] is filled in by the caller. */
    fun channel(
        body: String,
        channel: LiveChannel,
        hlsUrl: String,
    ): LiveStream? {
        val user = (parse(body) as? JsonObject)?.obj("data")?.obj("user") ?: return null
        val stream = user.obj("stream")
        return LiveStream(
            channel = channel,
            displayName = user.string("displayName") ?: channel.login,
            title = user.obj("broadcastSettings")?.string("title"),
            avatarUrl = user.string("profileImageURL")?.takeIf { it.startsWith("https://") },
            viewerCount = (stream?.get("viewersCount") as? JsonPrimitive)?.intOrNull,
            category = stream?.obj("game")?.string("displayName"),
            playlistUrl = hlsUrl,
            channelUserId = user.string("id"),
        )
    }

    /** True when the channel's answer says it is live right now. */
    fun isLive(body: String): Boolean = (parse(body) as? JsonObject)?.obj("data")?.obj("user")?.obj("stream") != null

    /**
     * The HLS playlist for a live channel. `allow_source` asks for the original quality and
     * `allow_audio_only` adds the audio rendition, as twitch.tv's own player does.
     */
    fun playlistUrl(
        login: String,
        signature: String,
        token: String,
    ): String =
        HttpUrl
            .Builder()
            .scheme("https")
            .host("usher.ttvnw.net")
            .addPathSegments("api/v2/channel/hls")
            .addPathSegment("$login.m3u8")
            .addQueryParameter("sig", signature)
            .addQueryParameter("token", token)
            .addQueryParameter("allow_source", "true")
            .addQueryParameter("allow_audio_only", "true")
            .addQueryParameter("platform", "web")
            .build()
            .toString()

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}
