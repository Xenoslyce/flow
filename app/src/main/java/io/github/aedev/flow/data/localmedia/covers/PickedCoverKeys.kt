package io.github.aedev.flow.data.localmedia.covers

import io.github.aedev.flow.utils.foldForSearch
import java.security.MessageDigest

/**
 * Fork: where a cover picked for a song is kept. A song's own pick is keyed by its MediaStore id; an
 * album's by its folder and album tag, so every song on it (whoever each track credits) shares one,
 * and a rescan that renumbers the songs keeps it. File names are hashes, so no tag reaches the disk.
 */
object PickedCoverKeys {
    fun song(id: Long): String = "${SONG_PREFIX}${hash("song:$id")}$EXTENSION"

    fun album(
        folderPath: String,
        album: String,
    ): String = "${ALBUM_PREFIX}${hash("album:$folderPath\u0000${albumTag(album).foldForSearch()}")}$EXTENSION"

    fun isAlbum(fileName: String): Boolean = fileName.startsWith(ALBUM_PREFIX)

    fun isPick(fileName: String): Boolean = (fileName.startsWith(SONG_PREFIX) || isAlbum(fileName)) && fileName.endsWith(EXTENSION)

    /** MediaStore's placeholder for an untagged album counts as no album, as the library reads it. */
    private fun albumTag(album: String): String = album.trim().takeUnless { it == UNKNOWN_TAG }.orEmpty()

    private fun hash(text: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .take(HASH_BYTES)
            .joinToString("") { "%02x".format(it) }

    private const val SONG_PREFIX = "s_"
    private const val ALBUM_PREFIX = "a_"
    private const val EXTENSION = ".jpg"
    private const val HASH_BYTES = 16
    private const val UNKNOWN_TAG = "<unknown>"
}
