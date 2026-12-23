package io.github.aedev.flow.data.localmedia

/**
 * Files a library's songs into its artists, albums, genres and folders ([LocalMusicLibrary.fromSongs]).
 * Each order is worked out once and shared: one title sort feeds the song list, every artist and
 * every genre; each album's track order feeds its cover and its page.
 */
internal object LocalLibraryBuild {
    fun build(
        input: List<LocalSong>,
        pinnedNames: Map<String, String>,
    ): LocalMusicLibrary {
        val raw = input.filter { !it.item.isVideo }
        val names = localNames(raw, pinnedNames)
        val joined = albumJoins(raw)
        // Each album's tracks in order, worked out once: its cover and the album both read it.
        val albumRows = LinkedHashMap<String, MutableList<Int>>()
        raw.forEachIndexed { i, song -> albumRows.getOrPut(joined[song.item.id] ?: song.albumKey, ::mutableListOf) += i }
        val albumOrder = albumRows.mapValues { (_, rows) -> inAlbumOrder(rows.map(raw::get)).map { rows[it] } }
        val filed = arrayOfNulls<LocalSong>(raw.size)
        albumOrder.forEach { (key, rows) ->
            val cover = LocalArtwork.ofAlbum(key, rows.map(raw::get))
            rows.forEach { filed[it] = raw[it].filed(names, joined[raw[it].item.id], cover) }
        }
        val songs = filed.map { it!! }
        val albums =
            albumOrder
                .map { (key, rows) ->
                    val ordered = rows.map(songs::get)
                    val artist = albumArtistOf(ordered)
                    LocalAlbum(
                        key = key,
                        title = ordered.first().album,
                        artist = artist.effectiveArtist,
                        artistKey = artist.artistKey,
                        year = ordered.mapNotNull(LocalSong::year).minOrNull(),
                        songs = ordered,
                    )
                }.sortedWith(compareBy(LocalAlbum::sortKey, LocalAlbum::title))
        // Sorted once: a stable sort keeps equal titles in input order, so every artist's and
        // genre's songs, taken from this order, come out as sorting each group would leave them.
        val byTitle = byTitle(songs)
        val artists = artistsOf(songs, byTitle, names)
        val genreNames = LinkedHashMap<String, String>()
        songs.forEach { genreNames.getOrPut(it.genreKey) { it.genre } }
        val genreSongs = HashMap<String, MutableList<LocalSong>>()
        byTitle.forEach { genreSongs.getOrPut(it.genreKey, ::mutableListOf) += it }
        val genres =
            genreNames
                .map { (key, name) -> LocalGenre(key = key, name = name, songs = genreSongs.getValue(key)) }
                .sortedWith(compareBy({ it.name == UNKNOWN_GENRE }, LocalGenre::sortKey, LocalGenre::name))
        val folders =
            songs
                .groupBy(LocalSong::folderKey)
                .map { (key, folderSongs) ->
                    LocalFolder(
                        key = key,
                        name =
                            folderSongs
                                .first()
                                .item.folderName
                                .trim()
                                .ifEmpty { UNKNOWN_FOLDER },
                        songs = inAlbumOrder(folderSongs).map(folderSongs::get),
                    )
                }.sortedWith(compareBy({ it.name == UNKNOWN_FOLDER }, LocalFolder::sortKey, LocalFolder::name))
        return LocalMusicLibrary(
            songs = byTitle,
            artists = artists,
            albums = albums,
            genres = genres,
            folders = folders,
            names = names,
        )
    }

    /**
     * Every artist page's songs in title order. Each artist keeps the place the input first names
     * it in, and its songs come from [byTitle]; a library with two rows for one file falls back to
     * keeping the first of them per artist, as it always has.
     */
    private fun artistsOf(
        songs: List<LocalSong>,
        byTitle: List<LocalSong>,
        names: LocalNames,
    ): List<LocalArtist> {
        val artistSongs = LinkedHashMap<String, MutableList<LocalSong>>()
        songs.forEach { song -> song.artistKeys.forEach { key -> artistSongs.getOrPut(key, ::mutableListOf) } }
        val uniqueFiles = songs.mapTo(HashSet()) { it.item.id }.size == songs.size
        if (uniqueFiles) {
            byTitle.forEach { song -> song.artistKeys.forEach { key -> artistSongs.getValue(key) += song } }
        } else {
            songs.forEach { song -> song.artistKeys.forEach { key -> artistSongs.getValue(key) += song } }
        }
        return artistSongs
            .map { (key, artistTracks) ->
                LocalArtist(
                    key = key,
                    name = names.display(key, if (key == UNKNOWN_ARTIST_KEY) UNKNOWN_ARTIST else key),
                    songs = if (uniqueFiles) artistTracks else byTitle(artistTracks.distinctBy { it.item.id }),
                )
            }.sortedWith(compareBy(LocalArtist::sortKey, LocalArtist::name))
    }

