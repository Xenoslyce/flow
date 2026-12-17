package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * A delayed station stop targets the row stamp captured when the stop was queued (ULTRA-024):
 * another claim that lands in between must stay active.
 */
class StationStopGenerationTest {
    private val track = song("v1", "Artist")

    private class FakeDao(
        initial: StationState,
    ) : MusicStationDao() {
        var row: MusicStationEntity? = initial.toEntity()

        override suspend fun station(): MusicStationEntity? = row

        override fun activeFlow(): Flow<Boolean?> = flowOf(row?.active)

        override suspend fun upsertStation(station: MusicStationEntity) {
            row = station
        }

        override suspend fun bannedKeys(): List<String> = emptyList()

        override suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity> = emptyList()

        override suspend fun feedbackFor(key: String): MusicStationFeedbackEntity? = null

        override suspend fun upsertFeedback(row: MusicStationFeedbackEntity) = Unit
    }

    @Test
    fun `an old stamp leaves a fresh claim active and the matching stamp stops`() =
        runBlocking {
            val initial =
                StationState(
                    seeds = listOf(StationSeed.track(track)),
                    depth = StationDepth.THIS_ARTIST.hop,
                    active = true,
                    startedAt = 1L,
                    updatedAt = 1_000L,
                )
            val store = StationStore(FakeDao(initial))
            val engine =
                StationEngine(
                    brain = mockk<MusicBrainEngine>(relaxed = true),
                    store = store,
                    sources = mockk<AppStationSources>(relaxed = true),
                )

            // The session has read the active row before a stop can be queued.
            store.current()
            val claimed = engine.cachedGenerationOrNull()
            assertThat(claimed).isEqualTo(1_000L)
            // A fresh station claim rewrote the row after the old queue's stop was queued.
            store.update { it.copy(updatedAt = 2_000L) }
            engine.stopIfUnchanged(checkNotNull(claimed))

            assertThat(store.current().active).isTrue()

            engine.stopIfUnchanged(2_000L)
            assertThat(store.current().active).isFalse()
        }
}
