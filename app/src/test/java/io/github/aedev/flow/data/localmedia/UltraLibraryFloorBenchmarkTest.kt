package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.player.radio.FileRadio
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md, "Floors"): where the device library's time goes, and the
 * least any correct version of each step could cost, on the same 10,000-song library as
 * [UltraLocalLibraryBenchmarkTest] (same seed and shape). Each "floor" line times only work that no version can
 * skip, on keys worked out ahead: reading every character of the fields a step keys or folds and writing it once
 * into a new string, sorting the titles, filing each song into its groups, and scanning every folded field for a
 * search. Real keys fold accents and drop articles, so they cost more than a lower-case copy; the floor is a
 * bound under any version, not a target. Nothing here changes what the library does. Writes
 * app/build/reports/ultra-benchmark/local-library-floor-cost.txt.
 */
class UltraLibraryFloorBenchmarkTest {
    private var sink = 0L

    @Test
    fun `local library floor - report`() {
        val items = library(Random(7))
        val seed = items[SONGS / 3]
        val ahead = Ahead(LocalMusicLibrary.fromItems(items))
        val runs = Runs()
        repeat(WARMUPS) { measure(items, seed, ahead, it, Runs()) }
        repeat(RUNS) { measure(items, seed, ahead, it, runs) }
        val report =
            "LOCAL LIBRARY FLOOR (${items.size} songs; JVM, median of $RUNS runs, $WARMUPS warm-ups)\n" +
                "  build library ms = %.2f\n".format(median(runs.build)) +
                "  songs and their keys ms = %.2f\n".format(median(runs.keyed)) +
                "  filing the keyed songs ms = %.2f\n".format(median(runs.filed)) +
                "  floor, read every keyed field once ms = %.2f\n".format(median(runs.floorRead)) +
                "  floor, sort the titles ms = %.2f\n".format(median(runs.floorSort)) +
                "  floor, file into albums artists genres folders ms = %.2f\n".format(median(runs.floorGroup)) +
                "  floor, order each album ms = %.2f\n".format(median(runs.floorAlbums)) +
                "  floor, build library ms = %.2f\n".format(median(runs.floorBuild)) +
                "  fold for search ms = %.2f\n".format(median(runs.index)) +
                "  settle each row's display text ms = %.2f\n".format(median(runs.settle)) +
                "  fold the settled rows ms = %.2f\n".format(median(runs.fold)) +
                "  floor, fold for search ms = %.2f\n".format(median(runs.floorFold)) +
                "  one search ms = %.3f\n".format(median(runs.search)) +
                "  floor, one search scanning every field ms = %.3f\n".format(median(runs.floorSearch)) +
                "  file radio around a song ms = %.2f\n".format(median(runs.radio)) +
                "  floor, file radio in one pass ms = %.3f\n".format(median(runs.floorRadio))
        println(report)
        println("(checksum $sink)")
        File("build/reports/ultra-benchmark").apply { mkdirs() }.resolve("local-library-floor-cost.txt").writeText(report)
    }

