package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** ULTRA-022: a device file the library stopped showing leaves the station's saved reserve. */
class StationReserveVisibilityTest {
    private val seed = song("v0", "Seed Artist", title = "Seed")

    private class FakeStationDao(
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

    private fun file(id: Long) =
        LocalMediaItem(
            id = id,
            isVideo = false,
            contentUri = "content://media/external/audio/media/$id",
            title = "File $id",
            durationMs = 180_000,
            sizeBytes = 1,
            dateAddedMs = id,
            folderId = "music",
            artist = "File Artist $id",
        )

    private fun engine(shown: List<LocalMediaItem>): Pair<StationEngine, FakeStationDao> {
        val reserve =
            listOf(
                StationTrack.of(song("local_5", "Hidden Artist", title = "Hidden since"), 1),
                StationTrack.of(song("local_6", "File Artist", title = "Still shown"), 1),
                StationTrack.of(song("v1", "Online Artist", title = "Online"), 1),
            )
        val dao =
            FakeStationDao(
                StationState(
                    seeds = listOf(StationSeed.track(seed)),
                    depth = StationDepth.THIS_ARTIST.hop,
                    pending = reserve,
                    active = true,
                ),
            )
        val sources = mockk<AppStationSources>(relaxed = true)
        coEvery { sources.localMusic() } returns shown
        coEvery { sources.liked() } returns emptyList()
        coEvery { sources.history() } returns emptyList()
        coEvery { sources.related(any()) } returns null
        coEvery { sources.artist(any()) } returns null
        coEvery { sources.albumTracks(any()) } returns emptyList()
        coEvery { sources.search(any()) } returns emptyList()
        coEvery { sources.youTubeTwin(any()) } returns null
        every { sources.online() } returns false
        val engine = StationEngine(brain = mockk<MusicBrainEngine>(relaxed = true), store = StationStore(dao), sources = sources)
        return engine to dao
    }

    @Test
    fun `a device file hidden since the reserve was saved is not played or kept`() =
        runBlocking {
            val (engine, dao) = engine(shown = listOf(file(6)))

            val played = engine.refill(limit = 3).map { it.videoId }

            assertThat(played).containsAtLeast("local_6", "v1")
            assertThat(played).doesNotContain("local_5")
            assertThat(
                dao.row
                    ?.toState()
                    ?.pending
                    ?.map { it.videoId }
                    .orEmpty(),
            ).doesNotContain("local_5")
            Unit
        }

    @Test
    fun `a device list that reads empty leaves the reserve as saved`() =
        runBlocking {
            val (engine, _) = engine(shown = emptyList())

            val played = engine.refill(limit = 3).map { it.videoId }

            assertThat(played).contains("local_5")
            Unit
        }
}
