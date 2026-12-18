package io.github.aedev.flow.data.scrobble.history

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.TakeoutLike
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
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
import java.io.File

/**
 * ULTRA-044 crash/recovery fixtures: a corrupt journal or an unreadable recovery snapshot must
 * fail closed before any learning (journal, ledger and brain untouched), never clear the evidence.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class ImportRecoveryFixtureTest {
    private val like =
        TakeoutLike(
            videoId = "vid1",
            title = "Saved Song",
            channelName = "Artist",
            channelId = "UCa",
            likedAt = 1_800_000_000_000L,
            isMusic = true,
        )

    private fun journalFile(context: Application): File {
        val dir = ProfileFiles.dataStore(context, StoreScope.PROFILE_PRIVATE, "flow_listen_imports_v1.bin").parentFile
        dir.mkdirs()
        return File(dir, "flow_listen_imports_journal.bin")
    }

    private fun importer(
        context: Application,
        engine: MusicBrainEngine,
        ledgerDao: ImportedListenDao,
        scope: CoroutineScope,
    ) = ListeningHistoryImport(
        context = context,
        scope = scope,
        engine = engine,
        catalog = mockk<FavouriteArtistCatalog>(relaxed = true),
        ledgerDao = ledgerDao,
        generationDao = mockk<LedgerGenerationDao>(relaxed = true),
    )

    @Test
    fun `a corrupt journal refuses new learning and keeps the file untouched`() =
        runBlocking<Unit> {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val file = journalFile(context)
            val corrupt = byteArrayOf(9, 9, 9)
            file.writeBytes(corrupt)
            val engine = mockk<MusicBrainEngine>(relaxed = true)
            val ledgerDao = mockk<ImportedListenDao>(relaxed = true)
            val scope = CoroutineScope(SupervisorJob())
            try {
                val result = runCatching { importer(context, engine, ledgerDao, scope).learnTakeout(emptyList(), listOf(like)) }

                assertThat(result.isFailure).isTrue()
                assertThat(file.readBytes()).isEqualTo(corrupt)
                coVerify(exactly = 0) { engine.mergeImportedHistory(any(), any()) }
                coVerify(exactly = 0) { ledgerDao.insertAll(any()) }
            } finally {
                scope.cancel()
                file.delete()
            }
        }

    @Test
    fun `an unreadable recovery snapshot refuses learning and keeps the journal for retry`() =
        runBlocking<Unit> {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val prints = ListenFingerprintStore(context)
            prints.writeJournal(ImportJournal(longArrayOf(123L), byteArrayOf(1, 2, 3)))
            val before = prints.readJournalState()
            assertThat(before).isInstanceOf(ListenFingerprintStore.JournalState.Valid::class.java)
            val engine = mockk<MusicBrainEngine>(relaxed = true)
            coEvery { engine.restoreBrainSnapshot(any()) } returns false
            val ledgerDao = mockk<ImportedListenDao>(relaxed = true)
            val scope = CoroutineScope(SupervisorJob())
            try {
                val result = runCatching { importer(context, engine, ledgerDao, scope).learnTakeout(emptyList(), listOf(like)) }

                assertThat(result.isFailure).isTrue()
                assertThat(prints.readJournalState()).isEqualTo(before)
                coVerify(exactly = 0) { engine.mergeImportedHistory(any(), any()) }
                coVerify(exactly = 0) { ledgerDao.insertAll(any()) }
            } finally {
                scope.cancel()
                prints.clearJournal()
            }
        }
}
