package io.github.aedev.flow.data.scrobble.history

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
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
                    )

                assertThat(importer.removeImportedBatch("any-batch")).isFalse()
            } finally {
                scope.cancel()
            }
        }
}
