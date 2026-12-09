package io.github.aedev.flow.data.localmedia

/** Where a row sits in a local-library list. One entity appears at most once in each section. */
enum class LocalListSection(
    internal val tag: String,
) {
    BROWSE("browse"),
    TOP_RESULT("top"),
    SEARCH("search"),
}

/** What a row is, for lazy-list keys and content types. */
enum class LocalRowType(
    val contentType: String,
) {
    SONG("local_song"),
    ARTIST("local_artist"),
    ALBUM("local_album"),
    GENRE("local_genre"),
    FOLDER("local_folder"),
}

/**
 * Lazy-list keys for the local library: section, row type and identity. A song's identity is its
 * MediaStore id; an artist, album, genre or folder uses the key [LocalMusicLibrary] grouped it by,
 * so two rows can only share a key if the library itself merged them. A key never carries a title
 * or a display name, so retitling a file never changes its key. Keys are strings because a lazy
 * list saves them in a Bundle.
 */
object LocalListKeys {
    fun song(
        section: LocalListSection,
        song: LocalSong,
    ): String = key(section, LocalRowType.SONG, song.item.id.toString())

    fun artist(
        section: LocalListSection,
        artist: LocalArtist,
    ): String = key(section, LocalRowType.ARTIST, artist.key)

    fun album(
        section: LocalListSection,
        album: LocalAlbum,
    ): String = key(section, LocalRowType.ALBUM, album.key)

    fun genre(
        section: LocalListSection,
        genre: LocalGenre,
    ): String = key(section, LocalRowType.GENRE, genre.key)

    fun folder(
        section: LocalListSection,
        folder: LocalFolder,
    ): String = key(section, LocalRowType.FOLDER, folder.key)

    fun topResult(top: LocalSearchTopResult): String =
        when (top) {
            is LocalSearchTopResult.Artist -> artist(LocalListSection.TOP_RESULT, top.artist)
            is LocalSearchTopResult.Album -> album(LocalListSection.TOP_RESULT, top.album)
        }

    private fun key(
        section: LocalListSection,
        type: LocalRowType,
        identity: String,
    ): String = "${section.tag}$SEPARATOR${type.contentType}$SEPARATOR$identity"

    private const val SEPARATOR = '\u001f'
}