    private fun measure(
        items: List<LocalMediaItem>,
        seed: LocalMediaItem,
        ahead: Ahead,
        run: Int,
        runs: Runs,
    ) {
        runs.build += millis { sink += LocalMusicLibrary.fromItems(items).songs.size }

        var songs: List<LocalSong> = emptyList()
        runs.keyed +=
            millis {
                val keys = LocalKeys()
                songs =
                    items.map {
                        val tags = localSongMetadata(it)
                        LocalSong(it, tags, facts = LocalSongFacts(it, tags, keys))
                    }
                songs.forEach { song ->
                    sink += song.sortKey.length + song.artistKeys.size + song.ownAlbumKey.length + song.genreKey.length
                    sink += song.folderKey.length + song.albumPlace.first.length + song.trackNumber + song.discNumber
                }
            }
        runs.filed += millis { sink += LocalMusicLibrary.fromSongs(songs).albums.size }

        val read = millis { items.forEach { item -> FIELDS.forEach { field -> sink += lowerCopy(field(item)).length } } }
        val sort =
            millis {
                sink +=
                    ahead.titles
                        .copyOf()
                        .also { java.util.Arrays.sort(it) }
                        .first()
                        .length
            }
        val group = millis { sink += ahead.fileIntoGroups() }
        val albums = millis { sink += ahead.orderAlbums() }
        runs.floorRead += read
        runs.floorSort += sort
        runs.floorGroup += group
        runs.floorAlbums += albums
        runs.floorBuild += read + sort + group + albums

        val fresh = LocalMusicLibrary.fromItems(items)
        val settle =
            millis {
                fresh.songs.forEach {
                    sink +=
                        it.displayArtist.length + it.albumArtist.length + it.album.length + it.genre.length
                }
            }
        val fold = millis { sink += fresh.searchIndex.songs.size }
        runs.settle += settle
        runs.fold += fold
        runs.index += settle + fold
        runs.floorFold += millis { sink += ahead.foldFields() }

        QUERIES.forEach { query ->
            runs.search += millis { sink += searchLocalMusic(fresh, query).songs.size }
            runs.floorSearch += millis { sink += ahead.scan(query) }
        }

        runs.radio += millis { sink += FileRadio.around(seed.toMusicTrack(), items, RADIO_BATCH, kotlin.random.Random(run)).size }
        runs.floorRadio += millis { sink += ahead.radioPass(items, seed) }
    }

    /** Keys and folded fields worked out once, so each floor times only its own work. */
    private class Ahead(
        library: LocalMusicLibrary,
    ) {
        private val songs = library.songs
        val titles: Array<String> = songs.map { it.sortKey }.toTypedArray()
        private val albumKeys = songs.map { it.albumKey }
        private val artistKeys = songs.map { it.artistKeys }
        private val genreKeys = songs.map { it.genreKey }
        private val folderKeys = songs.map { it.folderKey }
        private val tracks = songs.map { it.discNumber.toLong() * 10_000 + it.trackNumber }
        private val albumRows =
            songs.indices
                .groupBy { albumKeys[it] }
                .values
                .map { it.toIntArray() }
        private val folded = songs.map { song -> SEARCHED.map { lowerCopy(it(song)) } }
        private val artistOf = HashMap<String, String>()
        private val genreOf = HashMap<String, String>()

        init {
            songs.forEach { song ->
                artistOf[song.item.artist] = song.artistKey
                genreOf[song.item.genre] = song.genreKey
            }
        }

        fun fileIntoGroups(): Long {
            val albums = HashMap<String, MutableList<Int>>()
            val artists = HashMap<String, MutableList<Int>>()
            val genres = HashMap<String, MutableList<Int>>()
            val folders = HashMap<String, MutableList<Int>>()
            for (i in songs.indices) {
                albums.getOrPut(albumKeys[i], ::ArrayList) += i
                artistKeys[i].forEach { artists.getOrPut(it, ::ArrayList) += i }
                genres.getOrPut(genreKeys[i], ::ArrayList) += i
                folders.getOrPut(folderKeys[i], ::ArrayList) += i
            }
            return (albums.size + artists.size + genres.size + folders.size).toLong()
        }

        fun orderAlbums(): Long {
            var total = 0L
            albumRows.forEach { rows ->
                val order = LongArray(rows.size) { (tracks[rows[it]] shl 20) or it.toLong() }
                order.sort()
                total += order[0]
            }
            return total
        }

        /** Every searched field folded into a new string: per song its own, the shared ones once per spelling. */
        fun foldFields(): Long {
            val shared = HashMap<String, String>()
            var total = 0L
            songs.forEach { song ->
                total += lowerCopy(song.title).length + lowerCopy(song.fileName).length
                SHARED.forEach { field -> total += shared.getOrPut(field(song)) { lowerCopy(field(song)) }.length }
            }
            return total
        }

        /** A search with no index: every folded field of every song read for the query's words. */
        fun scan(query: String): Long {
            val words = lowerCopy(query).split(' ').filter(String::isNotEmpty)
            var hits = 0L
            folded.forEach { fields -> if (words.all { word -> fields.any { it.contains(word) } }) hits++ }
            return hits
        }

        /** Radio around a song with every key known: one pass over the files, matching artist, album or genre. */
        fun radioPass(
            items: List<LocalMediaItem>,
            seed: LocalMediaItem,
        ): Long {
            val artist = artistOf.getValue(seed.artist)
            val genre = genreOf.getValue(seed.genre)
            var picks = 0L
            items.forEach { item ->
                if (item.id != seed.id &&
                    (artistOf[item.artist] == artist || item.album == seed.album || genreOf[item.genre] == genre)
                ) {
                    picks++
                }
            }
            return picks
        }
    }

