package io.github.aedev.flow.data.live

/** One emote a chat word can turn into: its picture and how wide it is next to its height. */
data class ChatEmote(
    val name: String,
    val url: String,
    val aspect: Float = 1f,
)

/** A run of plain chat text, or one emote when [emote] is set (then [text] is the emote's word). */
data class ChatPiece(
    val text: String,
    val emote: ChatEmote? = null,
)

/**
 * The emotes a channel's chat understands, by the exact word that shows them. Built from the
 * channel's own sets first, then the global ones, so a channel's emote wins over a global emote with
 * the same name, as it does in 7TV's, BTTV's and FFZ's own extensions.
 */
class EmoteSet private constructor(
    private val byName: Map<String, ChatEmote>,
) {
    val size: Int get() = byName.size

    operator fun get(word: String): ChatEmote? = byName[word]

    companion object {
        val EMPTY = EmoteSet(emptyMap())

        /** [lists] in priority order: an earlier list keeps a name a later list repeats. */
        fun of(vararg lists: List<ChatEmote>): EmoteSet {
            val map = LinkedHashMap<String, ChatEmote>()
            for (list in lists) for (emote in list) map.putIfAbsent(emote.name, emote)
            return EmoteSet(map)
        }
    }
}

/** A Twitch emote the server placed itself, by code point position in the message (the `emotes` tag). */
data class PlacedEmote(
    val id: String,
    val start: Int,
    val endInclusive: Int,
)

/** Splits chat text into plain text and emote pictures. Pure, so the tests read the same text the app does. */
object ChatText {
    /** Twitch's own emote picture, dark theme, double size. */
    fun twitchEmoteUrl(id: String): String = "https://static-cdn.jtvnw.net/emoticons/v2/$id/default/dark/2.0"

    /**
     * [placed] emotes go where Twitch said, counted in code points as Twitch counts them; every other
     * word is looked up in [emotes]. Words are split on spaces only, the way the emote extensions do.
     */
    fun pieces(
        text: String,
        emotes: EmoteSet,
        placed: List<PlacedEmote> = emptyList(),
    ): List<ChatPiece> {
        if (placed.isEmpty()) return words(text, emotes, Builder()).build()
        val points = text.codePoints().toArray()
        val out = Builder()
        var cursor = 0
        for (emote in placed.sortedBy { it.start }) {
            if (emote.start < cursor || emote.endInclusive >= points.size || emote.endInclusive < emote.start) continue
            words(String(points, cursor, emote.start - cursor), emotes, out)
            val name = String(points, emote.start, emote.endInclusive - emote.start + 1)
            out.emote(ChatEmote(name, twitchEmoteUrl(emote.id)))
            cursor = emote.endInclusive + 1
        }
        words(String(points, cursor, points.size - cursor), emotes, out)
        return out.build()
    }

    private fun words(
        text: String,
        emotes: EmoteSet,
        out: Builder,
    ): Builder {
        if (text.isEmpty()) return out
        if (emotes.size == 0) return out.text(text)
        var start = 0
        while (start < text.length) {
            val space = text.indexOf(' ', start)
            val end = if (space < 0) text.length else space
            val word = text.substring(start, end)
            val emote = if (word.isEmpty()) null else emotes[word]
            if (emote != null) out.emote(emote) else out.text(word)
            if (space < 0) break
            out.text(" ")
            start = space + 1
        }
        return out
    }

    /** Joins neighbouring text so a long message stays a handful of segments. */
    private class Builder {
        private val segments = ArrayList<ChatPiece>()
        private val pending = StringBuilder()

        fun text(value: String) = apply { pending.append(value) }

        fun emote(emote: ChatEmote) =
            apply {
                flush()
                segments += ChatPiece(emote.name, emote)
            }

        fun build(): List<ChatPiece> {
            flush()
            return segments
        }

        private fun flush() {
            if (pending.isNotEmpty()) segments += ChatPiece(pending.toString())
            pending.clear()
        }
    }
}
