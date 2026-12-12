package io.github.aedev.flow.data.live

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull

/**
 * The third party emote services every dedicated Twitch client reads (Chatterino, Xtra, Frosty,
 * KickTalk): 7TV, BetterTTV and FrankerFaceZ. All three are public, need no account, and are looked
 * up by the channel's numeric user id. Kick channels only have 7TV, which KickTalk looks up by the
 * Kick `user_id`. Pure, so the tests read the same shapes the app does.
 */
internal object EmoteJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun sevenTvUserUrl(
        platform: LivePlatform,
        userId: String,
    ): String = "https://7tv.io/v3/users/${platform.key}/$userId"

    const val SEVEN_TV_GLOBAL_URL = "https://7tv.io/v3/emote-sets/global"

    fun bttvUserUrl(userId: String): String = "https://api.betterttv.net/3/cached/users/twitch/$userId"

    const val BTTV_GLOBAL_URL = "https://api.betterttv.net/3/cached/emotes/global"

    fun ffzRoomUrl(userId: String): String = "https://api.frankerfacez.com/v1/room/id/$userId"

    const val FFZ_GLOBAL_URL = "https://api.frankerfacez.com/v1/set/global"

    /** A channel's 7TV set, from `/v3/users/<platform>/<id>`. */
    fun sevenTvUser(body: String): List<ChatEmote> = sevenTvEmotes((parse(body) as? JsonObject)?.obj("emote_set"))

    /** 7TV's global set, from `/v3/emote-sets/global`. */
    fun sevenTvSet(body: String): List<ChatEmote> = sevenTvEmotes(parse(body) as? JsonObject)

    private fun sevenTvEmotes(set: JsonObject?): List<ChatEmote> =
        (set?.get("emotes") as? JsonArray).orEmpty().mapNotNull { element ->
            val emote = element as? JsonObject ?: return@mapNotNull null
            val name = emote.string("name") ?: return@mapNotNull null
            val host = emote.obj("data")?.obj("host") ?: return@mapNotNull null
            val base = https(host.string("url") ?: return@mapNotNull null) ?: return@mapNotNull null
            val first = (host["files"] as? JsonArray)?.firstOrNull() as? JsonObject
            ChatEmote(name, "$base/2x.webp", aspect(first?.number("width"), first?.number("height")))
        }

    /** A channel's BTTV emotes, its own and the ones it shares in, from `/3/cached/users/twitch/<id>`. */
    fun bttvUser(body: String): List<ChatEmote> {
        val root = parse(body) as? JsonObject ?: return emptyList()
        return bttvEmotes(root["channelEmotes"]) + bttvEmotes(root["sharedEmotes"])
    }

    /** BTTV's global emotes, from `/3/cached/emotes/global`. */
    fun bttvGlobal(body: String): List<ChatEmote> = bttvEmotes(parse(body))

    private fun bttvEmotes(list: JsonElement?): List<ChatEmote> =
        (list as? JsonArray).orEmpty().mapNotNull { element ->
            val emote = element as? JsonObject ?: return@mapNotNull null
            val id = emote.string("id")?.takeIf { ID.matches(it) } ?: return@mapNotNull null
            val code = emote.string("code") ?: return@mapNotNull null
            ChatEmote(code, "https://cdn.betterttv.net/emote/$id/2x.webp", aspect(emote.number("width"), emote.number("height")))
        }

    /** A channel's FFZ emotes, from `/v1/room/id/<id>`. */
    fun ffzRoom(body: String): List<ChatEmote> = ffzSets((parse(body) as? JsonObject)?.obj("sets"), only = null)

    /** FFZ's global emotes, from `/v1/set/global`, limited to the sets it says everyone gets. */
    fun ffzGlobal(body: String): List<ChatEmote> {
        val root = parse(body) as? JsonObject ?: return emptyList()
        val defaults =
            (root["default_sets"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.toSet()
        return ffzSets(root.obj("sets"), only = defaults)
    }

    private fun ffzSets(
        sets: JsonObject?,
        only: Set<String>?,
    ): List<ChatEmote> =
        sets.orEmpty().flatMap { (key, set) ->
            if (only != null && key !in only) return@flatMap emptyList()
            ((set as? JsonObject)?.get("emoticons") as? JsonArray).orEmpty().mapNotNull { element ->
                val emote = element as? JsonObject ?: return@mapNotNull null
                val name = emote.string("name") ?: return@mapNotNull null
                val urls = emote.obj("animated") ?: emote.obj("urls") ?: return@mapNotNull null
                val url = (urls.string("2") ?: urls.string("1"))?.let(::https) ?: return@mapNotNull null
                ChatEmote(name, url, aspect(emote.number("width"), emote.number("height")))
            }
        }

    /** The services hand out `//host/path`; anything that isn't then an https address is dropped. */
    private fun https(url: String): String? {
        val full = if (url.startsWith("//")) "https:$url" else url
        return full.takeIf { it.startsWith("https://") }
    }

    private fun aspect(
        width: Float?,
        height: Float?,
    ): Float {
        if (width == null || height == null || width <= 0f || height <= 0f) return 1f
        return (width / height).coerceIn(MIN_ASPECT, MAX_ASPECT)
    }

    private const val MIN_ASPECT = 0.5f
    private const val MAX_ASPECT = 4f
    private val ID = Regex("[A-Za-z0-9]{1,40}")

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.number(key: String): Float? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.floatOrNull
}