    private class Runs {
        val build = mutableListOf<Double>()
        val keyed = mutableListOf<Double>()
        val filed = mutableListOf<Double>()
        val floorRead = mutableListOf<Double>()
        val floorSort = mutableListOf<Double>()
        val floorGroup = mutableListOf<Double>()
        val floorAlbums = mutableListOf<Double>()
        val floorBuild = mutableListOf<Double>()
        val index = mutableListOf<Double>()
        val settle = mutableListOf<Double>()
        val fold = mutableListOf<Double>()
        val floorFold = mutableListOf<Double>()
        val search = mutableListOf<Double>()
        val floorSearch = mutableListOf<Double>()
        val radio = mutableListOf<Double>()
        val floorRadio = mutableListOf<Double>()
    }

    private fun library(random: Random): List<LocalMediaItem> =
        (0 until SONGS).map { i ->
            val album = random.nextInt(ALBUMS)
            val artist = album % ARTISTS
            LocalMediaItem(
                id = i.toLong(),
                isVideo = false,
                contentUri = "content://media/external/audio/media/$i",
                title = (0 until 1 + random.nextInt(4)).joinToString(" ") { WORDS[random.nextInt(WORDS.size)] },
                fileName = "track$i.flac",
                durationMs = 120_000L + random.nextInt(240_000),
                sizeBytes = 8_000_000L,
                dateAddedMs = 1_700_000_000_000L + i,
                folderId = "folder$album",
                folderName = "Album $album",
                path = "Music/Artist $artist/Album $album/",
                artist = if (random.nextInt(10) == 0) "Artist $artist feat. Artist ${random.nextInt(ARTISTS)}" else "Artist $artist",
                album = "Album $album ${WORDS[album % WORDS.size]}",
                genre = GENRES[artist % GENRES.size],
                year = 1970 + album % 55,
                track = 1000 + 1 + random.nextInt(14),
            )
        }

    private fun millis(block: () -> Unit): Double {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000.0
    }

    private fun median(values: List<Double>): Double = values.sorted()[values.size / 2]

    private companion object {
        const val SONGS = 10_000
        const val ARTISTS = 400
        const val ALBUMS = 900
        const val WARMUPS = 15
        const val RUNS = 25
        const val RADIO_BATCH = 25
        val WORDS =
            "love night Beyoncé fire café río dream heart summer rain Mötley city light blue gold road star ghost dance home".split(" ")
        val GENRES = listOf("Rock", "Pop", "Hip-Hop", "Jazz", "Electronic", "Metal", "Soul", "Folk")
        val QUERIES = listOf("love", "artist 12", "beyonce", "album 4 gold", "queen bohemian", "a", "night rain")

        /** The fields a library keys: title, artist, album, genre, the folder's path and name, and the file name. */
        val FIELDS: List<(LocalMediaItem) -> String> =
            listOf({ it.title }, { it.artist }, { it.album }, { it.genre }, { it.path }, { it.folderName }, { it.fileName })

        /** The fields a song's search row holds, as the index folds them. */
        val SEARCHED: List<(LocalSong) -> String> =
            listOf({ it.title }, { it.displayArtist }, { it.albumArtist }, { it.album }, { it.genre }, { it.fileName })

        /** The search fields that repeat across songs, folded once per spelling. */
        val SHARED: List<(LocalSong) -> String> = listOf({ it.displayArtist }, { it.albumArtist }, { it.album }, { it.genre })

        /** The least a fold can do: read each character once and write it, lower-cased, into a new string. */
        fun lowerCopy(text: String): String {
            val out = CharArray(text.length)
            for (i in text.indices) {
                val c = text[i]
                out[i] = if (c in 'A'..'Z') c + ('a' - 'A') else c
            }
            return String(out)
        }
    }
}
