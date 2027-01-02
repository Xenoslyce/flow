package io.github.aedev.flow.player.radio

/**
 * Fork: the names Flow and Android show for a missing tag ("Unknown artist", "Unknown album", "<unknown>"). They say
 * nothing about a song, so a radio reason never echoes them and no source is searched for them. Since Jan 2, SoundCloud's
 * name for an account that never set one ("user-906753258") too: it names an uploader, not an artist.
 */
internal object RadioPlaceholders {
    private val NAMES =
        setOf(
            "unknown",
            "<unknown>",
            "unknown artist",
            "unknown album",
            "unknown title",
            "unknown genre",
            "untitled",
            "various artists",
        )

    private val SOUNDCLOUD_DEFAULT = Regex("""user[\s_-]?\d{5,}""")

    fun isPlaceholder(name: String): Boolean = name.trim().lowercase().let { it.isEmpty() || it in NAMES || SOUNDCLOUD_DEFAULT.matches(it) }
}
