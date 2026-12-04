package io.github.aedev.flow.data.playlist.importcsv

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.music.model.MusicItemType
import io.github.aedev.flow.data.music.model.MusicTrack
import java.text.Normalizer

/**
 * Picks the search result that is the exported song. Exports carry no video id, so a row only
 * becomes playable once a result's title and artist both match it; anything less is left out.
 */
internal object CsvTrackMatcher {
    private val MARKS = Regex("""\p{M}+""")
    private val ARTIST_SEPARATOR = Regex("""\s*(?:,|;|&|\bfeat\.?|\bft\.?|\bfeaturing)\s*""", RegexOption.IGNORE_CASE)

    fun query(track: ImportedPlaylistTrack): String = "${track.artist} ${track.title}".trim()

    fun bestMatch(
        track: ImportedPlaylistTrack,
        candidates: List<MusicTrack>,
    ): MusicTrack? =
        candidates
            .mapNotNull { candidate -> score(track, candidate)?.let { candidate to it } }
            .maxByOrNull { it.second }
            ?.first

    /** Null when [candidate] is not the song; higher is a closer match. */
    internal fun score(
        track: ImportedPlaylistTrack,
        candidate: MusicTrack,
    ): Int? {
        if (candidate.videoId.isBlank() || candidate.itemType != MusicItemType.SONG) return null
        val wanted = key(track.title)
        val got = key(candidate.title)
        if (wanted.isEmpty() || got.isEmpty() || !(got.contains(wanted) || wanted.contains(got))) return null
        val artist =
            key(
                track.artist
                    .split(ARTIST_SEPARATOR)
                    .firstOrNull()
                    .orEmpty(),
            )
        val candidateArtists = key(candidate.artist + candidate.artists.joinToString("") { it.name })
        if (artist.isEmpty() || !candidateArtists.contains(artist)) return null
        var score = 0
        if (got == wanted) score += 2
        // The album track over its music video, which often carries an intro or skit.
        if (!candidate.isVideoSong) score += 1
        return score
    }

    /** Letters and digits only, lowercased and without accents, so punctuation and spacing never decide a match. */
    private fun key(text: String): String =
        Normalizer
            .normalize(text, Normalizer.Form.NFD)
            .replace(MARKS, "")
            .lowercase()
            .filter(Char::isLetterOrDigit)
}

/** A matched song as the playlist tables store it. */
internal fun MusicTrack.toImportedVideo(): Video =
    Video(
        id = videoId,
        title = title,
        channelName = artist,
        channelId = channelId,
        thumbnailUrl = thumbnailUrl,
        duration = duration,
        viewCount = 0L,
        uploadDate = "",
        description = album,
        isMusic = true,
    )
