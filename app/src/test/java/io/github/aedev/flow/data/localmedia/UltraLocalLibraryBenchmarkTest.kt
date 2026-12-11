package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.player.radio.FileRadio
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): JVM wall time of the device library's own work
 * on a 10,000-song library, after MediaStore has answered. Building the library (artists, albums,
 * genres, folders, covers), folding it for search, one search, and radio from the files around one
 * song (its album, artist and genres, as a radio batch starts). MediaStore's own query is not
 * here: it is the platform's, and the device benchmarks measure it. Writes
 * app/build/reports/ultra-benchmark/local-library-cost.txt.
 */
class UltraLocalLibraryBenchmarkTest {
    @Test
    fun `local library cost - report`() {
        val items = library(Random(7))
        val seed = items[SONGS / 3].toMusicTrack()
        repeat(WARMUPS) {
            val library = LocalMusicLibrary.fromItems(items)
            library.searchIndex
            QUERIES.forEach { searchLocalMusic(library, it) }
            FileRadio.around(seed, items, RADIO_BATCH, kotlin.random.Random(it))
        }
        val build = mutableListOf<Double>()
        val index = mutableListOf<Double>()
        val search = mutableListOf<Double>()
        val radio = mutableListOf<Double>()
        repeat(RUNS) {
            var library: LocalMusicLibrary? = null
            build += millis { library = LocalMusicLibrary.fromItems(items) }
            index += millis { library!!.searchIndex }
            QUERIES.forEach { query -> search += millis { searchLocalMusic(library!!, query) } }
            radio += millis { FileRadio.around(seed, items, RADIO_BATCH, kotlin.random.Random(it)) }
        }
        val report =
            "LOCAL LIBRARY COST (${items.size} songs, $ARTISTS artists, $ALBUMS albums; JVM, median of $RUNS runs, $WARMUPS warm-ups)\n" +
                "  build library ms = %.2f\n".format(median(build)) +
                "  fold for search ms = %.2f\n".format(median(index)) +
                "  one search ms = %.3f\n".format(median(search)) +
                "  slowest search ms = %.3f\n".format(search.max()) +
                "  file radio around a song ms = %.2f\n".format(median(radio))
        println(report)
        File("build/reports/ultra-benchmark").apply { mkdirs() }.resolve("local-library-cost.txt").writeText(report)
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
        const val WARMUPS = 5
        const val RUNS = 15
        const val RADIO_BATCH = 25
        val WORDS =
            "love night Beyoncé fire café río dream heart summer rain Mötley city light blue gold road star ghost dance home".split(" ")
        val GENRES = listOf("Rock", "Pop", "Hip-Hop", "Jazz", "Electronic", "Metal", "Soul", "Folk")
        val QUERIES = listOf("love", "artist 12", "beyonce", "album 4 gold", "queen bohemian", "a", "night rain")
    }
}
