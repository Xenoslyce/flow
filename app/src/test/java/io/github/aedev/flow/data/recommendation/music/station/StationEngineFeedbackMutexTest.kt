package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.mockk.any
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.Test

class StationEngineFeedbackMutexTest {
    private val track = song("v1", "Artist", title = "Song")
    private val key: String get() = track.stationSongKey()

    // Captures the feedback row before yielding, so writers that are not serialized lose increments.
    private class YieldingStationDao(
        initial: StationState,
    ) : MusicStationDao() {
        var row: MusicStationEntity? = initial.toEntity()
        var gate: CompletableDeferred<Unit>? = null
        val enteredFeedback = CompletableDeferred<Unit>()

        private val lock = Any()
        private val feedbackRows = mutableMapOf<String, MusicStationFeedbackEntity>()

        fun feedbackRow(songKey: String): MusicStationFeedbackEntity? = synchronized(lock) { feedbackRows[songKey] }

        override suspend fun station(): MusicStationEntity? = row

        override fun activeFlow(): Flow<Boolean?> = flowOf(row?.active)

        override suspend fun upsertStation(station: MusicStationEntity) {
            row = station
        }

        override suspend fun bannedKeys(): List<String> = emptyList()

        override suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity> =
            synchronized(lock) { keys.mapNotNull { feedbackRows[it] } }

        override suspend fun feedbackFor(key: String): MusicStationFeedbackEntity? {
            val captured = synchronized(lock) { feedbackRows[key] }
            enteredFeedback.complete(Unit)
            gate?.await()
            yield()
            return captured
        }

        override suspend fun upsertFeedback(row: MusicStationFeedbackEntity) {
            synchronized(lock) { feedbackRows[row.songKey] = row }
        }
    }

    private fun activeState(): StationState =
        StationState(
            seeds = listOf(StationSeed.track(track)),
            depth = StationDepth.THIS_ARTIST.hop,
            emitted = listOf(track.stationSongKey()),
            active = true,
        )

    private fun engine(dao: YieldingStationDao): StationEngine {
        val sources = mockk<AppStationSources>(relaxed = true)
        coEvery { sources.localMusic() } returns emptyList()
        coEvery { sources.liked() } returns emptyList()
        coEvery { sources.history() } returns emptyList()
        coEvery { sources.related(any()) } returns null
        coEvery { sources.artist(any()) } returns null
        coEvery { sources.albumTracks(any()) } returns emptyList()
        coEvery { sources.search(any()) } returns emptyList()
        coEvery { sources.youTubeTwin(any()) } returns null
        every { sources.online() } returns false
        return StationEngine(
            brain = mockk<MusicBrainEngine>(relaxed = true),
            store = StationStore(dao),
            sources = sources,
        )
    }

    @Test
    fun concurrentLikesKeepEveryIncrement() =
        runBlocking {
            val dao = YieldingStationDao(activeState())
            val engine = engine(dao)

            List(8) { async { engine.recordLike(track, liked = true) } }.awaitAll()

            assertThat(dao.feedbackRow(key)?.likes).isEqualTo(8)
        }

    @Test
    fun stopWaitsForALikeAlreadyRecording() =
        runBlocking {
            val dao = YieldingStationDao(activeState())
            val engine = engine(dao)
            val release = CompletableDeferred<Unit>()
            dao.gate = release

            val like = async { engine.recordLike(track, liked = true) }
            dao.enteredFeedback.await()
            val stop = async { engine.stop() }
            repeat(20) { yield() }

            assertThat(stop.isCompleted).isFalse()
            release.complete(Unit)
            like.await()
            stop.await()

            assertThat(dao.feedbackRow(key)?.likes).isEqualTo(1)
            assertThat(dao.row!!.toState().active).isFalse()
        }

    @Test
    fun aLikeAfterStopRecordsNothing() =
        runBlocking {
            val dao = YieldingStationDao(activeState())
            val engine = engine(dao)

            engine.stop()
            engine.recordLike(track, liked = true)

            assertThat(dao.feedbackRow(key)).isNull()
            assertThat(dao.row!!.toState().active).isFalse()
        }

    @Test
    fun startConcurrentWithLikesCompletesAndKeepsEveryIncrement() =
        runBlocking {
            val dao = YieldingStationDao(activeState())
            val engine = engine(dao)

            val start =
                async {
                    engine.start(
                        seeds = listOf(StationSeed.track(track)),
                        depth = StationDepth.THIS_ARTIST,
                        lead = track,
                    )
                }
            val likes = List(4) { async { engine.recordLike(track, liked = true) } }
            start.await()
            likes.awaitAll()

            assertThat(dao.feedbackRow(key)?.likes).isEqualTo(4)
            assertThat(dao.row!!.toState().active).isTrue()
        }

    @Test
    fun concurrentListenSkipsKeepEveryIncrement() =
        runBlocking {
            val dao = YieldingStationDao(activeState())
            val engine = engine(dao)

            engine.recordListenAsync(track, playedFraction = 1.0)
            repeat(4) { engine.recordListenAsync(track, playedFraction = 0.0) }

            val recorded =
                withTimeoutOrNull(5_000) {
                    while (dao.feedbackRow(key)?.skips != 4) delay(10)
                    true
                }

            assertThat(recorded).isTrue()
            assertThat(dao.feedbackRow(key)?.skips).isEqualTo(4)
        }
}
