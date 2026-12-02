package io.github.aedev.flow.data.scrobble.detect

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.innertube.models.response.PlayerResponse
import io.github.aedev.flow.innertube.pages.ChannelBadge

private const val CATEGORY_MUSIC = "Music"
private const val MUSIC_VIDEO_TYPE_PREFIX = "MUSIC_VIDEO_TYPE_"
private const val MUSIC_VIDEO_TYPE_PODCAST_EPISODE = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"
private const val TOPIC_SUFFIX = " - Topic"
private const val OFFICIAL_ARTIST_BADGE = "official artist"

/** A dash with spaces, the shape every "Artist - Title" upload uses. */
private val SPLIT = Regex("""\S\s+[-–—]\s+\S""")
private val SPACES = Regex("""\s+""")
private val VEVO = Regex("""\bvevo\b""", RegexOption.IGNORE_CASE)

/** "Episode" only counts as a non-song marker when a number follows it. */
private val NO_SONG =
    Regex(
        """\b(?:podcast(?:s|er|ers)?|full\s+episode|ep(?:isode)?\.?\s*#?\d+|live\s*stream|livestream|""" +
            """vlog(?:s|ger|gers)?|q\s*&\s*a|trailer|behind\s+the\s+scenes|commentary|tutorial|how\s+to|""" +
            """interview|reaction\s+(?:video|to)|clip\s+compilation)\b""",
        RegexOption.IGNORE_CASE,
    )

/** The Last.fm junk shape: an "artist" that is really a view count or a whole video title. */
private val VIEW_COUNT = Regex("""\b\d[\d.,]*\s*[kmb]?\s*views?\b""", RegexOption.IGNORE_CASE)

/** Tags that describe an upload as a song, not the video around it. */
private val MUSIC_TAG =
    Regex(
        """(?:official\s*(?:music\s*)?(?:video|audio|visuali[sz]er|mv|m/v|lyric\s*video)|official\s+lyrics?|""" +
            """lyrics?\s+video|\blyrics?\b|visuali[sz]er|no\s+cover\s+art|\bm/?v\b|""" +
            """prod(?:uced)?\.?\s+(?:by\s+)?\w+|feat\.?\s+\w+|remix|remaster(?:ed)?|acoustic|""" +
            """live\s+(?:at|from|version|ver\.))""",
        RegexOption.IGNORE_CASE,
    )

/** Bare quality tags only count as music signals inside brackets. */
private val UPLOAD_TAG = Regex("""[\[(]\s*(?:hd|hq|4k|8k)\s*[\])]""", RegexOption.IGNORE_CASE)

/** Google's own watch-page and Innertube signals, independent of title spelling. */
internal object GoogleMusicSignals {
    fun musicCategory(
        video: Video?,
        player: PlayerResponse?,
    ): Boolean =
        video?.category.equals(CATEGORY_MUSIC, ignoreCase = true) ||
            player
                ?.microformat
                ?.playerMicroformatRenderer
                ?.category
                .equals(CATEGORY_MUSIC, ignoreCase = true)

    /** Every music video type is a song except the one YouTube uses for podcast episodes. */
    fun songVideoType(player: PlayerResponse?): Boolean {
        val type = player?.videoDetails?.musicVideoType ?: return false
        return type.startsWith(MUSIC_VIDEO_TYPE_PREFIX) && type != MUSIC_VIDEO_TYPE_PODCAST_EPISODE
    }

    fun podcastVideoType(player: PlayerResponse?): Boolean = player?.videoDetails?.musicVideoType == MUSIC_VIDEO_TYPE_PODCAST_EPISODE

    /** The note beside a channel name, when the watch page supplied it. */
    fun artistBadge(
        badge: ChannelBadge?,
        video: Video?,
    ): Boolean =
        badge == ChannelBadge.ARTIST ||
            video?.badges?.any { it.contains(OFFICIAL_ARTIST_BADGE, ignoreCase = true) } == true

    /**
     * Auto-generated "Artist - Topic" and VEVO channels are a strong music hint, but yt-dlp's
     * warning holds: this text varies and is never used as the artist of a scrobble.
     */
    fun topicChannel(channel: String): Boolean {
        val value = channel.squash()
        return value.endsWith(TOPIC_SUFFIX, ignoreCase = true) || VEVO.containsMatchIn(value)
    }
}

/** Last.fm-style patterns applied to the metadata the video player already has. */
internal object LastFmSignals {
    fun noSong(
        track: MusicTrack,
        video: Video?,
    ): Boolean =
        NO_SONG.containsMatchIn(track.title) ||
            NO_SONG.containsMatchIn(track.artist) ||
            video?.tags?.any(NO_SONG::containsMatchIn) == true ||
            video?.description?.let(NO_SONG::containsMatchIn) == true

    fun viewCountArtist(track: MusicTrack): Boolean = VIEW_COUNT.containsMatchIn(track.artist)

    fun fullTitleArtist(track: MusicTrack): Boolean {
        val artist = track.artist.squash()
        val title = track.title.squash()
        return artist.length >= 3 && artist.equals(title, ignoreCase = true)
    }

    fun officialMusicTag(
        track: MusicTrack,
        video: Video?,
    ): Boolean = MUSIC_TAG.containsMatchIn(track.title) || video?.tags?.any(MUSIC_TAG::containsMatchIn) == true

    fun uploadTag(track: MusicTrack): Boolean = UPLOAD_TAG.containsMatchIn(track.title)

    /** The credit on the left of an "Artist - Title" upload; null when there is no usable split. */
    fun splitArtist(track: MusicTrack): String? {
        val match = SPLIT.find(track.title) ?: return null
        val credit = track.title.substring(0, match.range.first).squash()
        val song = track.title.substring(match.range.last + 1).squash()
        return credit.takeIf { it.isNotEmpty() && song.isNotEmpty() && !NO_SONG.containsMatchIn(it) }
    }

    /** Confirms the credit is the uploading channel, with or without its " - Topic" suffix. */
    fun channelMatchesCredit(
        track: MusicTrack,
        credit: String,
    ): Boolean {
        val channel = track.artist.squash().removeSuffix(TOPIC_SUFFIX)
        return channel.equals(credit.squash(), ignoreCase = true)
    }
}

private fun String.squash(): String = SPACES.replace(this, " ").trim()
