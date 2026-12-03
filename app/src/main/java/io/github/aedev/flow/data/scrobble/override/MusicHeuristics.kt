package io.github.aedev.flow.data.scrobble.override

import io.github.aedev.flow.data.model.Video

/**
 * Conservative "is this video a song?" detection for the video player.
 *
 * Used only to offer an optional "scrobble as music?" prompt — a false positive just shows a
 * question the viewer can dismiss, and a false negative leaves the existing manual "Treat as
 * music" switches in the quick actions sheet available. Nothing here changes how a video plays.
 */
object MusicHeuristics {
    private val TOPIC_SUFFIX = " - topic"
    private val MUSIC_CHANNEL_WORDS = listOf(" - topic", "vevo", "official music", "music channel")
    private val MUSIC_TITLE_PHRASES =
        listOf(
            "official music video",
            "official audio",
            "official song",
            "official lyric video",
            "official visualizer",
            " - topic",
        )

    /** A channel named after a view count is never an artist (Last.fm cleanup, §4). */
    private val VIEW_COUNT = Regex("""(?i)^\s*\d+(?:[.,]\d+)?\s*[kmb]?\s+views?\s*$""")

    /** "episode" only counts when followed by a number, so "Episode 12" is junk but "Epilogue" is not. */
    private val EPISODE = Regex("""(?i)\bepisodes?\s*#?\s*\d+""")
    private val NON_SONG_TITLE =
        Regex("""(?i)\b(podcast|full\s+stream|livestream|vlog|content\s+cop|commentary|trailer|reaction)\b""")

    /**
     * True when [video] looks like a music track. Shorts, live streams and local files are never
     * auto-detected: a Short is not a listen, and a local file has no channel to learn from.
     */
    fun looksLikeMusicVideo(video: Video): Boolean {
        if (video.isShort || video.isLive) return false
        if (video.id.isBlank()) return false
        if (looksLikeNonSong(video)) return false
        // YouTube's own music/topic designation is the strongest free signal.
        if (video.isMusic) return true
        // The creator-declared category ("Music") is read from the player response.
        if (video.category?.trim()?.equals("music", ignoreCase = true) == true) return true

        val channel = video.channelName.lowercase().trim()
        val title = video.title.lowercase().trim()
        if (channel.isEmpty() && title.isEmpty()) return false

        if (channelHasMusicDesignator(channel)) return true
        return MUSIC_TITLE_PHRASES.any(title::contains)
    }

    /**
     * Things the Last.fm cleanup found were never songs: view-count "artists", numbered episodes,
     * podcasts, streams, vlogs and commentary. Used both to suppress the prompt and to keep a
     * false-positive music signal (e.g. a VEVO channel hosting a trailer) from firing.
     */
    fun looksLikeNonSong(video: Video): Boolean {
        if (VIEW_COUNT.matches(video.channelName.trim())) return true
        val title = video.title.lowercase().trim()
        return EPISODE.containsMatchIn(title) || NON_SONG_TITLE.containsMatchIn(title)
    }

    private fun channelHasMusicDesignator(channel: String): Boolean {
        if (channel.endsWith(TOPIC_SUFFIX)) return true
        return MUSIC_CHANNEL_WORDS.any(channel::contains)
    }
}
