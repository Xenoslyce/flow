package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.utils.foldForSearch
import kotlin.random.Random

/**
 * Radio from the songs on the device, the way a music app with no catalog does it: the seed's
 * album, its artist, then the genres its files are tagged with. A seed from YouTube or elsewhere
 * takes its genres from the files of the same artist, when there are any. Each group is shuffled,
 * and the groups take turns (two artist or album songs to one genre song) so a long album does
 * not play front to back. A file that is one of Flow's own downloads ([downloadOf] names the
 * song it came from) is picked as that song, so it plays, and is liked, as the one song it is.
 */
internal object FileRadio {
    fun around(
        seed: MusicTrack,
        files: List<LocalMediaItem>,
        limit: Int,
        random: Random = Random.Default,
        downloadOf: (LocalMediaItem) -> MusicTrack? = { null },
    ): List<RadioPick> {
        if (files.isEmpty() || limit <= 0) return emptyList()
        val isSeed = { file: LocalMediaItem -> file.mediaId == seed.videoId || downloadOf(file)?.videoId == seed.videoId }
        val seedFile = files.firstOrNull(isSeed)
        val artist = seedFile?.let { it.artist.ifBlank { it.albumArtist } } ?: seed.artist
        val album = (seedFile?.album ?: seed.album).fold()
        // Files repeat their artists and genres, so each is read once per batch.
        val credits = SongIdentity.Batch()
        val seedCredit = credits.credit(artist)
        val genresOf = Genres()
        val byArtist = files.filter { !isSeed(it) && artist.isNotBlank() && sharesArtist(it, seedCredit, credits) }
        val genres =
            (seedFile?.let(genresOf::of) ?: byArtist.flatMap(genresOf::of))
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(MAX_GENRES)
                .map { it.key }
                .toSet()
        val (sameAlbum, sameArtist) = byArtist.partition { album.isNotEmpty() && it.album.fold() == album }
        val artistIds = byArtist.mapTo(HashSet()) { it.id }
        val sameGenre =
            if (genres.isEmpty()) {
                emptyList()
            } else {
                files.filter { !isSeed(it) && it.id !in artistIds && genresOf.of(it).any(genres::contains) }
            }
        val pick = { file: LocalMediaItem, signal: RadioSignal, about: String ->
            val download = downloadOf(file)
            RadioPick(
                download ?: file.toMusicTrack(),
                RadioWhy(RadioLane.FILES, signal, about, fromDownload = download != null),
                file.genre,
            )
        }
        // Each group is shuffled whole, but no more than [limit] of a group can reach the batch.
        val albumPicks = sameAlbum.shuffled(random).take(limit).map { pick(it, RadioSignal.SAME_ALBUM, it.album) }
        val near = albumPicks + sameArtist.shuffled(random).take(limit).map { pick(it, RadioSignal.SAME_ARTIST, artist) }
        val wide =
            sameGenre.shuffled(random).take(limit).map { file ->
                pick(
                    file,
                    RadioSignal.SAME_GENRE,
                    file.genre
                        .split(*GENRE_SPLIT)
                        .map(String::trim)
                        .firstOrNull { it.fold() in genres } ?: file.genre,
                )
            }
        // The album and the artist share their turns, so the album leads but does not take over.
        val nearMixed = interleave(albumPicks.size, near, ratio = 1)
        return interleave(nearMixed.size, nearMixed + wide, ratio = NEAR_PER_WIDE).take(limit)
    }

    /** [list]'s first [split] items and the rest, merged [ratio] from the first to one from the rest. */
    private fun <T> interleave(
        split: Int,
        list: List<T>,
        ratio: Int,
    ): List<T> {
        val first = ArrayDeque(list.take(split))
        val rest = ArrayDeque(list.drop(split))
        val out = ArrayList<T>(list.size)
        while (first.isNotEmpty() || rest.isNotEmpty()) {
            repeat(ratio) { first.removeFirstOrNull()?.let(out::add) }
            rest.removeFirstOrNull()?.let(out::add)
        }
        return out
    }

    private fun sharesArtist(
        file: LocalMediaItem,
        artist: SongIdentity.Credit,
        credits: SongIdentity.Batch,
    ): Boolean =
        SongIdentity.sameArtist(credits.credit(file.artist), artist) ||
            SongIdentity.sameArtist(credits.credit(file.albumArtist), artist) ||
            file.credits.any { SongIdentity.sameArtist(credits.credit(it), artist) }

    /** A file's genres as tagged, folded; one tag line is split once however many files carry it. */
    private class Genres {
        private val byTag = HashMap<String, List<String>>()

        fun of(file: LocalMediaItem): List<String> =
            byTag.getOrPut(file.genre) {
                file.genre
                    .split(*GENRE_SPLIT)
                    .map { it.fold() }
                    .filter { it.isNotEmpty() }
            }
    }

    private fun String.fold(): String = foldForSearch().trim()

    private val GENRE_SPLIT = arrayOf(";", "/", ",", "\u0000")
    private const val MAX_GENRES = 3
    private const val NEAR_PER_WIDE = 2
}
