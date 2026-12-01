package io.github.aedev.flow.data.recognition.odesli

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class LinkPlatform(
    val key: String,
) {
    SPOTIFY("spotify"),
    APPLE_MUSIC("appleMusic"),
    YOUTUBE_MUSIC("youtubeMusic"),
    YOUTUBE("youtube"),
    DEEZER("deezer"),
    TIDAL("tidal"),
    SOUNDCLOUD("soundcloud"),
    AMAZON_MUSIC("amazonMusic"),
    SONG_LINK("songLink"),
}

data class ServiceLink(
    val platform: LinkPlatform,
    val url: String,
)

data class OdesliLinks(
    val links: List<ServiceLink>,
    val youtubeVideoId: String?,
)

@Serializable
data class OdesliResponseJson(
    val pageUrl: String? = null,
    @SerialName("linksByPlatform") val linksByPlatform: Map<String, OdesliLinkJson> = emptyMap(),
)

@Serializable
data class OdesliLinkJson(
    val url: String,
)

/** Maps the platforms we show, in a stable order, and derives the YouTube id from the same response. */
fun OdesliResponseJson.toLinks(): OdesliLinks {
    val links = ArrayList<ServiceLink>()
    for (platform in LinkPlatform.entries) {
        if (platform == LinkPlatform.SONG_LINK) continue
        val url = linksByPlatform[platform.key]?.url ?: continue
        links.add(ServiceLink(platform, url))
    }
    pageUrl?.takeIf { it.isNotBlank() }?.let { links.add(ServiceLink(LinkPlatform.SONG_LINK, it)) }
    val videoId =
        links.firstNotNullOfOrNull { link ->
            when (link.platform) {
                LinkPlatform.YOUTUBE_MUSIC,
                LinkPlatform.YOUTUBE,
                -> youtubeVideoId(link.url)

                else -> null
            }
        }
    return OdesliLinks(links, videoId)
}

/** Accepts the three URL shapes song.link returns for YouTube and YouTube Music. */
fun youtubeVideoId(url: String): String? =
    when {
        url.contains("youtu.be/") -> {
            url.substringAfter("youtu.be/").substringBefore("?").substringBefore("/")
        }

        url.contains("watch?v=") -> {
            url.substringAfter("watch?v=").substringBefore("&").substringBefore("#")
        }

        else -> {
            null
        }
    }.takeIf { it?.length == 11 }
