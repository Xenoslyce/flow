package io.github.aedev.flow.data.live

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Kick chat read as a guest. Kick turned off its old Pusher socket in October 2026 and moved chat to
 * a Centrifugo server: ask `web.kick.com` where to connect, get a guest token, open the WebSocket,
 * and subscribe to `chatrooms.<id>.v2`. The steps are the ones KickTalk documents in
 * `docs/kick-websocket-channels.md`; Flow speaks Centrifugo's JSON protocol directly because the only
 * thing it does is read one public channel, which is a handful of messages, not a client library.
 * Pure, so the tests read the same frames the app does.
 */
internal object KickChatJson {
    const val API_BASE = "https://web.kick.com"
    const val CONNECTION_PATH = "/api/v1/realtime/connection"
    const val TOKEN_PATH = "/api/v1/realtime/auth/connection"

    private val json = Json { ignoreUnknownKeys = true }
    private val EMOTE = Regex("""\[emote:(\d{1,12}):([^\]\s]{1,64})]""")

    /** Asks which socket to use. [clientId] is a fresh random UUID per screen, so nothing ties visits together. */
    fun connectionBody(clientId: String): String =
        buildJsonObject {
            putJsonObject("client") {
                put("id", clientId)
                put("type", "web")
            }
            putJsonObject("capabilities") {
                putJsonArray("accepted_providers") { add(buildJsonObject { put("provider", "centrifugo") }) }
            }
        }.toString()

    /** The socket address from the connection answer, kept only when it is Kick's own WebSocket gateway. */
    fun socketUrl(body: String): String? {
        val connections = (parse(body) as? JsonObject)?.obj("data")?.get("connections") as? JsonArray ?: return null
        val centrifugo = connections.firstOrNull { (it as? JsonObject)?.string("provider") == "centrifugo" } as? JsonObject
        val raw = centrifugo?.obj("credentials")?.string("url") ?: return null
        return raw.takeIf(::isKickSocket)
    }

    /** `wss://<region>.platform.kick.com/connection/websocket`, nothing else. */
    fun isKickSocket(value: String): Boolean {
        if (!value.startsWith("wss://")) return false
        val url = ("https://" + value.removePrefix("wss://")).toHttpUrlOrNull() ?: return false
        return url.username.isEmpty() && url.password.isEmpty() && url.port == 443 &&
            url.host.endsWith(".platform.kick.com") && url.encodedPath == "/connection/websocket" && url.fragment == null
    }

    fun tokenBody(clientId: String): String = buildJsonObject { put("client_id", clientId) }.toString()

    /** The guest connection token, or null when Kick didn't give one. */
    fun token(body: String): String? = (parse(body) as? JsonObject)?.obj("data")?.string("token")

    fun connectFrame(token: String): String =
        buildJsonObject {
            put("id", 1)
            putJsonObject("connect") {
                put("token", token)
                put("name", "js")
            }
        }.toString()

    fun subscribeFrame(chatroomId: Long): String =
        buildJsonObject {
            put("id", 2)
            putJsonObject("subscribe") { put("channel", "chatrooms.$chatroomId.v2") }
        }.toString()

    /** What one line of a socket frame is. */
    sealed interface Frame {
        /** The server's heartbeat, an empty object; the answer is an empty object. */
        data object Ping : Frame

        /** A Kick event, by its short name (`ChatMessageEvent`) and its JSON payload. */
        data class Event(
            val name: String,
            val payload: String,
        ) : Frame

        /** The server accepted the connect command; time to subscribe. */
        data object Connected : Frame

        /** The server accepted the chat subscription. */
        data object Subscribed : Frame

        /** The server refused a command or closed the session. */
        data class Failed(
            val code: Int?,
        ) : Frame
    }

