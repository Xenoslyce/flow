package io.github.aedev.flow.data.local.dao

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The import ledger (ULTRA-044): batches insert, list oldest-first, and delete independently —
 * the storage half of batch removal. Brain rebuild semantics live in ListeningHistoryImport.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class ImportedListenDaoTest {
    private fun db(): AppDatabase =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun row(
        batchId: String,
        atMs: Long,
        kind: String = "LISTEN",
    ) = io.github.aedev.flow.data.local.entity.ImportedListenEntity(
        batchId = batchId,
        source = "LASTFM",
        kind = kind,
        artist = "Artist",
        title = "Title $atMs",
        atMs = atMs,
    )

    @Test
    fun `batches list oldest first and delete independently`() =
        runTest {
            val database = db()
            try {
                val dao = database.importedListenDao()
                dao.insertAll(listOf(row("b2", 200L), row("b1", 100L), row("b1", 150L, kind = "LIKE")))

                val summaries = dao.batchSummaries()
                assertThat(summaries.map { it.batchId }).containsExactly("b1", "b2").inOrder()
                assertThat(summaries[0].count).isEqualTo(2)
                assertThat(summaries[0].firstAtMs).isEqualTo(100L)
                assertThat(dao.countInBatch("b1")).isEqualTo(2)

                dao.deleteBatch("b1")

                assertThat(dao.batchSummaries().map { it.batchId }).containsExactly("b2")
                assertThat(dao.allEvents().map { it.batchId }).containsExactly("b2")
            } finally {
                database.close()
            }
        }
}
