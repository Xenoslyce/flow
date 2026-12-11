package io.github.aedev.flow.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * What one queue position save costs, before and after the spot store, on a real DataStore file:
 * the bytes it rewrites (DataStore rewrites the whole file on every edit) and how long it takes.
 * The report lands in build/reports/speed-benchmark/report.txt and CI prints it.
 */
class QueueSaveBenchmarkTest {
    private val dir = createTempDirectory("queue-bench").toFile()
    private val job = Job()
    private val gson = Gson()

    @After
    fun tearDown() {
        job.cancel()
        dir.deleteRecursively()
    }

    @Test
    fun `which save writes what`() {
        val queue = tracks(3)
        val first = QueuePersistence.SavedState(queue, 0, 0L, "id0", false, 0, emptyList())
        assertThat(queueWrite(null, first)).isEqualTo(QueueWrite.ALL)
        assertThat(queueWrite(first, first.copy())).isEqualTo(QueueWrite.NOTHING)
        assertThat(queueWrite(first, first.copy(position = 31_000L))).isEqualTo(QueueWrite.SPOT)
        assertThat(queueWrite(first, first.copy(index = 1, trackId = "id1"))).isEqualTo(QueueWrite.SPOT)
        assertThat(queueWrite(first, first.copy(queue = queue.drop(1)))).isEqualTo(QueueWrite.ALL)
        assertThat(queueWrite(first, first.copy(shuffle = true))).isEqualTo(QueueWrite.ALL)
        assertThat(queueWrite(first, first.copy(repeat = 1))).isEqualTo(QueueWrite.ALL)
        assertThat(queueWrite(first, first.copy(automix = tracks(1)))).isEqualTo(QueueWrite.ALL)
    }

    @Test
    fun `queue position save benchmark`() =
        runBlocking<Unit> {
            val queue = tracks(QUEUE_SIZE)
            val automix = tracks(AUTOMIX_SIZE, offset = QUEUE_SIZE)
            val fullFile = File(dir, "music_queue.preferences_pb")
            val spotFile = File(dir, "music_queue_spot.preferences_pb")
            val full = store(fullFile)
            val spot = store(spotFile)

            // Before: every position save serialised the queue again and rewrote the queue's whole file.
            repeat(WARMUP) { writeFull(full, gson.toJson(queue), gson.toJson(automix), it) }
            val fullNanos = LongArray(SAVES)
            var jsonNanos = 0L
            for (i in 0 until SAVES) {
                val start = System.nanoTime()
                val queueJson = gson.toJson(queue)
                val automixJson = gson.toJson(automix)
                jsonNanos += System.nanoTime() - start
                writeFull(full, queueJson, automixJson, WARMUP + i)
                fullNanos[i] = System.nanoTime() - start
            }
            val fullBytes = fullFile.length()

            // After: a save that only moved writes the four spot keys to their own file, and serialises nothing.
            repeat(WARMUP) { writeSpot(spot, it) }
            val spotNanos = LongArray(SAVES)
            for (i in 0 until SAVES) {
                val start = System.nanoTime()
                writeSpot(spot, WARMUP + i)
                spotNanos[i] = System.nanoTime() - start
            }
            val spotBytes = spotFile.length()

            val fullMedian = median(fullNanos)
            val spotMedian = median(spotNanos)
            val report =
                buildString {
                    appendLine("Queue position save, $QUEUE_SIZE-song queue plus $AUTOMIX_SIZE automix songs, median of $SAVES saves")
                    appendLine("  bytes rewritten per save: before $fullBytes, after $spotBytes (${ratio(fullBytes, spotBytes)}x less)")
                    appendLine(
                        "  time per save:            before ${micros(
                            fullMedian,
                        )} us, after ${micros(spotMedian)} us (${ratio(fullMedian, spotMedian)}x faster)",
                    )
                    appendLine("  queue JSON per save:      before ${micros(jsonNanos / SAVES)} us, after 0 us")
                    appendLine("  per hour of listening (a save every 30 s, 120 saves):")
                    appendLine(
                        "    before ${fullBytes * SAVES_PER_HOUR / 1024} KiB rewritten, after ${spotBytes * SAVES_PER_HOUR / 1024} KiB",
                    )
                    appendLine("  floor: one small file rewritten and synced per save; below that the spot is not on disk")
                }
            println(report)
            File("build/reports/speed-benchmark").apply { mkdirs() }.resolve("report.txt").writeText(report)

            // Regression floor: a position save stays at least 50 times smaller than rewriting the queue.
            assertThat(spotBytes * 50).isLessThan(fullBytes)
        }

    private fun store(file: File): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job), produceFile = { file })

    private suspend fun writeFull(
        store: DataStore<Preferences>,
        queueJson: String,
        automixJson: String,
        i: Int,
    ) {
        store.edit {
            it[stringPreferencesKey("queue_json")] = queueJson
            it[intPreferencesKey("current_index")] = i % QUEUE_SIZE
            it[longPreferencesKey("current_position")] = i * 30_000L
            it[stringPreferencesKey("current_track_id")] = "track${i % QUEUE_SIZE}"
            it[stringPreferencesKey("shuffle_enabled")] = "false"
            it[intPreferencesKey("repeat_mode")] = 0
            it[longPreferencesKey("saved_at")] = 1_765_000_000_000L + i
            it[stringPreferencesKey("automix_json")] = automixJson
        }
    }

    private suspend fun writeSpot(
        store: DataStore<Preferences>,
        i: Int,
    ) {
        store.edit {
            it[intPreferencesKey("index")] = i % QUEUE_SIZE
            it[longPreferencesKey("position")] = i * 30_000L
            it[stringPreferencesKey("track_id")] = "track${i % QUEUE_SIZE}"
            it[longPreferencesKey("queue_saved_at")] = 1_765_000_000_000L
        }
    }

    /** Songs shaped like the ones YouTube Music hands the queue: one or two artists, an album, full URLs. */
    private fun tracks(
        count: Int,
        offset: Int = 0,
    ): List<MusicTrack> =
        List(count) { n ->
            val i = n + offset
            val id = "vid" + i.toString().padStart(8, '0')
            MusicTrack(
                videoId = id,
                title = "Song number $i (Official Audio)",
                artist = "Artist $i",
                thumbnailUrl = "https://lh3.googleusercontent.com/${id}_cover_art_token_that_runs_long=w544-h544-l90-rj",
                duration = 180 + i % 120,
                views = 1_000_000L + i,
                sourceUrl = "https://music.youtube.com/watch?v=$id",
                album = "Album ${i / 10}",
                channelId = "UC" + id.padEnd(22, 'x'),
                albumId = "MPREb_album${i / 10}",
                artists = listOfNotNull(MusicArtist("Artist $i", "UCartist$i"), MusicArtist("Feature $i").takeIf { i % 3 == 0 }),
                year = 2000 + i % 25,
            )
        }

    private fun median(values: LongArray): Long = values.sorted()[values.size / 2]

    private fun micros(nanos: Long): Long = nanos / 1_000

    private fun ratio(
        before: Long,
        after: Long,
    ): Long = if (after <= 0) before else before / after

    private companion object {
        const val QUEUE_SIZE = 200
        const val AUTOMIX_SIZE = 20
        const val WARMUP = 20
        const val SAVES = 60
        const val SAVES_PER_HOUR = 120
    }
}
