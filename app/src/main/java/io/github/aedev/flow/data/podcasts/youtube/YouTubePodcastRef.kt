package io.github.aedev.flow.data.podcasts.youtube

import io.github.aedev.flow.utils.YouTubeLink
import io.github.aedev.flow.utils.parseYouTubeLink
import io.github.aedev.flow.utils.youTubeBrowseLink

/** A YouTube playlist, album or channel used as a podcast feed. [id] is the stable YouTube id. */
internal data class YouTubePodcastRef(
    val kind: Kind,
    val id: String,
) {
    enum class Kind {
        PLAYLIST,
        ALBUM,
        CHANNEL,
    }

    /** A key for PodcastStore's existing feedUrl field; no extra field or schema is needed. */
    val key: String get() = "$KEY_PREFIX:${kind.name.lowercase()}:$id"

    companion object {
        private const val KEY_PREFIX = "youtube"
        private const val CHANNEL_ID_LENGTH = 24
        private val ID = Regex("""[A-Za-z0-9_-]{2,}""")

        fun fromKey(key: String): YouTubePodcastRef? {
            val parts = key.trim().split(':')
            if (parts.size != 3 || !parts[0].equals(KEY_PREFIX, ignoreCase = true)) return null
            val kind = runCatching { Kind.valueOf(parts[1].uppercase()) }.getOrNull() ?: return null
            val id = parts[2].takeIf(ID::matches) ?: return null
            return YouTubePodcastRef(kind, id)
        }

        /** Accepts a YouTube URL, a bare id, or a key previously stored in PodcastStore. */
        fun parse(input: String): YouTubePodcastRef? {
            val text = input.trim().takeIf(String::isNotBlank) ?: return null
            if (text.startsWith("$KEY_PREFIX:", ignoreCase = true)) return fromKey(text)
            return when (val link = parseYouTubeLink(text)) {
                is YouTubeLink.Playlist -> YouTubePodcastRef(Kind.PLAYLIST, link.id)
                is YouTubeLink.Video -> link.playlistId?.let { YouTubePodcastRef(Kind.PLAYLIST, it) }
                is YouTubeLink.Album -> YouTubePodcastRef(Kind.ALBUM, link.browseId)
                is YouTubeLink.Channel -> YouTubePodcastRef(Kind.CHANNEL, link.id)
                else -> fromBrowseId(text) ?: fromBareId(text)
            }
        }

        private fun fromBrowseId(value: String): YouTubePodcastRef? =
            when (val link = youTubeBrowseLink(value)) {
                is YouTubeLink.Channel -> YouTubePodcastRef(Kind.CHANNEL, link.id)
                is YouTubeLink.Album -> YouTubePodcastRef(Kind.ALBUM, link.browseId)
                is YouTubeLink.Playlist -> YouTubePodcastRef(Kind.PLAYLIST, link.id)
                else -> null
            }

        private fun fromBareId(value: String): YouTubePodcastRef? {
            if (!ID.matches(value)) return null
            return when {
                value.startsWith("UC") && value.length == CHANNEL_ID_LENGTH -> YouTubePodcastRef(Kind.CHANNEL, value)

                value.startsWith("MPREb_") ||
                    value.startsWith("FEmusic_") ||
                    value.startsWith("OLAK") ||
                    value.startsWith("FMDM") -> YouTubePodcastRef(Kind.ALBUM, value)

                value.startsWith("VL") -> YouTubePodcastRef(Kind.PLAYLIST, value.removePrefix("VL"))

                value.startsWith("MPSP") -> YouTubePodcastRef(Kind.PLAYLIST, value.removePrefix("MPSP"))

                listOf("PL", "UU", "LL", "FL", "RD").any(value::startsWith) -> YouTubePodcastRef(Kind.PLAYLIST, value)

                else -> null
            }
        }
    }
}
