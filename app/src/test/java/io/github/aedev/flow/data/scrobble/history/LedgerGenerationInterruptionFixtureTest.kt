package io.github.aedev.flow.data.scrobble.history

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import io.github.aedev.flow.data.local.TakeoutWatch
import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.local.entity.LedgerGenerationEntity
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicImportMerge
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * Local ULTRA-044 synthetic interruption stress fixture (2026-12-17): repeated failed generation
 * commit during removal keeps rows, tombstone, pointer, files and live brain/fingerprint state
 * rolled back; a later successful commit removes the batch once. Gate stays off; no production
 * code changes.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class LedgerGenerationInterruptionFixtureTest {
    private class FailingCommitDao(
        private val delegate: LedgerGenerationDao,
    ) : LedgerGenerationDao {
        @Volatile var failCommit = false

        override suspend fun current(): LedgerGenerationEntity? = delegate.current()

        override suspend fun upsertGeneration(generation: LedgerGenerationEntity) = delegate.upsertGeneration(generation)

        override suspend fun operations() = delegate.operations()

        override suspend fun operation(batchId: String) = delegate.operation(batchId)

        override suspend fun maxSequence(): Long = delegate.maxSequence()

        override suspend fun upsertOperation(operation: io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity) =
            delegate.upsertOperation(operation)

        override suspend fun deleteBatchRows(batchId: String) = delegate.deleteBatchRows(batchId)

        override suspend fun markRemoved(
            batchId: String,
            removedAtMs: Long,
        ) = delegate.markRemoved(batchId, removedAtMs)

        override suspend fun commitGeneration(
            generation: LedgerGenerationEntity,
            removedBatchId: String?,
            removedAtMs: Long?,
        ) {
            if (failCommit) throw IOException("simulated interrupted generation commit")
            delegate.commitGeneration(generation, removedBatchId, removedAtMs)
        }
    }

    private lateinit var context: Application
    private lateinit var db: AppDatabase
    private lateinit var ledgerDao: io.github.aedev.flow.data.local.dao.ImportedListenDao
    private lateinit var generationDao: LedgerGenerationDao
    private lateinit var failingDao: FailingCommitDao
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        ledgerDao = db.importedListenDao()
        generationDao = db.ledgerGenerationDao()
        failingDao = FailingCommitDao(generationDao)
        scope = CoroutineScope(SupervisorJob())
        storeDir()
            .listFiles()
            ?.filter {
                it.name.startsWith("flow_import_ledger_base") ||
                    it.name.startsWith("flow_ledger_generations") ||
                    it.name.startsWith("flow_listen_imports")
            }?.forEach { it.deleteRecursively() }
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        storeDir()
            .listFiles()
            ?.filter {
                it.name.startsWith("flow_import_ledger_base") ||
                    it.name.startsWith("flow_ledger_generations") ||
                    it.name.startsWith("flow_listen_imports")
            }?.forEach { it.deleteRecursively() }
    }

    private fun storeDir(): File = ProfileFiles.dataStore(context, StoreScope.PROFILE_PRIVATE, "flow_listen_imports_v1.bin").parentFile

    private fun watches(count: Int) =
        List(count) { i ->
            TakeoutWatch(
                videoId = "vid$i",
                title = "Song $i",
                channelName = "Artist ${i % 5}",
                channelId = "UC${i % 5}",
                watchedAt = System.currentTimeMillis() - 120_000L - i * 60_000L,
                isMusic = true,
            )
        }

    private fun importer(engine: MusicBrainEngine) =
        ListeningHistoryImport(
            context = context,
            scope = scope,
            engine = engine,
            catalog = mockk<FavouriteArtistCatalog>(relaxed = true),
            ledgerDao = ledgerDao,
            generationDao = failingDao,
        )

    @Test
    fun `repeated interrupted removal commit rolls back then retry removes batch once`() =
        runBlocking {
            val watches = watches(100)
            val base = byteArrayOf(1, 2, 3)
            val rebuilt = byteArrayOf(9, 8, 7)
            val adopted = ArrayList<ByteArray>()
            val engine = mockk<MusicBrainEngine>(relaxed = true)
            coEvery { engine.totalPlays() } returns 0
            coEvery { engine.ownTrackPlays() } returns emptyList()
            coEvery { engine.brainSnapshotBytes() } returns base
            coEvery { engine.mergeImportedHistory(any(), any()) } returns MusicImportMerge(0, 0, 0)
            every { engine.replayLedgerToBytes(any(), any(), any()) } returns rebuilt
            coEvery { engine.adoptBrainBytes(any()) } answers {
                adopted += firstArg<ByteArray>().copyOf()
                true
            }
            val historyImport = importer(engine)
            val result = historyImport.learnTakeout(watches, emptyList())
            assertThat(result).isEqualTo(watches.size)
            val batchId = ledgerDao.batchSummaries().single().batchId
            assertThat(ledgerDao.countInBatch(batchId)).isEqualTo(watches.size)
            val files = ListenFingerprintStore(context).generationFiles()
            val writer = LedgerGenerationWriter(failingDao, files)
            val before = generationDao.current()
            assertThat(before).isNotNull()
            assertThat(writer.inspect()).isInstanceOf(GenerationInspection.Valid::class.java)
            val filesBefore = files.listGenerationFiles()
            val operationBefore = generationDao.operation(batchId)

            failingDao.failCommit = true
            val started = System.nanoTime()
            repeat(3) {
                assertThat(historyImport.removeImportedBatchWithGeneration(batchId)).isFalse()
                assertThat(ledgerDao.countInBatch(batchId)).isEqualTo(watches.size)
                assertThat(generationDao.operation(batchId)).isEqualTo(operationBefore)
                assertThat(generationDao.current()).isEqualTo(before)
                assertThat(files.listGenerationFiles()).isEqualTo(filesBefore)
                assertThat(writer.inspect()).isInstanceOf(GenerationInspection.Valid::class.java)
            }
            val failedMs = (System.nanoTime() - started) / 1_000_000.0
            // Every failed attempt adopted the staged brain and rolled back to the previous bytes.
            println(
                "STRESS[interrupted-adopts] count=${adopted.size} sequence=${adopted.joinToString(",") {
                    if (it.contentEquals(rebuilt)) {
                        "rebuilt"
                    } else if (it.contentEquals(base)) {
                        "base"
                    } else {
                        "other"
                    }
                }}",
            )
            assertThat(adopted.count { it.contentEquals(rebuilt) }).isEqualTo(3)
            assertThat(adopted.count { it.contentEquals(base) }).isAtLeast(3)
            assertThat(adopted.last()).isEqualTo(base)

            failingDao.failCommit = false
            val retried = historyImport.removeImportedBatchWithGeneration(batchId)
            val retryMs = (System.nanoTime() - started) / 1_000_000.0
            println(
                "STRESS[interrupted-removal] rows=${watches.size} failedAttempts=3 " +
                    "failedMs=${"%.2f".format(failedMs)} totalMs=${"%.2f".format(retryMs)} " +
                    "genBefore=${before!!.generationId} genAfter=${generationDao.current()?.generationId}",
            )
            assertThat(retried).isTrue()
            assertThat(ledgerDao.countInBatch(batchId)).isEqualTo(0)
            assertThat(generationDao.operation(batchId)?.removedAtMs).isNotNull()
            assertThat(generationDao.current()?.sequence).isEqualTo(before.sequence + 1L)
            val after = writer.inspect()
            assertThat(after).isInstanceOf(GenerationInspection.Valid::class.java)
            assertThat((after as GenerationInspection.Valid).brainBytes).isEqualTo(rebuilt)
        }

    private fun LedgerGenerationFiles.listGenerationFiles(): List<String> {
        val root = javaClass.getDeclaredField("root").apply { isAccessible = true }.get(this) as File
        return root
            .listFiles()
            ?.map { it.name }
            ?.sorted()
            .orEmpty()
    }
}
