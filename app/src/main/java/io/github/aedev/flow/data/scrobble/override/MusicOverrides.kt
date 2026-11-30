package io.github.aedev.flow.data.scrobble.override

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Videos and channels the viewer marked "treat as music". A listen of a marked item scrobbles like a
 * song even where Flow plays it as a video: in the video player, or as a video-list item in the music
 * player (#1657). Nothing else changes, so the taste engines and watch history read it as before.
 *
 * Stored as one JSON string under [KEY] so backup and settings sync carry it unchanged. The desktop
 * app writes the same shape under the same canonical key.
 */
@Serializable
data class MusicOverrides(
    val v: Int = VERSION,
    val videos: List<MarkedVideo> = emptyList(),
    val channels: List<MarkedChannel> = emptyList(),
) {
    /** [title] and [channel] only label the entry in the settings list. */
    @Serializable
    data class MarkedVideo(
        val id: String,
        val title: String = "",
        val channel: String = "",
    )

    @Serializable
    data class MarkedChannel(
        val id: String,
        val name: String = "",
    )

    private val videoIds by lazy { videos.mapTo(HashSet()) { it.id } }
    private val channelIds by lazy { channels.mapTo(HashSet()) { it.id } }

    val isEmpty: Boolean get() = videos.isEmpty() && channels.isEmpty()

    fun marksVideo(videoId: String): Boolean = videoId.isNotBlank() && videoId in videoIds

    fun marksChannel(channelId: String?): Boolean = !channelId.isNullOrBlank() && channelId in channelIds

    fun marks(
        videoId: String,
        channelId: String?,
    ): Boolean = marksVideo(videoId) || marksChannel(channelId)

    /** Newest last; the oldest marks drop off past [MAX_VIDEOS]. */
    fun withVideo(
        video: MarkedVideo,
        marked: Boolean,
    ): MusicOverrides {
        if (video.id.isBlank()) return this
        val others = videos.filterNot { it.id == video.id }
        return copy(videos = if (marked) (others + video).takeLast(MAX_VIDEOS) else others)
    }

    fun withChannel(
        channel: MarkedChannel,
        marked: Boolean,
    ): MusicOverrides {
        if (channel.id.isBlank()) return this
        val others = channels.filterNot { it.id == channel.id }
        return copy(channels = if (marked) (others + channel).takeLast(MAX_CHANNELS) else others)
    }

    companion object {
        const val VERSION = 1

        /** The preference key, and the canonical settings-sync key both apps share. */
        const val KEY = "music_overrides"

        const val MAX_VIDEOS = 2000
        const val MAX_CHANNELS = 500

        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        /** Empty for a missing, blank or unreadable value, so a bad sync record never breaks playback. */
        fun decode(raw: String?): MusicOverrides {
            if (raw.isNullOrBlank()) return MusicOverrides()
            val decoded = runCatching { json.decodeFromString(serializer(), raw) }.getOrNull() ?: return MusicOverrides()
            return decoded.copy(
                videos = decoded.videos.filter { it.id.isNotBlank() }.distinctBy { it.id },
                channels = decoded.channels.filter { it.id.isNotBlank() }.distinctBy { it.id },
            )
        }

        fun encode(overrides: MusicOverrides): String = json.encodeToString(serializer(), overrides.copy(v = VERSION))
    }
}
