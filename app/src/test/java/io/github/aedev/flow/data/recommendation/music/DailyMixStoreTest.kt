package io.github.aedev.flow.data.recommendation.music

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.MusicSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory

class DailyMixStoreTest {
    private val dir = createTempDirectory("daily-mix").toFile()
    private val jobs = mutableListOf<Job>()
    private val day = LocalDate.of(2026, 12, 17)

    @After
    fun cleanUp() =
        runBlocking<Unit> {
            jobs.forEach { it.cancelAndJoin() }
            dir.deleteRecursively()
        }

    private fun backing(): DataStore<Preferences> {
        val job = Job().also(jobs::add)
        return PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job),
            produceFile = { File(dir, "daily_mix_edition.preferences_pb") },
        )
    }

    private fun track(
        id: String,
        artist: String = "Artist",
    ) = MusicTrack(videoId = id, title = id, artist = artist, thumbnailUrl = "t", duration = 200)

    @Test
    fun `today's edition round-trips in built order through a fresh store`() =
        runBlocking {
            val backing = backing()
            val sections =
                listOf(
                    MusicSection(
                        title = "Mix 1",
                        label = "Daily 1",
                        thumbnailUrl = "t",
                        seedId = "daily_mix_0",
                        tracks = listOf(track("a"), track("b")),
                    ),
                )
            DailyMixStore(backing) { day }.publish(sections)

            // A fresh store over the same file models a relaunch with no Home rebuild.
            val relaunched = DailyMixStore(backing) { day }

            assertThat(relaunched.todayMixes()).isEqualTo(sections)
            assertThat(relaunched.mixes.value).isEqualTo(sections)
        }

    @Test
    fun `an edition from an earlier day is retired and never served`() =
        runBlocking {
            val backing = backing()
            DailyMixStore(backing) { day }.publish(listOf(MusicSection(title = "Mix 1", tracks = listOf(track("a")))))

            val nextDay = DailyMixStore(backing) { day.plusDays(1) }

            assertThat(nextDay.todayMixes()).isEmpty()
            // Cleared, not left for an id to silently point at yesterday's order again.
            assertThat(DailyMixStore(backing) { day }.todayMixes()).isEmpty()
        }

    @Test
    fun `an edition that no longer parses is cleared`() =
        runBlocking {
            val backing = backing()
            backing.edit { it[stringPreferencesKey("edition")] = "{oops" }
            val store = DailyMixStore(backing) { day }

            assertThat(store.todayMixes()).isEmpty()
            assertThat(store.mixes.value).isEmpty()
        }

    @Test
    fun `an in-memory store serves what was published`() =
        runBlocking {
            val store = DailyMixStore(null) { day }
            val sections = listOf(MusicSection(title = "Mix 1", tracks = listOf(track("a"))))

            store.publish(sections)

            assertThat(store.todayMixes()).isEqualTo(sections)
        }
}
