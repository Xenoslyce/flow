package io.github.aedev.flow.ui.screens.music

import io.github.aedev.flow.data.music.model.musicArtistKey
import io.github.aedev.flow.data.music.model.musicTitleKey
import io.github.aedev.flow.data.scrobble.override.MusicHeuristics
import io.github.aedev.flow.data.scrobble.override.VideoAsSong
import io.github.aedev.flow.innertube.models.Artist
import io.github.aedev.flow.innertube.models.SongItem
import io.github.aedev.flow.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_ATV
import io.github.aedev.flow.innertube.models.YTItem
import io.github.aedev.flow.utils.foldForSearch
import io.github.aedev.flow.utils.searchWords

/**
 * Songs YouTube Music's own catalog lacks. Some releases reach YouTube only as uploads, such as an
 * "Artist - Song (Audio)" re-upload of a track the label never delivered, so the Songs filter
 * never lists them while the Videos filter does. When no catalog song carries every word of the
 * query, the closest song-like uploads from the video results join the songs, read as artist and
 * song the way a scrobble reads them.
 */
internal object MusicSearchFill {
    const val MAX_FILLED = 3

    private val SONG_LENGTH = 60..600
    private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

    /** Takes that are not the song itself, kept out unless the query names them. */
    private val VARIANTS =
        listOf(
            "slowed",
            "sped up",
            "speed up",
            "nightcore",
            "8d",
            "karaoke",
            "instrumental",
            "cover",
            "reverb",
            "bass boosted",
            "chopped",
            "remix",
            "live",
            "piano",
            "type beat",
            "mashup",
            "loop",
            "acapella",
            "a cappella",
        )

    /** False when the catalog already has a song holding every word of [query]: no upload is worth waiting for. */
    fun needsFill(
        query: String,
        songs: List<YTItem>,
    ): Boolean {
        val words = query.searchWords()
        return words.isNotEmpty() && songs.filterIsInstance<SongItem>().none { !it.isVideoTrack && it.holdsAll(words) }
    }

    /** [songs] from the Songs filter, led by up to [MAX_FILLED] uploads from [videos] that it lacks. */
    fun withMissingSongs(
        query: String,
        songs: List<YTItem>,
        videos: List<YTItem>,
    ): List<YTItem> {
        val words = query.searchWords()
        if (words.isEmpty() || videos.isEmpty()) return songs
        val catalog = songs.filterIsInstance<SongItem>().filterNot { it.isVideoTrack }
        if (catalog.any { it.holdsAll(words) }) return songs

        val taken = catalog.mapTo(HashSet()) { it.songKey() }
        val queryText = query.asWords()
        val filled =
            videos
                .asSequence()
                .filterIsInstance<SongItem>()
                .filter { it.looksLikeSong(queryText) }
                .map(::asSong)
                // Matched as the song it plays, so a channel named after one song cannot pull in its others.
                .filter { it.holdsAll(words) && taken.add(it.songKey()) }
                .take(MAX_FILLED)
                .toList()
        return filled + songs
    }

    private fun SongItem.holdsAll(words: List<String>): Boolean {
        val text = (listOf(title) + artists.map { it.name }).joinToString(" ").foldForSearch()
        return words.all { it in text }
    }

    private fun SongItem.looksLikeSong(queryText: String): Boolean {
        if (isPodcastEpisode) return false
        val uploader = artists.firstOrNull()?.name?.takeIf(String::isNotBlank) ?: return false
        if (duration != null && duration !in SONG_LENGTH) return false
        if (MusicHeuristics.looksLikeNonSong(title, uploader)) return false
        val titleText = title.asWords()
        return VARIANTS.none { it.isWordIn(titleText) && !it.isWordIn(queryText) }
    }

    /** [upload] as a song: "Drake - Views (Audio)" on the channel "Drake - Views" is Views by Drake. */
    private fun asSong(upload: SongItem): SongItem {
        val uploader = upload.artists.first()
        val (artist, title) = VideoAsSong.artistAndTitle(uploader.name, upload.title)
        val artists =
            if (artist.isBlank() || musicArtistKey(artist) == musicArtistKey(uploader.name)) {
                upload.artists
            } else {
                // The uploader's id stays so the AI music list still recognises the channel.
                listOf(Artist(name = artist, id = uploader.id))
            }
        return upload.copy(title = title, artists = artists, musicVideoType = MUSIC_VIDEO_TYPE_ATV)
    }

    private fun SongItem.songKey(): String {
        val artist = artists.firstOrNull()?.name.orEmpty()
        return musicTitleKey(title, listOf(artist)) + "|" + musicArtistKey(artist)
    }

    private fun String.asWords(): String = " " + foldForSearch().replace(NON_WORD, " ").trim() + " "

    private fun String.isWordIn(text: String): Boolean = text.contains(" $this ")
}
