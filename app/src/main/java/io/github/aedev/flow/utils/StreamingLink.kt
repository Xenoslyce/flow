package io.github.aedev.flow.utils

import java.net.URI

/**
 * A song or album link from Spotify, Apple Music or Deezer, cut down to what names the item: no
 * share or tracking parameters. [isShort] marks a redirect link that has to be followed first.
 */
data class StreamingLink(
    val url: String,
    val isShort: Boolean = false,
)

private val URL_IN_TEXT = Regex("""https?://[^\s<>"]+""")
private val SPOTIFY_ID = Regex("[A-Za-z0-9]{22}")
private val DIGITS = Regex("\\d+")
private val SHORT_HOSTS = setOf("spotify.link", "deezer.page.link", "link.deezer.com")
private val ITEM_KINDS = setOf("track", "album")

/** The first Spotify, Apple Music or Deezer song or album link in [text], or null. */
fun parseStreamingLink(text: String): StreamingLink? {
    val raw = URL_IN_TEXT.find(text)?.value?.trimEnd('.', ',', ')', '!', '?') ?: return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
    val segments =
        uri.path
            .orEmpty()
            .split('/')
            .filter(String::isNotEmpty)
    return when (host) {
        in SHORT_HOSTS -> {
            segments.takeIf { it.isNotEmpty() }?.let {
                StreamingLink(
                    "https://$host/${it.joinToString("/")}",
                    isShort = true,
                )
            }
        }

        "open.spotify.com" -> {
            spotify(segments)
        }

        "music.apple.com" -> {
            appleMusic(segments, uri.rawQuery)
        }

        "deezer.com" -> {
            deezer(segments)
        }

        else -> {
            null
        }
    }
}

/** open.spotify.com/track/ID, also under an intl-xx language segment. */
private fun spotify(segments: List<String>): StreamingLink? {
    val path = if (segments.firstOrNull()?.startsWith("intl-") == true) segments.drop(1) else segments
    val kind = path.getOrNull(0)?.takeIf { it in ITEM_KINDS } ?: return null
    val id = path.getOrNull(1)?.takeIf(SPOTIFY_ID::matches) ?: return null
    return StreamingLink("https://open.spotify.com/$kind/$id")
}

/** music.apple.com/cc/album/name/ID?i=SONG or music.apple.com/cc/song/name/ID; the i parameter picks the song. */
private fun appleMusic(
    segments: List<String>,
    query: String?,
): StreamingLink? {
    if (segments.none { it == "album" || it == "song" }) return null
    if (segments.lastOrNull()?.removePrefix("id")?.let(DIGITS::matches) != true) return null
    val song =
        query
            ?.split('&')
            ?.firstOrNull { it.startsWith("i=") }
            ?.removePrefix("i=")
            ?.takeIf(DIGITS::matches)
    return StreamingLink("https://music.apple.com/${segments.joinToString("/")}" + (song?.let { "?i=$it" } ?: ""))
}

/** deezer.com/track/ID, also under a language segment. */
private fun deezer(segments: List<String>): StreamingLink? {
    val kindAt = segments.indexOfFirst { it in ITEM_KINDS }.takeIf { it >= 0 } ?: return null
    val id = segments.getOrNull(kindAt + 1)?.takeIf(DIGITS::matches) ?: return null
    return StreamingLink("https://www.deezer.com/${segments[kindAt]}/$id")
}
