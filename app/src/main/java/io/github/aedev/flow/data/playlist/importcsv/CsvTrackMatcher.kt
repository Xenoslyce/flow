package io.github.aedev.flow.data.playlist.importcsv

import io.github.aedev.flow.data.lyrics.LyricsMatching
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
        // Fork: "Creep" never takes "Creep (Live)" or a sped up copy, and a live row never takes the studio cut.
        if (!LyricsMatching.sameVersion(track.title, candidate.title)) return null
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

/**
 * Every exported row becomes a slot, in the export's order (ULTRA-037): a matched row plays its
 * copy; an unmatched row keeps its place as an unresolved stub carrying the row's own credit, so
 * the curator's sequence survives and the gap stays visible instead of closing up.
 */
internal fun csvSlots(
    tracks: List<ImportedPlaylistTrack>,
    matched: List<MusicTrack?>,
): List<Video> =
    tracks.mapIndexed { index, track ->
        matched.getOrNull(index)?.toImportedVideo() ?: track.toUnresolvedVideo(index)
    }

/** An unmatched row as the playlist tables store it: readable credit, nothing playable claimed. */
internal fun ImportedPlaylistTrack.toUnresolvedVideo(rowIndex: Int): Video =
    Video(
        id = "csv_unresolved_${rowIndex}_$importKey",
        title = title,
        channelName = artist,
        channelId = "",
        thumbnailUrl = "",
        duration = 0,
        viewCount = 0L,
        uploadDate = "",
        description = album,
        isMusic = true,
    )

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
