package io.github.aedev.flow.data.localmedia

import androidx.compose.runtime.Immutable

/**
 * What a local row's cover loads, keyed so each picture is read and decoded once. Songs on a tagged
 * album share their album's artwork, so a list of its tracks loads one picture. A song filed under
 * its folder's name, which MediaStore gives untagged songs, keeps its own file's picture (#807).
 * [uris] are the songs to look in, in album order.
 */
@Immutable
data class LocalArtwork(
    val key: String,
    val uris: List<String>,
) {
    companion object {
        /** The album's artwork: its first few songs with a URI, in album order. Null when none has one. */
        internal fun ofAlbum(
            albumKey: String,
            songs: List<LocalSong>,
        ): LocalArtwork? =
            songs
                .asSequence()
                .mapNotNull { it.artworkUri?.takeIf(String::isNotBlank) }
                .take(MAX_ALBUM_ARTWORK_SONGS)
                .toList()
                .takeIf { it.isNotEmpty() }
                ?.let { LocalArtwork(ALBUM_ARTWORK_PREFIX + albumKey, it) }

        /** One song's own artwork. Null when it has no URI. */
        internal fun ofSong(song: LocalSong): LocalArtwork? =
            song.artworkUri?.takeIf(String::isNotBlank)?.let { LocalArtwork(SONG_ARTWORK_PREFIX + song.item.id, listOf(it)) }
    }
}

/** How many of an album's songs are looked in for its picture; the first big enough wins. */
internal const val MAX_ALBUM_ARTWORK_SONGS = 4
private const val ALBUM_ARTWORK_PREFIX = "album:"
private const val SONG_ARTWORK_PREFIX = "song:"

/**
 * The first of [covers] whose short side reaches [targetPx], reading no further; failing that the one
 * with the longest short side. A cover whose size can't be read is skipped.
 */
internal fun <T> largestCover(
    covers: Sequence<T>,
    targetPx: Int,
    shortSide: (T) -> Int,
): T? {
    var best: T? = null
    var bestSide = 0
    for (cover in covers) {
        val side = shortSide(cover)
        if (side >= targetPx) return cover
        if (side > bestSide) {
            best = cover
            bestSide = side
        }
    }
    return best
}

/** The side to load a cover at: the drawn size's longer side, never above [capPx]. */
internal fun localArtworkTargetPx(
    widthPx: Int,
    heightPx: Int,
    capPx: Int,
): Int = minOf(maxOf(widthPx, heightPx), capPx).coerceAtLeast(1)
