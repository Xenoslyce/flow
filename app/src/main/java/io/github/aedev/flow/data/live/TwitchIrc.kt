package io.github.aedev.flow.data.live

import kotlin.random.Random

/**
 * Twitch chat read anonymously over its IRC WebSocket, the way Chatterino, Xtra and twitch-tui do
 * before you sign in: the `justinfan` nick needs no password and can only read. Written from Twitch's
 * public IRC docs (dev.twitch.tv/docs/chat/irc); pure, so the tests read the same lines the app does.
 */
internal object TwitchIrc {
    const val URL = "wss://irc-ws.chat.twitch.tv:443"

    /** The lines that open an anonymous, read only session on one channel. */
    fun handshake(login: String): List<String> =
        listOf(
            "CAP REQ :twitch.tv/tags twitch.tv/commands",
            "PASS SCHMOOPIIE",
            "NICK justinfan${Random.nextInt(10_000, 99_999)}",
            "JOIN #$login",
        )

    data class Line(
        val tags: Map<String, String>,
        val prefix: String?,
        val command: String,
        val params: List<String>,
    ) {
        /** The last parameter, which for chat lines is the message. */
        val trailing: String? get() = params.lastOrNull()
    }

    /** One IRC line split per RFC 1459 with IRCv3 tags; null for a blank or broken line. */
    fun parse(raw: String): Line? {
        var rest = raw.trimEnd('\r', '\n')
        if (rest.isEmpty()) return null
        var tags = emptyMap<String, String>()
        if (rest.startsWith('@')) {
            val space = rest.indexOf(' ').takeIf { it > 0 } ?: return null
            tags =
                rest.substring(1, space).split(';').associate { pair ->
                    val eq = pair.indexOf('=')
                    if (eq < 0) pair to "" else pair.substring(0, eq) to unescape(pair.substring(eq + 1))
                }
            rest = rest.substring(space + 1).trimStart(' ')
        }
        var prefix: String? = null
        if (rest.startsWith(':')) {
            val space = rest.indexOf(' ').takeIf { it > 0 } ?: return null
            prefix = rest.substring(1, space)
            rest = rest.substring(space + 1).trimStart(' ')
        }
        val params = ArrayList<String>()
        while (rest.isNotEmpty()) {
            if (rest.startsWith(':')) {
                params += rest.substring(1)
                break
            }
            val space = rest.indexOf(' ')
            if (space < 0) {
                params += rest
                break
            }
            params += rest.substring(0, space)
            rest = rest.substring(space + 1).trimStart(' ')
        }
        if (params.isEmpty()) return null
        return Line(tags, prefix, params.removeAt(0), params)
    }

    /** IRCv3 tag value escapes. */
    fun unescape(value: String): String {
        if ('\\' !in value) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    's' -> out.append(' ')
                    ':' -> out.append(';')
                    '\\' -> out.append('\\')
                    'r' -> out.append('\r')
                    'n' -> out.append('\n')
                    else -> out.append(value[i + 1])
                }
                i += 2
            } else {
                if (c != '\\') out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** The `emotes` tag, `id:start-end,start-end/id:start-end`, as placed emotes. */
    fun placedEmotes(tag: String?): List<PlacedEmote> {
        if (tag.isNullOrEmpty()) return emptyList()
        return tag.split('/').flatMap { group ->
            val colon = group.indexOf(':')
            if (colon <= 0) return@flatMap emptyList()
            val id = group.substring(0, colon)
            group.substring(colon + 1).split(',').mapNotNull { range ->
                val dash = range.indexOf('-')
                val start = range.substring(0, dash.coerceAtLeast(0)).toIntOrNull()
                val end = range.substring(dash + 1).toIntOrNull()
                if (dash < 0 || start == null || end == null) null else PlacedEmote(id, start, end)
            }
        }
    }

    /**
     * What a line means for the chat on screen, or null when it means nothing to show (joins,
     * capability replies, our own pings).
     */
    fun event(
        line: Line,
        emotes: EmoteSet,
    ): LiveChatEvent? =
        when (line.command) {
            "PRIVMSG" -> message(line, emotes)?.let { LiveChatEvent.Message(it, line.tags["user-id"]) }
            "USERNOTICE" -> notice(line, emotes)?.let { LiveChatEvent.Message(it, line.tags["user-id"]) }
            "CLEARMSG" -> line.tags["target-msg-id"]?.let { LiveChatEvent.Deleted(it) }
            "CLEARCHAT" -> line.tags["target-user-id"]?.let { LiveChatEvent.UserCleared(it) } ?: LiveChatEvent.Cleared
            else -> null
        }

    private fun message(
        line: Line,
        emotes: EmoteSet,
    ): LiveLine? {
        var text = line.trailing ?: return null
        val action = text.startsWith("\u0001ACTION ") && text.endsWith('\u0001')
        if (action) text = text.removePrefix("\u0001ACTION ").removeSuffix("\u0001")
        val badges = badges(line.tags["badges"])
        return LiveLine(
            id = line.tags["id"] ?: return null,
            author = author(line),
            authorArgb = hexColor(line.tags["color"]),
            text = text,
            pieces = ChatText.pieces(text, emotes, placedEmotes(line.tags["emotes"])),
            isOwner = "broadcaster" in badges,
            isModerator = "moderator" in badges || line.tags["mod"] == "1",
            isSubscriber = "subscriber" in badges || "founder" in badges || line.tags["subscriber"] == "1",
            isAction = action,
        )
    }

    /** Subs, gift subs, raids and the like: Twitch writes the sentence itself in `system-msg`. */
    private fun notice(
        line: Line,
        emotes: EmoteSet,
    ): LiveLine? {
        val system = line.tags["system-msg"]?.takeIf { it.isNotBlank() } ?: return null
        val said = line.trailing?.takeIf { line.params.size > 1 }
        return LiveLine(
            id = line.tags["id"] ?: return null,
            author = author(line),
            authorArgb = hexColor(line.tags["color"]),
            text = said.orEmpty(),
            pieces = said?.let { ChatText.pieces(it, emotes, placedEmotes(line.tags["emotes"])) }.orEmpty(),
            notice = system,
        )
    }

    private fun author(line: Line): String =
        line.tags["display-name"]?.takeIf { it.isNotBlank() }
            ?: line.tags["login"]
            ?: line.prefix?.substringBefore('!')
            ?: "?"

    private fun badges(tag: String?): Set<String> =
        if (tag.isNullOrEmpty()) emptySet() else tag.split(',').map { it.substringBefore('/') }.toSet()
}
