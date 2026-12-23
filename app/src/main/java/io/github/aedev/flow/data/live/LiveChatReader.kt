package io.github.aedev.flow.data.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.isActive
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * Reads a live channel's chat while someone collects the flow, and closes the socket the moment they
 * stop. Read only and logged out on both platforms; a dropped connection is retried with a growing
 * wait (2, 4, 8 … up to 30 seconds) for as long as the screen is open, starting again from 2 seconds
 * once a connection gets through. A Kick channel with no chat room, or a Kick handshake Flow does not
 * recognise three times before it connects, shows "chat unavailable" instead of trying forever. [emotes] is
 * read for every line, so lines get third party emotes as soon as those finish loading.
 */
@Singleton
class LiveChatReader
    @Inject
    constructor(
        private val sources: LiveSources,
    ) {
        fun read(
            stream: LiveStream,
            emotes: () -> EmoteSet,
        ): Flow<LiveChatEvent> {
            val socket =
                when (stream.channel.platform) {
                    LivePlatform.TWITCH -> twitch(stream.channel.login, emotes)

                    // Without a room there is nothing to join; saying so beats "connecting" forever.
                    LivePlatform.KICK -> kick(stream.chatroomId ?: return flowOf(LiveChatEvent.Unavailable), emotes)
                }
            return flow {
                val retry = ChatRetry()
                emitAll(
                    socket
                        // Fork: a raid outruns callbackFlow's 64 slots, and trySend dropped lines, bans and Connected past them.
                        .buffer(Channel.UNLIMITED)
                        .onEach { if (it == LiveChatEvent.Connected) retry.connected() }
                        .retryWhen { cause, _ ->
                            val wait = retry.nextDelayMs(cause) ?: return@retryWhen false
                            emit(LiveChatEvent.Reconnecting)
                            delay(wait)
                            true
                        }.catch {
                            if (it is LiveStreamError.Refused ||
                                it is ChatHandshakeUnknown
                            ) {
                                emit(LiveChatEvent.Unavailable)
                            } else {
                                throw it
                            }
                        },
                )
            }.flowOn(Dispatchers.IO)
        }

        private fun twitch(
            login: String,
            emotes: () -> EmoteSet,
        ): Flow<LiveChatEvent> =
            callbackFlow {
                val listener =
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            TwitchIrc.handshake(login).forEach(webSocket::send)
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            for (raw in text.split("\r\n")) {
                                val line = TwitchIrc.parse(raw) ?: continue
                                when (line.command) {
                                    "PING" -> webSocket.send("PONG :${line.trailing.orEmpty()}")
                                    "ROOMSTATE" -> trySend(LiveChatEvent.Connected)
                                    "RECONNECT" -> webSocket.close(NORMAL_CLOSE, null)
                                    else -> TwitchIrc.event(line, emotes())?.let { trySend(it) }
                                }
                            }
                        }

                        override fun onClosed(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            close(IOException("Twitch chat closed ($code)"))
                        }

                        override fun onFailure(
                            webSocket: WebSocket,
                            t: Throwable,
                            response: Response?,
                        ) {
                            close(t)
                        }
                    }
                val socket = sources.sockets.newWebSocket(Request.Builder().url(TwitchIrc.URL).build(), listener)
                awaitClose { socket.cancel() }
            }

        private fun kick(
            chatroomId: Long,
            emotes: () -> EmoteSet,
        ): Flow<LiveChatEvent> =
            callbackFlow {
                val clientId = UUID.randomUUID().toString()
                val url =
                    KickChatJson.socketUrl(sources.kickRealtime(KickChatJson.CONNECTION_PATH, KickChatJson.connectionBody(clientId)))
                        ?: throw ChatHandshakeUnknown("Kick named no chat server Flow recognises")
                val token =
                    KickChatJson.token(sources.kickRealtime(KickChatJson.TOKEN_PATH, KickChatJson.tokenBody(clientId)))
                        ?: throw ChatHandshakeUnknown("Kick gave no guest chat token")
                if (!isActive) return@callbackFlow
                val listener =
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            webSocket.send(KickChatJson.connectFrame(token))
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            for (frame in KickChatJson.frames(text)) {
                                when (frame) {
                                    KickChatJson.Frame.Ping -> {
                                        webSocket.send("{}")
                                    }

                                    KickChatJson.Frame.Connected -> {
                                        webSocket.send(KickChatJson.subscribeFrame(chatroomId))
                                    }

                                    KickChatJson.Frame.Subscribed -> {
                                        trySend(LiveChatEvent.Connected)
                                    }

                                    is KickChatJson.Frame.Failed -> {
                                        // Fork: three refusals before a connection end the retries, as an unknown handshake does.
                                        close(ChatHandshakeUnknown("Kick chat answered with error ${frame.code}"))
                                        webSocket.close(NORMAL_CLOSE, null)
                                    }

                                    is KickChatJson.Frame.Event -> {
                                        KickChatJson.event(frame.name, frame.payload, emotes())?.let { trySend(it) }
                                    }
                                }
                            }
                        }

                        override fun onClosed(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            close(IOException("Kick chat closed ($code)"))
                        }

                        override fun onFailure(
                            webSocket: WebSocket,
                            t: Throwable,
                            response: Response?,
                        ) {
                            close(t)
                        }
                    }
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .header("Origin", LiveSources.KICK_ORIGIN)
                        .build()
                val socket = sources.sockets.newWebSocket(request, listener)
                awaitClose { socket.cancel() }
            }

        private companion object {
            const val NORMAL_CLOSE = 1000
        }
    }

/** The chat server answered in a shape Flow does not recognise; retrying the same request rarely helps. */
internal class ChatHandshakeUnknown(
    message: String,
) : IOException(message)

/**
 * When to try a dropped chat again. Waits grow 2, 4, 8, 16, 30 seconds while failures run together
 * and start over at 2 once a connection gets through, so an evening of healthy chat with the odd drop
 * never leaves the next one waiting half a minute. A refused request, or a third unrecognised
 * handshake before any connection gets through (network drops between them don't reset the count: a
 * site that changed its handshake stays changed), stops the retries (D1 rows 21 and 23).
 */
internal class ChatRetry {
    private var failuresInARow = 0
    private var unknownHandshakes = 0

    fun connected() {
        failuresInARow = 0
        unknownHandshakes = 0
    }

    /** The wait before the next try, or null when trying again would not help. */
    fun nextDelayMs(cause: Throwable): Long? {
        if (cause is CancellationException || cause is LiveStreamError.Refused) return null
        if (cause is ChatHandshakeUnknown && ++unknownHandshakes >= MAX_UNKNOWN_HANDSHAKES) return null
        val wait = (FIRST_RETRY_MS shl failuresInARow.coerceAtMost(MAX_SHIFT)).coerceAtMost(MAX_RETRY_MS)
        failuresInARow++
        return wait
    }

    private companion object {
        const val FIRST_RETRY_MS = 2_000L
        const val MAX_RETRY_MS = 30_000L
        const val MAX_SHIFT = 4
        const val MAX_UNKNOWN_HANDSHAKES = 3
    }
}
