package io.github.aedev.flow.data.live

import io.github.aedev.flow.data.music.sources.BROWSER_AGENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Looks up a Twitch or Kick channel and the emotes its chat uses, logged out, with nothing kept: the
 * client is the app's own (same proxy and connection pool) with its HTTP cache turned off, and every
 * request carries a fresh random device or client id, so two visits can't be tied together.
 */
@Singleton
class LiveSources
    @Inject
    constructor(
        okHttpClient: OkHttpClient,
    ) {
        internal val http: OkHttpClient = okHttpClient.newBuilder().cache(null).build()

        /** For the chat sockets: no read or call timeout, which would cut a quiet chat after a minute. */
        internal val sockets: OkHttpClient =
            http
                .newBuilder()
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(SOCKET_PING_SECONDS, TimeUnit.SECONDS)
                .build()

        /** The live channel with a playable playlist; throws a [LiveStreamError] or an [IOException]. */
        suspend fun resolve(channel: LiveChannel): LiveStream =
            withContext(Dispatchers.IO) {
                when (channel.platform) {
                    LivePlatform.TWITCH -> twitch(channel)
                    LivePlatform.KICK -> kick(channel)
                }
            }

        private fun twitch(channel: LiveChannel): LiveStream {
            val device = UUID.randomUUID().toString().replace("-", "")
            val info = post(TwitchJson.GQL_URL, TwitchJson.channelBody(channel.login), twitchHeaders(device))
            // Fork: a partial failure (errors beside a null user or stream) is Twitch's trouble, not a missing or offline channel.
            val failed = TwitchJson.hasErrors(info)
            val stream =
                TwitchJson.channel(info, channel, hlsUrl = "")
                    ?: throw if (failed) IOException("Twitch could not look the channel up") else LiveStreamError.NotFound()
            if (!TwitchJson.isLive(info)) throw if (failed) IOException("Twitch could not read the stream") else LiveStreamError.Offline()
            val token = post(TwitchJson.GQL_URL, TwitchJson.playbackTokenBody(channel.login), twitchHeaders(device))
            val (signature, value) = TwitchJson.playbackToken(token) ?: throw LiveStreamError.Offline()
            return stream.copy(playlistUrl = TwitchJson.playlistUrl(channel.login, signature, value))
        }

        private fun kick(channel: LiveChannel): LiveStream {
            val request =
                Request
                    .Builder()
                    .url(KickJson.channelUrl(channel.login))
                    .header("User-Agent", BROWSER_AGENT)
                    .header("Accept", "application/json")
                    .build()
            http.newCall(request).execute().use { response ->
                when {
                    response.code == HTTP_NOT_FOUND -> throw LiveStreamError.NotFound()
                    response.code == HTTP_FORBIDDEN -> throw LiveStreamError.Refused("Kick turned the request away")
                    !response.isSuccessful -> throw IOException("${response.code} from kick.com")
                }
                return KickJson.stream(response.body.string(), channel)
            }
        }

        /**
         * The channel's own emote sets first, then the global ones, in the order dedicated clients use:
         * 7TV, BTTV, FFZ. A service that fails or doesn't know the channel just adds nothing.
         */
        suspend fun emotes(stream: LiveStream): EmoteSet =
            withContext(Dispatchers.IO) {
                val id = stream.channelUserId
                coroutineScope {
                    fun load(
                        url: String?,
                        read: (String) -> List<ChatEmote>,
                    ) = async { url?.let { runCatching { read(get(it)) }.getOrNull() }.orEmpty() }
                    when (stream.channel.platform) {
                        LivePlatform.TWITCH -> {
                            val parts =
                                listOf(
                                    load(id?.let { EmoteJson.sevenTvUserUrl(LivePlatform.TWITCH, it) }, EmoteJson::sevenTvUser),
                                    load(id?.let(EmoteJson::bttvUserUrl), EmoteJson::bttvUser),
                                    load(id?.let(EmoteJson::ffzRoomUrl), EmoteJson::ffzRoom),
                                    load(EmoteJson.SEVEN_TV_GLOBAL_URL, EmoteJson::sevenTvSet),
                                    load(EmoteJson.BTTV_GLOBAL_URL, EmoteJson::bttvGlobal),
                                    load(EmoteJson.FFZ_GLOBAL_URL, EmoteJson::ffzGlobal),
                                )
                            EmoteSet.of(*parts.map { it.await() }.toTypedArray())
                        }

                        LivePlatform.KICK -> {
                            val channelSet = load(id?.let { EmoteJson.sevenTvUserUrl(LivePlatform.KICK, it) }, EmoteJson::sevenTvUser)
                            val global = load(EmoteJson.SEVEN_TV_GLOBAL_URL, EmoteJson::sevenTvSet)
                            EmoteSet.of(channelSet.await(), global.await())
                        }
                    }
                }
            }

        /** A POST to Kick's realtime API as the website sends it, for the chat socket's address and guest token. */
        internal fun kickRealtime(
            path: String,
            body: String,
        ): String =
            post(
                KickChatJson.API_BASE + path,
                body,
                mapOf("Origin" to KICK_ORIGIN, "Referer" to "$KICK_ORIGIN/", "x-app-platform" to "web"),
            )

        private fun get(url: String): String {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", BROWSER_AGENT)
                    .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("${response.code} from ${request.url.host}")
                return response.body.string()
            }
        }

        private fun post(
            url: String,
            body: String,
            headers: Map<String, String>,
        ): String {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", BROWSER_AGENT)
                    .apply { headers.forEach { (name, value) -> header(name, value) } }
                    .post(body.toRequestBody(JSON))
                    .build()
            http.newCall(request).execute().use { response ->
                if (response.code == HTTP_FORBIDDEN) throw LiveStreamError.Refused("${request.url.host} turned the request away")
                if (!response.isSuccessful) throw IOException("${response.code} from ${request.url.host}")
                return response.body.string()
            }
        }

        private fun twitchHeaders(device: String) = mapOf("Client-ID" to TwitchJson.WEB_CLIENT_ID, "X-Device-Id" to device)

        internal companion object {
            const val KICK_ORIGIN = "https://kick.com"
            private const val SOCKET_PING_SECONDS = 30L
            private const val HTTP_FORBIDDEN = 403
            private const val HTTP_NOT_FOUND = 404
            private val JSON = "application/json".toMediaType()
        }
    }
