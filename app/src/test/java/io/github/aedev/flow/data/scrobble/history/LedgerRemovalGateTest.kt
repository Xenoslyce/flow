package io.github.aedev.flow.data.scrobble.history

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.TakeoutLike
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.local.entity.ImportedListenEntity
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicImportMerge
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * ULTRA-044 review gate: destructive batch removal must refuse until the ledger generation
 * writer and replay-equivalence fixtures land, regardless of what batches the ledger lists.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class LedgerRemovalGateTest {
    @Test
    fun `destructive batch removal stays held`() =
        runBlocking {
            assertThat(LEDGER_DESTRUCTIVE_REMOVAL_ENABLED).isFalse()
            val scope = CoroutineScope(SupervisorJob())
            try {
                val importer =
                    ListeningHistoryImport(
                        context = ApplicationProvider.getApplicationContext(),
                        scope = scope,
                        engine = mockk<MusicBrainEngine>(relaxed = true),
                        catalog = mockk<FavouriteArtistCatalog>(relaxed = true),
                        ledgerDao = mockk<ImportedListenDao>(relaxed = true),
                        generationDao = mockk<LedgerGenerationDao>(relaxed = true),
                    )

                assertThat(importer.removeImportedBatch("any-batch")).isFalse()
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `a likes-only first batch still pins the ledger base snapshot and its row`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val scope = CoroutineScope(SupervisorJob())
            try {
                val engine = mockk<MusicBrainEngine>(relaxed = true)
                coEvery { engine.totalPlays() } returns 0
                coEvery { engine.ownTrackPlays() } returns emptyList()
                coEvery { engine.brainSnapshotBytes() } returns byteArrayOf(1, 2, 3)
                coEvery { engine.mergeImportedHistory(any(), any()) } returns MusicImportMerge(0, 0, 0)
                val inserted = mutableListOf<ImportedListenEntity>()
                val ledgerDao = mockk<ImportedListenDao>(relaxed = true)
                coEvery { ledgerDao.countAll() } returns 0
                coEvery { ledgerDao.insertAll(any()) } answers { inserted += firstArg<List<ImportedListenEntity>>() }
                val importer =
                    ListeningHistoryImport(
                        context = context,
                        scope = scope,
                        engine = engine,
                        catalog = mockk<FavouriteArtistCatalog>(relaxed = true),
                        ledgerDao = ledgerDao,
                        generationDao = mockk<LedgerGenerationDao>(relaxed = true),
                    )
                val like =
                    TakeoutLike(
                        videoId = "vid1",
                        title = "Saved Song",
                        channelName = "Artist",
                        channelId = "UCa",
                        likedAt = 1_800_000_000_000L,
                        isMusic = true,
                    )

                val learned = importer.learnTakeout(emptyList(), listOf(like))

                assertThat(learned).isEqualTo(0)
                assertThat(inserted.single().kind).isEqualTo("LIKE")
                assertThat(inserted.single().batchId).isNotEqualTo("native")
                assertThat(ListenFingerprintStore(context).baseSnapshot()).isEqualTo(byteArrayOf(1, 2, 3))
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `the gate refuses before deleting rows, rebuilding or touching fingerprints`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val prints = ListenFingerprintStore(context)
            prints.saveBaseSnapshot(byteArrayOf(9, 8, 7))
            val scope = CoroutineScope(SupervisorJob())
            try {
                val engine = mockk<MusicBrainEngine>(relaxed = true)
                val ledgerDao = mockk<ImportedListenDao>(relaxed = true)
                coEvery { ledgerDao.countInBatch("b1") } returns 2
                val importer =
                    ListeningHistoryImport(
                        context = context,
                        scope = scope,
                        engine = engine,
                        catalog = mockk<FavouriteArtistCatalog>(relaxed = true),
                        ledgerDao = ledgerDao,
                        generationDao = mockk<LedgerGenerationDao>(relaxed = true),
                    )

                assertThat(importer.removeImportedBatch("b1")).isFalse()

                coVerify(exactly = 0) { ledgerDao.deleteBatch(any()) }
                coVerify(exactly = 0) { engine.rebuildFromLedger(any(), any(), any()) }
                coVerify(exactly = 0) { engine.brainSnapshotBytes() }
                assertThat(prints.baseSnapshot()).isEqualTo(byteArrayOf(9, 8, 7))
            } finally {
                scope.cancel()
            }
        }
}
