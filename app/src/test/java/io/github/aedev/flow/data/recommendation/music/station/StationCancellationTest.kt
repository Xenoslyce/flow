package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.music.model.ArtistDetails
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.RelatedMusic
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

/**
 * ULTRA-002: a cancelled station job stops at the next source boundary and makes no further
 * mutation, while a source that fails still contributes nothing.
 */
class StationCancellationTest {
    /** Sources that cancel the calling job inside one call and then return normally, as a catch-all would. */
    private class CancellingSources(
        private val inner: FakeStationSources,
        private val cancelOn: String,
        private val failRelated: Boolean = false,
    ) : StationSources {
        var cancelled = false
        var callsAfterCancel = 0

        private suspend fun <T> call(
            name: String,
            block: suspend () -> T,
        ): T {
            if (cancelled) callsAfterCancel++
            val value = block()
            if (name == cancelOn && !cancelled) {
                cancelled = true
                currentCoroutineContext().job.cancel()
            }
            return value
        }

        override suspend fun localMusic(): List<LocalMediaItem> = call("localMusic") { inner.localMusic() }

        override suspend fun liked(): List<MusicTrack> = call("liked") { inner.liked() }

        override suspend fun history(): List<MusicTrack> = call("history") { inner.history() }

        override suspend fun related(videoId: String): RelatedMusic? =
            call("related") {
                if (failRelated) throw IOException("graph down")
                inner.related(videoId)
            }

        override suspend fun artist(channelId: String): ArtistDetails? = call("artist") { inner.artist(channelId) }

        override suspend fun albumTracks(albumId: String): List<MusicTrack> = call("albumTracks") { inner.albumTracks(albumId) }

        override suspend fun search(query: String): List<MusicTrack> = call("search") { inner.search(query) }

        override fun online(): Boolean = inner.online()

        override suspend fun youTubeTwin(seed: StationSeed): String? = call("youTubeTwin") { inner.youTubeTwin(seed) }
    }

    private class Dao : MusicStationDao() {
        var row: MusicStationEntity? = null
        var reads = 0
        var writes = 0
        var feedbackWrites = 0
        var onStationRead: () -> Unit = {}
        var onUpsert: () -> Unit = {}
        var onBannedKeys: () -> List<String> = { emptyList() }

        override suspend fun station(): MusicStationEntity? {
            reads++
            onStationRead()
            return row
        }

        override fun activeFlow(): Flow<Boolean?> = flowOf(row?.active)

        override suspend fun upsertStation(station: MusicStationEntity) {
            writes++
            row = station
            onUpsert()
        }

        override suspend fun bannedKeys(): List<String> = onBannedKeys()

        override suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity> = emptyList()

        override suspend fun feedbackFor(key: String): MusicStationFeedbackEntity? = null

        override suspend fun upsertFeedback(row: MusicStationFeedbackEntity) {
            feedbackWrites++
            onUpsert()
        }
    }

    private val seedSong = song("ytSeed", "Seed Artist")
    private val inner =
        FakeStationSources(
            likedTracks = listOf(song("l1", "Seed Artist")),
            graph = mapOf("ytSeed" to related(song("r1", "Other"), song("r2", "Another"))),
        )

    @Test
    fun `a gather cancelled inside the related graph makes no further source call`() =
        runTest {
            val sources = CancellingSources(inner, cancelOn = "related")
            val job = async { StationPoolBuilder(sources).gather(listOf(StationSeed.track(seedSong)), StationDepth.EXPLORE) }
            job.join()

            assertThat(job.isCancelled).isTrue()
            assertThat(sources.cancelled).isTrue()
            assertThat(sources.callsAfterCancel).isEqualTo(0)
        }

    @Test
    fun `a failing related graph still leaves the rest of the pool`() =
        runTest {
            val sources = CancellingSources(inner, cancelOn = "none", failRelated = true)
            val pool = StationPoolBuilder(sources).gather(listOf(StationSeed.track(seedSong)), StationDepth.RELATED)

            assertThat(pool.sightings.map { it.track.videoId }).contains("l1")
        }

    private val saved =
        StationState(
            seeds = listOf(StationSeed.genre("Jazz")),
            depth = 1,
            pending = listOf(StationTrack(videoId = "v1", title = "Song", artist = "Artist")),
            emitted = listOf("song|artist"),
            active = true,
        )

    @Test
    fun `banned keys stop a cancelled caller and stay empty on an ordinary failure`() =
        runTest {
            val dao = Dao()
            val store = StationStore(dao)
            dao.onBannedKeys = { throw IllegalStateException("disk") }
            assertThat(store.bannedKeys()).isEmpty()

            var job: Job? = null
            dao.onBannedKeys = {
                job?.cancel()
                listOf("x")
            }
            var after = false
            job =
                async {
                    store.bannedKeys()
                    after = true
                }
            job.join()
            assertThat(after).isFalse()
        }

    @Test
    fun `a cancel inside the transform caches nothing and writes nothing`() =
        runTest {
            val dao = Dao().apply { row = saved.toEntity() }
            val store = StationStore(dao)
            assertThat(store.current()).isEqualTo(saved)

            var job: Job? = null
            job =
                async {
                    store.update {
                        job?.cancel()
                        it.copy(active = false)
                    }
                }
            job.join()

            assertThat(dao.writes).isEqualTo(0)
            assertThat(store.current().active).isTrue()
        }

    @Test
    fun `a write that cancels its caller stops before the next mutation`() =
        runTest {
            val dao = Dao().apply { row = saved.toEntity() }
            val store = StationStore(dao)
            var job: Job? = null
            dao.onUpsert = { job?.cancel() }
            job =
                async {
                    store.record("song|artist", "v1", ban = true)
                    store.update { it.copy(pending = emptyList()) }
                }
            job.join()

            assertThat(dao.feedbackWrites).isEqualTo(1)
            assertThat(dao.writes).isEqualTo(0)
        }

    @Test
    fun `a cold read that returns after a cancel is not cached`() =
        runTest {
            val dao = Dao().apply { row = saved.toEntity() }
            val store = StationStore(dao)
            var job: Job? = null
            dao.onStationRead = { job?.cancel() }
            job = async { store.current() }
            job.join()
            dao.onStationRead = {}

            assertThat(store.current()).isEqualTo(saved)
            assertThat(dao.reads).isEqualTo(2)
        }

    @Test
    fun `an ordinary write failure still returns the update`() =
        runTest {
            val dao = Dao().apply { row = saved.toEntity() }
            val store = StationStore(dao)
            dao.onUpsert = { throw IllegalStateException("disk full") }

            val next = store.update { it.copy(active = false) }

            assertThat(next.active).isFalse()
        }
}
