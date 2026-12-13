package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

class StationDurabilityTest {
    private val track = stationTrack("a", "Ash")
    private val initial = StationState(active = true, emitted = listOf(track.songKey()), pending = listOf(track))

    private class TestDao(
        var row: MusicStationEntity,
    ) : MusicStationDao() {
        var readError: Exception? = null
        var writeError: Exception? = null
        var feedbackError: Exception? = null
        var afterSave: suspend () -> Unit = {}
        var feedbackRow: MusicStationFeedbackEntity? = null
        var writes = 0

        override suspend fun station(): MusicStationEntity {
            readError?.let { throw it }
            return row
        }

        override fun activeFlow(): Flow<Boolean?> = flowOf(row.active)

        override suspend fun upsertStation(station: MusicStationEntity) {
            writes++
            writeError?.let { throw it }
            row = station
            afterSave()
        }

        override suspend fun bannedKeys(): List<String> {
            readError?.let { throw it }
            return listOfNotNull(feedbackRow?.takeIf { it.banned }?.songKey)
        }

        override suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity> = emptyList()

        override suspend fun feedbackFor(key: String): MusicStationFeedbackEntity? = feedbackRow

        override suspend fun upsertFeedback(row: MusicStationFeedbackEntity) {
            feedbackError?.let { throw it }
            feedbackRow = row
        }
    }

    private suspend fun expectStorageFailure(block: suspend () -> Unit) {
        try {
            block()
            error("Expected storage failure")
        } catch (failure: StationStorageException) {
            assertThat(failure.cause).isInstanceOf(IOException::class.java)
        }
    }

    @Test
    fun failedReadCannotOverwriteAnExistingStationOrClearBans() =
        runTest {
            val dao = TestDao(initial.toEntity())
            val store = StationStore(dao)
            dao.readError = IOException()
            expectStorageFailure { store.update { it.copy(active = false) } }
            expectStorageFailure { store.bannedKeys() }
            assertThat(dao.writes).isEqualTo(0)
            dao.readError = null
            assertThat(store.current()).isEqualTo(initial)
        }

    @Test
    fun failedWriteLeavesTheLastDurableStateVisible() =
        runTest {
            val dao = TestDao(initial.toEntity())
            val store = StationStore(dao)
            dao.writeError = IOException()
            expectStorageFailure { store.update { it.copy(active = false) } }
            assertThat(store.current()).isEqualTo(initial)
            assertThat(dao.row.toState()).isEqualTo(initial)
        }

    @Test
    fun cancellationAfterCommitForcesAReadOfTheActualRow() =
        runTest {
            val dao = TestDao(initial.toEntity())
            val store = StationStore(dao)
            val cancelled = CancellationException("after commit")
            dao.afterSave = { throw cancelled }
            try {
                store.update { it.copy(active = false) }
                error("Expected cancellation")
            } catch (caught: CancellationException) {
                assertThat(caught).isSameInstanceAs(cancelled)
            }
            assertThat(store.current().active).isFalse()
        }

    @Test
    fun concurrentUpdatesCannotReplaceOneAnotherWithStaleCopies() =
        runTest {
            val dao = TestDao(initial.toEntity())
            val store = StationStore(dao)
            val writing = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            dao.afterSave = {
                writing.complete(Unit)
                release.await()
            }
            val first = async { store.update { it.copy(depth = 2) } }
            writing.await()
            val second = async { store.update { it.copy(active = false) } }
            testScheduler.runCurrent()
            assertThat(dao.writes).isEqualTo(1)
            release.complete(Unit)
            first.await()
            second.await()
            assertThat(store.current()).isEqualTo(initial.copy(depth = 2, active = false))
        }

    @Test
    fun failedFeedbackDoesNotClaimABanOrRemoveTheReserve() =
        runTest {
            val dao = TestDao(initial.toEntity())
            val store = StationStore(dao)
            dao.feedbackError = IOException()
            assertThat(store.ban(track.songKey(), track.videoId)).isFalse()
            assertThat(store.record(track.songKey(), track.videoId, like = 1)).isFalse()
            assertThat(store.current()).isEqualTo(initial)
            dao.feedbackError = null
            assertThat(store.ban(track.songKey(), track.videoId)).isTrue()
            assertThat(store.bannedKeys()).containsExactly(track.songKey())
            assertThat(dao.row.toState().pending).isEmpty()
        }
}