    /** A frame can carry several replies, one per line. */
    fun frames(text: String): List<Frame> =
        text
            .lineSequence()
            .mapNotNull { raw ->
                val line = raw.trim()
                if (line.isEmpty()) return@mapNotNull null
                val root = parse(line) as? JsonObject ?: return@mapNotNull null
                if (root.isEmpty()) return@mapNotNull Frame.Ping
                root.obj("error")?.let { return@mapNotNull Frame.Failed(it.int("code")) }
                root.obj("push")?.obj("disconnect")?.let { return@mapNotNull Frame.Failed(it.int("code")) }
                if (root["connect"] is JsonObject) return@mapNotNull Frame.Connected
                if (root["subscribe"] is JsonObject) return@mapNotNull Frame.Subscribed
                val data = root.obj("push")?.obj("pub")?.obj("data") ?: return@mapNotNull null
                val name = data.string("event")?.substringAfterLast('\\') ?: return@mapNotNull null
                val payload =
                    when (val inner = data["data"]) {
                        is JsonPrimitive -> inner.contentOrNull
                        is JsonObject -> inner.toString()
                        else -> null
                    } ?: return@mapNotNull null
                Frame.Event(name, payload)
            }.toList()

    /** What an event means for the chat on screen, or null when it changes nothing shown. */
    fun event(
        name: String,
        payload: String,
        emotes: EmoteSet,
    ): LiveChatEvent? {
        val root = parse(payload) as? JsonObject ?: return null
        return when (name) {
            "ChatMessageEvent" -> message(root, emotes)
            "MessageDeletedEvent" -> root.obj("message")?.string("id")?.let { LiveChatEvent.Deleted(it) }
            "UserBannedEvent" -> root.obj("user")?.let { it.string("id") ?: it.long("id")?.toString() }?.let(LiveChatEvent::UserCleared)
            "ChatroomClearEvent" -> LiveChatEvent.Cleared
            else -> null
        }
    }

    private fun message(
        root: JsonObject,
        emotes: EmoteSet,
    ): LiveChatEvent? {
        val id = root.string("id") ?: return null
        val content = root.string("content") ?: return null
        val sender = root.obj("sender") ?: return null
        val identity = sender.obj("identity")
        val badges =
            (identity?.get("badges") as? JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonObject)?.string("type") }
                .toSet()
        val line =
            LiveLine(
                id = id,
                author = sender.string("username") ?: sender.string("slug") ?: "?",
                authorArgb = hexColor(identity?.string("color")),
                text = EMOTE.replace(content) { it.groupValues[2] },
                pieces = pieces(content, emotes),
                isOwner = "broadcaster" in badges,
                isModerator = "moderator" in badges,
                isSubscriber = "subscriber" in badges || "founder" in badges,
            )
        return LiveChatEvent.Message(line, sender.string("id") ?: sender.long("id")?.toString())
    }

    /** Kick writes its own emotes into the text as `[emote:<id>:<name>]`; the words between go to 7TV. */
    fun pieces(
        content: String,
        emotes: EmoteSet,
    ): List<ChatPiece> {
        val out = ArrayList<ChatPiece>()
        var cursor = 0
        for (match in EMOTE.findAll(content)) {
            out += ChatText.pieces(content.substring(cursor, match.range.first), emotes)
            val (id, emoteName) = match.destructured
            out += ChatPiece(emoteName, ChatEmote(emoteName, "https://files.kick.com/emotes/$id/fullsize"))
            cursor = match.range.last + 1
        }
        out += ChatText.pieces(content.substring(cursor), emotes)
        return merge(out)
    }

    private fun merge(pieces: List<ChatPiece>): List<ChatPiece> {
        val out = ArrayList<ChatPiece>(pieces.size)
        for (piece in pieces) {
            val last = out.lastOrNull()
            if (piece.emote == null && last != null && last.emote == null) {
                out[out.lastIndex] = ChatPiece(last.text + piece.text)
            } else if (piece.emote != null || piece.text.isNotEmpty()) {
                out += piece
            }
        }
        return out
    }

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
}
