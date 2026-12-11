package io.github.aedev.flow.data.podcasts

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds

/** A podcast feed episode's audio file, played from its own address rather than looked up on YouTube. */
object PodcastAudio {
    private val YOUTUBE_HOST = Regex("""^https?://(?:[\w-]+\.)*(?:youtube\.com|youtu\.be)(?:[/:?#]|$)""", RegexOption.IGNORE_CASE)

    fun isFeedAudio(url: String): Boolean {
        val trimmed = url.trim()
        val isWeb = trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)
        return isWeb && !YOUTUBE_HOST.containsMatchIn(trimmed)
    }

    /**
     * Fork: whether [track] is a feed episode, whose [MusicTrack.sourceUrl] is its audio file. A
     * SoundCloud or Bandcamp song keeps its page there instead, so it is a song, never an episode.
     */
    fun isFeedEpisode(track: MusicTrack): Boolean = !ExternalMusicIds.isExternal(track.videoId) && isFeedAudio(track.sourceUrl)
}
