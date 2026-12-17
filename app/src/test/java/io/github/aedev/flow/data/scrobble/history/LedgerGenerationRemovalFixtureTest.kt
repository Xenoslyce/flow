package io.github.aedev.flow.data.scrobble.history

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import io.github.aedev.flow.data.local.TakeoutLike
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicImportMerge
import io.mockk.coEvery
import io.mockk.coVerify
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

/**
 * ULTRA-044 generation-based removal fixture (gate stays OFF; the internal pipeline is exercised
 * directly): a successful removal replays the surviving ledger, commits a new generation with the
 * row deletion + operation tombstone atomically, and adopts the rebuilt brain; a failed replay or
 * adopt leaves rows, tombstone and pointer untouched.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class LedgerGenerationRemovalFixtureTest {
    private lateinit var context: Application
    private lateinit var db: AppDatabase
    private lateinit var ledgerDao: ImportedListenDao
    private lateinit var generationDao: LedgerGenerationDao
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

    private val like =
        TakeoutLike(
            videoId = "vid1",
            title = "Saved Song",
            channelName = "Artist",
            channelId = "UCa",
            likedAt = 1_800_000_000_000L,
            isMusic = true,
        )

    private fun importer(engine: MusicBrainEngine) =
        ListeningHistoryImport(
            context = context,
            scope = scope,
            engine = engine,
            catalog = mockk<FavouriteArtistCatalog>(relaxed = true),
            ledgerDao = ledgerDao,
            generationDao = generationDao,
        )

    private fun engine(baseBytes: ByteArray): MusicBrainEngine {
        val engine = mockk<MusicBrainEngine>(relaxed = true)
        coEvery { engine.totalPlays() } returns 0
        coEvery { engine.ownTrackPlays() } returns emptyList()
        coEvery { engine.brainSnapshotBytes() } returns baseBytes
        coEvery { engine.mergeImportedHistory(any(), any()) } returns MusicImportMerge(0, 0, 0)
        return engine
    }

    private suspend fun seedOneBatch(importer: ListeningHistoryImport): String {
        importer.learnTakeout(emptyList(), listOf(like))
        return ledgerDao.batchSummaries().single().batchId
    }

    @Test
    fun `generation removal deletes batch rows and tombstones its operation atomically`() =
        runBlocking {
            val base = byteArrayOf(1, 2, 3)
            val rebuilt = byteArrayOf(9, 8, 7)
            val engine = engine(base)
            val historyImport = importer(engine)
            val batchId = seedOneBatch(historyImport)
            assertThat(generationDao.operation(batchId)).isNotNull()
            val beforeGeneration = generationDao.current()
            assertThat(beforeGeneration).isNotNull()
            every { engine.replayLedgerToBytes(any(), any(), any()) } returns rebuilt
            coEvery { engine.adoptBrainBytes(any()) } returns true

            val removed = historyImport.removeImportedBatchWithGeneration(batchId)

            assertThat(removed).isTrue()
            assertThat(ledgerDao.countInBatch(batchId)).isEqualTo(0)
            assertThat(generationDao.operation(batchId)?.removedAtMs).isNotNull()
            val after = generationDao.current()
            assertThat(after?.sequence).isEqualTo(beforeGeneration!!.sequence + 1)
            assertThat(after?.generationId).isNotEqualTo(beforeGeneration.generationId)
            coVerify(exactly = 1) { engine.adoptBrainBytes(rebuilt) }
            val inspection = LedgerGenerationWriter(generationDao, ListenFingerprintStore(context).generationFiles()).inspect()
            assertThat(inspection).isInstanceOf(GenerationInspection.Valid::class.java)
            val valid = inspection as GenerationInspection.Valid
            assertThat(valid.brainBytes).isEqualTo(rebuilt)
            val decodedPrints = ListenFingerprintStore(context).decodePrints(valid.fingerprintsBytes)
            assertThat(decodedPrints).isNotNull()
            assertThat(decodedPrints!!.size).isEqualTo(0)
        }

    @Test
    fun `failed replay or adopt leaves rows tombstone and generation untouched`() =
        runBlocking {
            val base = byteArrayOf(4, 5, 6)
            val engine = engine(base)
            val historyImport = importer(engine)
            val batchId = seedOneBatch(historyImport)
            val before = generationDao.current()

            every { engine.replayLedgerToBytes(any(), any(), any()) } returns null
            assertThat(historyImport.removeImportedBatchWithGeneration(batchId)).isFalse()
            assertThat(ledgerDao.countInBatch(batchId)).isEqualTo(1)
            assertThat(generationDao.operation(batchId)?.removedAtMs).isNull()
            assertThat(generationDao.current()).isEqualTo(before)

            every { engine.replayLedgerToBytes(any(), any(), any()) } returns byteArrayOf(7)
            coEvery { engine.adoptBrainBytes(any()) } returns false
            assertThat(historyImport.removeImportedBatchWithGeneration(batchId)).isFalse()
            assertThat(ledgerDao.countInBatch(batchId)).isEqualTo(1)
            assertThat(generationDao.operation(batchId)?.removedAtMs).isNull()
            assertThat(generationDao.current()).isEqualTo(before)
        }
}
