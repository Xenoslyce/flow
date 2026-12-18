package io.github.aedev.flow.data.scrobble.history

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import io.github.aedev.flow.data.local.TakeoutWatch
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainDiscovery
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicImportMerge
import io.mockk.coEvery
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
 * Production learn path: imported plays reach the detached brain with full history and the
 * committed ledger payload preserves it for replay and removal.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class HistoryImportDiscoveryFixtureTest {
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
        cleanFiles()
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        cleanFiles()
    }

    private fun cleanFiles() {
        ProfileFiles
            .dataStore(context, StoreScope.PROFILE_PRIVATE, "flow_listen_imports_v1.bin")
            .parentFile
            ?.listFiles()
            ?.filter {
                it.name.startsWith("flow_import_ledger_base") ||
                    it.name.startsWith("flow_ledger_generations") ||
                    it.name.startsWith("flow_listen_imports")
            }?.forEach { it.deleteRecursively() }
    }

    @Test
    fun `takeout import populates history in the brain and persists it in the ledger payload`() =
        runBlocking<Unit> {
            val day = 86_400_000L
            val now = System.currentTimeMillis()
            val root = now - 400 * day
            val watches =
                (0 until 10).map { index ->
                    TakeoutWatch(
                        videoId = "vid1",
                        title = "Old Obsession",
                        channelName = "Favourite",
                        channelId = "UCfav",
                        watchedAt = root + index * 120_000L,
                        isMusic = true,
                    )
                }
            var merged: MusicBrain? = null
            val engine = mockk<MusicBrainEngine>(relaxed = true)
            coEvery { engine.totalPlays() } returns 0
            coEvery { engine.ownTrackPlays() } returns emptyList()
            coEvery { engine.brainSnapshotBytes() } returns byteArrayOf(1, 2, 3)
            coEvery { engine.mergeImportedHistory(any(), any()) } answers {
                merged = firstArg()
                MusicImportMerge(newArtists = 1, plays = 10, tracks = 1)
            }
            val importer =
                ListeningHistoryImport(
                    context = context,
                    scope = scope,
                    engine = engine,
                    catalog = mockk<FavouriteArtistCatalog>(relaxed = true),
                    ledgerDao = ledgerDao,
                    generationDao = generationDao,
                )

            val learned = importer.learnTakeout(watches, emptyList())

            assertThat(learned).isEqualTo(10)
            val brain = requireNotNull(merged)
            val history = brain.trackHistory.getValue("vid1")
            assertThat(history.plays).isEqualTo(10)
            assertThat(history.firstPlayedMs).isEqualTo(root)
            assertThat(history.lastPlayedMs).isEqualTo(root + 9 * 120_000L)
            assertThat(history.burstPlays).isEqualTo(10)
            assertThat(brain.trackMeta.getValue("vid1").artistKey).isEqualTo("UCfav")

            val batch = ledgerDao.batchSummaries().single()
            val payload = ImportOperationPayload.decode(requireNotNull(generationDao.operation(batch.batchId)).payloadJson)
            val track =
                requireNotNull(payload)
                    .steps
                    .single()
                    .tracks
                    .single()
            assertThat(track.historyPlays).isEqualTo(10)
            assertThat(track.historyBurstPlays).isEqualTo(10)
            val replayed =
                io.github.aedev.flow.data.recommendation.music.LedgerReplay
                    .detachedImportBrain(requireNotNull(payload))
            assertThat(replayed.trackHistory.getValue("vid1").plays).isEqualTo(10)
            assertThat(MusicBrainDiscovery.forgottenObsessions(replayed, now, 10).map { it.trackId })
                .containsExactly("vid1")
        }
}
