package io.github.aedev.flow.data.music

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class PlaylistRepositoryArtistsTest {
    private val dir = createTempDirectory("playlist-artists").toFile()
    private val jobs = mutableListOf<Job>()

    @After
    fun cleanUp() =
        runBlocking<Unit> {
            jobs.forEach { it.cancelAndJoin() }
            dir.deleteRecursively()
        }

    private fun repository(): PlaylistRepository {
        val job = Job().also(jobs::add)
        val store =
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + job),
                produceFile = { File(dir, "playlists.preferences_pb") },
            )
        return PlaylistRepository(store)
    }

    private fun track(
        videoId: String,
        title: String,
    ) = MusicTrack(
        videoId = videoId,
        title = title,
        artist = "Someone",
        thumbnailUrl = "",
        duration = 100,
    )

    @Test
    fun `updating a favorite's artists leaves every other favorite untouched`() =
        runBlocking<Unit> {
            val repository = repository()
            repository.addToFavorites(track("v1", "First"))
            repository.addToFavorites(track("v2", "Second"))
            val artists = listOf(MusicArtist("A", "id-a"), MusicArtist("B", "id-b"))

            repository.updateTrackArtists("v1", artists)

            val favorites = repository.favorites.first()
            assertThat(favorites.map { it.videoId }).containsExactly("v2", "v1").inOrder()
            assertThat(favorites.single { it.videoId == "v1" }.artists).containsExactlyElementsIn(artists)
            assertThat(favorites.single { it.videoId == "v2" }.artists).isEmpty()
            assertThat(favorites.single { it.videoId == "v2" }.title).isEqualTo("Second")
        }

    @Test
    fun `updating an absent favorite changes nothing`() =
        runBlocking<Unit> {
            val repository = repository()
            repository.addToFavorites(track("v1", "First"))
            val before = repository.favorites.first()

            repository.updateTrackArtists("missing", listOf(MusicArtist("A", "id-a")))

            assertThat(repository.favorites.first()).isEqualTo(before)
        }
}