    /** The positions of [songs] in album order ([LocalTrackOrder.localAlbumOrder]), each song's place read once. */
    private fun inAlbumOrder(songs: List<LocalSong>): List<Int> =
        songs.indices
            .map { AlbumSlot(it, songs[it]) }
            .sortedWith(AlbumSlot.Order)
            .map(AlbumSlot::index)

    private class AlbumSlot(
        val index: Int,
        song: LocalSong,
    ) {
        val untagged = song.trackNumber <= 0
        val disc = song.discNumber
        val track = song.trackNumber
        val name = song.fileName.ifEmpty { song.title }

        companion object {
            val Order =
                Comparator<AlbumSlot> { a, b ->
                    when {
                        a.untagged != b.untagged -> a.untagged.compareTo(b.untagged)
                        a.disc != b.disc -> a.disc.compareTo(b.disc)
                        a.track != b.track -> a.track.compareTo(b.track)
                        else -> LocalTrackOrder.compareNatural(a.name, b.name)
                    }
                }
        }
    }

    /** [songs] by title, each song's keys read once instead of in every comparison. */
    private fun byTitle(songs: List<LocalSong>): List<LocalSong> =
        songs
            .map { TitleSorted(it.sortKey, it.title, it) }
            .sortedWith(TitleSorted.Order)
            .map(TitleSorted::song)

    private class TitleSorted(
        val sortKey: String,
        val title: String,
        val song: LocalSong,
    ) {
        companion object {
            val Order =
                Comparator<TitleSorted> { a, b ->
                    val bySortKey = a.sortKey.compareTo(b.sortKey)
                    if (bySortKey != 0) bySortKey else a.title.compareTo(b.title)
                }
        }
    }

    /**
     * The artist an album is listed under: its album artist when tagged, else the first credited
     * artist most of its tracks share, so "#RICHAXXHAITIAN" sits under Mach Hommy however many
     * guests each track credits. With no majority, its first track's artist. Fork: any tagged track
     * counts, since an album joined by [albumJoins] may start with the one track missing the tag.
     */
    private fun albumArtistOf(ordered: List<LocalSong>): LocalSong {
        val first = ordered.first()
        ordered.firstOrNull { it.albumArtist.isNotEmpty() }?.let { return it }
        val leading = ordered.groupBy { it.creditKeys.firstOrNull() }.maxByOrNull { it.value.size } ?: return first
        return leading.value.takeIf { it.size * 2 > ordered.size }?.first() ?: first
    }

    /**
     * A track with no album artist joins the album its folder-mates name, when every tagged track
     * of that album in that folder agrees on one album artist, so one missing tag never splits it.
     */
    private fun albumJoins(songs: List<LocalSong>): Map<Long, String> {
        fun place(song: LocalSong) = song.albumPlace
        val tagged =
            songs
                .filter { it.albumArtist.isNotEmpty() && it.item.album.isNotBlank() }
                .groupBy(::place)
                .mapValues { (_, same) -> same.mapTo(HashSet()) { it.albumKey } }
        return songs
            .filter { it.albumArtist.isEmpty() && it.item.album.isNotBlank() }
            .mapNotNull { song -> tagged[place(song)]?.singleOrNull()?.let { song.item.id to it } }
            .toMap()
    }

    /** Every artist spelling in [songs], one choice per identity. */
    private fun localNames(
        songs: List<LocalSong>,
        pinned: Map<String, String>,
    ): LocalNames {
        // Rows per spelling and source, in the order first seen; chooseLocalName merges the same way.
        val seen = HashMap<String, LinkedHashMap<Pair<String, LocalArtistSource>, Int>>()

        fun add(
            key: String,
            raw: String,
            source: LocalArtistSource,
        ) {
            val spellings = seen.getOrPut(key, ::LinkedHashMap)
            val spelling = localCreditName(raw) to source
            spellings[spelling] = (spellings[spelling] ?: 0) + 1
        }
        songs.forEach { song ->
            song.albumArtistKey?.let { add(it, song.albumArtist, LocalArtistSource.ALBUM_ARTIST) }
            val source = song.metadata.artistSource ?: LocalArtistSource.TAG
            val keys = song.creditKeyList
            song.credits.forEachIndexed { i, credit -> add(keys[i], credit, classifyLocalArtist(credit, source)) }
        }
        return LocalNames(
            seen.mapValues { (key, spellings) ->
                val candidates = spellings.map { (spelling, rows) -> LocalNameCandidate(spelling.first, spelling.second, rows) }
                chooseLocalName(key, candidates, pinned[key])
            },
        )
    }
}
