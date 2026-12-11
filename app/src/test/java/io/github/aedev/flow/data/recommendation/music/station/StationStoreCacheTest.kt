package io.github.aedev.flow.data.recommendation.music.station

import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationStoreCacheTest {
    private class CountingDao : MusicStationDao() {
        var row: MusicStationEntity? = null
        var reads = 0
        var writes = 0
        var failReads = false

        override suspend fun station(): MusicStationEntity? {
            reads++
            if (failReads) error("disk")
            return row
        }

        override fun activeFlow(): Flow<Boolean?> = flowOf(row?.active)

        override suspend fun upsertStation(station: MusicStationEntity) {
            writes++
            row = station
        }

        override suspend fun bannedKeys(): List<String> = emptyList()

        override suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity> = emptyList()

        override suspend fun feedbackFor(key: String): MusicStationFeedbackEntity? = null

        override suspend fun upsertFeedback(row: MusicStationFeedbackEntity) = Unit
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
    fun theRowIsReadOnceThenServedFromMemory() =
        runBlocking {
            val dao = CountingDao().apply { row = saved.toEntity() }
            val store = StationStore(dao)
            repeat(5) { assertEquals(saved, store.current()) }
            assertEquals(1, dao.reads)
        }

    @Test
    fun anUpdateIsWhatTheNextReadSeesAndIsWritten() =
        runBlocking {
            val dao = CountingDao().apply { row = saved.toEntity() }
            val store = StationStore(dao)
            store.update { it.copy(active = false) }
            assertFalse(store.current().active)
            assertFalse(dao.row!!.toState().active)
            assertEquals(1, dao.reads)
            assertEquals(1, dao.writes)
        }

    @Test
    fun aFailedReadIsNotKept() =
        runBlocking {
            val dao = CountingDao().apply { row = saved.toEntity() }
            dao.failReads = true
            val store = StationStore(dao)
            assertFalse(store.current().hasStation)
            dao.failReads = false
            assertTrue(store.current().active)
            assertEquals(2, dao.reads)
        }
}
