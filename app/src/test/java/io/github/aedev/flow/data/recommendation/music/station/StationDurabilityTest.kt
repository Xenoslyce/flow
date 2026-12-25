package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Fork (ULTRA-003, from the Dec 12 review): station writes never start from an unread row and bans save whole. */
class StationDurabilityTest {
    private class Dao : MusicStationDao() {
        var row: MusicStationEntity? = null
        var feedback: MusicStationFeedbackEntity? = null
        var reads = 0
        var writes = 0
        var failReads = false
        var failWrites = false

        override suspend fun station(): MusicStationEntity? {
            reads++
            if (failReads) error("disk")
            return row
        }

        override fun activeFlow(): Flow<Boolean?> = flowOf(row?.active)

        override suspend fun upsertStation(station: MusicStationEntity) {
            writes++
            if (failWrites) error("disk full")
            row = station
        }

        override suspend fun bannedKeys(): List<String> = listOfNotNull(feedback?.takeIf { it.banned }?.songKey)

        override suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity> = listOfNotNull(feedback)

        override suspend fun feedbackFor(key: String): MusicStationFeedbackEntity? = feedback?.takeIf { it.songKey == key }

        override suspend fun upsertFeedback(row: MusicStationFeedbackEntity) {
            feedback = row
        }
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
    fun `an update over a row that could not be read writes nothing`() =
        runTest {
            val dao = Dao().apply { row = saved.toEntity() }
            dao.failReads = true
            val store = StationStore(dao)

            store.update { it.copy(active = false) }

            assertThat(dao.writes).isEqualTo(0)
            assertThat(dao.row!!.toState()).isEqualTo(saved)
        }

    @Test
    fun `a failed write leaves the next read to the database`() =
        runTest {
            val dao = Dao().apply { row = saved.toEntity() }
            val store = StationStore(dao)
            assertThat(store.current()).isEqualTo(saved)
            dao.failWrites = true

            store.update { it.copy(active = false) }
            dao.failWrites = false

            assertThat(store.current().active).isTrue()
            assertThat(dao.reads).isEqualTo(2)
        }

    @Test
    fun `a ban saves the feedback and the reserve together`() =
        runTest {
            val dao = Dao().apply { row = saved.toEntity() }
            val store = StationStore(dao)

            store.ban("song|artist", "v1") { it.copy(pending = emptyList()) }

            assertThat(dao.feedback!!.banned).isTrue()
            assertThat(dao.row!!.toState().pending).isEmpty()
            assertThat(store.bannedKeys()).containsExactly("song|artist")
        }
}
