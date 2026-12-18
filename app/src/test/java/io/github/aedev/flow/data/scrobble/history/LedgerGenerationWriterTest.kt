package io.github.aedev.flow.data.scrobble.history

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.local.entity.ImportedListenEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * ULTRA-044 generation writer fixtures: immutable staged files, checksum-validated recovery,
 * transactional pointer/tombstone commits, and fail-closed corruption handling.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class LedgerGenerationWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var dao: LedgerGenerationDao
    private lateinit var root: File
    private var clock = 1_000L
    private var ids = 0

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = db.ledgerGenerationDao()
        root = temp.newFolder("generations")
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun writer() =
        LedgerGenerationWriter(
            dao = dao,
            files = LedgerGenerationFiles(root),
            clock = {
                clock += 100L
                clock
            },
            newId = {
                ids++
                "id-$ids"
            },
        )

    private fun event(
        batchId: String,
        title: String = "Song",
    ) = ImportedListenEntity(
        batchId = batchId,
        source = "LASTFM",
        kind = "LISTEN",
        artist = "Artist",
        title = title,
        atMs = 1_700_000_000_000L,
    )

    private fun operation(batchId: String) =
        ImportLedgerOperationEntity(
            batchId = batchId,
            sequence = 1,
            schemaVersion = 1,
            replayNowMs = 10,
            mergeNowMs = 20,
            payloadJson = "{}",
            committedAtMs = 20,
        )

    @Test
    fun `epoch marker is pinned even with no rows and commits advance generations`() =
        runBlocking<Unit> {
            val writer = writer()

            val epoch = writer.ensureEpoch(byteArrayOf(1, 2, 3), byteArrayOf(9))
            val same = writer.ensureEpoch(byteArrayOf(7, 7, 7), byteArrayOf(8))
            val committed = writer.commit(byteArrayOf(4, 5), byteArrayOf(6), expectedEpoch = epoch.epoch)

            assertThat(same.epoch).isEqualTo(epoch.epoch)
            assertThat(committed.epoch).isEqualTo(epoch.epoch)
            assertThat(committed.sequence).isEqualTo(1L)
            val inspection = writer.inspect()
            assertThat(inspection).isInstanceOf(GenerationInspection.Valid::class.java)
            val valid = inspection as GenerationInspection.Valid
            assertThat(valid.entity).isEqualTo(committed)
            assertThat(valid.brainBytes).isEqualTo(byteArrayOf(4, 5))
            assertThat(valid.fingerprintsBytes).isEqualTo(byteArrayOf(6))
            assertThat(valid.baseBytes).isEqualTo(byteArrayOf(1, 2, 3))
            assertThat(root.listFiles()!!.map { it.name }.toSet())
                .containsExactly(valid.entity.brainFile, valid.entity.fingerprintsFile, "base_${epoch.epoch}.brain")
        }

    @Test
    fun `removal commit deletes batch rows and tombstones its operation in one transaction`() =
        runBlocking<Unit> {
            val writer = writer()
            db.importedListenDao().insertAll(listOf(event("b1"), event("b1", "Second"), event("b2")))
            dao.upsertOperation(operation("b1"))
            dao.upsertOperation(operation("b2"))
            val epoch = writer.ensureEpoch(byteArrayOf(1), byteArrayOf(1))

            val committed =
                writer.commit(
                    brainBytes = byteArrayOf(2),
                    fingerprintsBytes = byteArrayOf(2),
                    expectedEpoch = epoch.epoch,
                    removedBatchId = "b1",
                )

            assertThat(committed.sequence).isEqualTo(1L)
            assertThat(db.importedListenDao().countInBatch("b1")).isEqualTo(0)
            assertThat(db.importedListenDao().countInBatch("b2")).isEqualTo(1)
            assertThat(dao.operation("b1")?.removedAtMs).isNotNull()
            assertThat(dao.operation("b2")?.removedAtMs).isNull()
            assertThat(writer.inspect()).isInstanceOf(GenerationInspection.Valid::class.java)
        }

    @Test
    fun `stale epoch commit leaves previous generation and rows untouched`() =
        runBlocking<Unit> {
            val writer = writer()
            db.importedListenDao().insertAll(listOf(event("b1")))
            dao.upsertOperation(operation("b1"))
            val epoch = writer.ensureEpoch(byteArrayOf(1), byteArrayOf(1))
            val before = writer.current()
            val filesBefore = root.listFiles()!!.map { it.name }.toSet()

            val failed =
                runCatching {
                    writer.commit(
                        brainBytes = byteArrayOf(9),
                        fingerprintsBytes = byteArrayOf(9),
                        expectedEpoch = "other-epoch",
                        removedBatchId = "b1",
                    )
                }

            assertThat(failed.isFailure).isTrue()
            assertThat(writer.current()).isEqualTo(before)
            assertThat(db.importedListenDao().countInBatch("b1")).isEqualTo(1)
            assertThat(dao.operation("b1")?.removedAtMs).isNull()
            assertThat(root.listFiles()!!.map { it.name }.toSet()).isEqualTo(filesBefore)
            assertThat(epoch.generationId).isEqualTo(before?.generationId)
        }

    @Test
    fun `inspect fails closed on corrupt or missing generation files`() =
        runBlocking<Unit> {
            val writer = writer()
            assertThat(writer.inspect()).isEqualTo(GenerationInspection.Absent)
            val epoch = writer.ensureEpoch(byteArrayOf(1, 2), byteArrayOf(3))
            val committed = writer.commit(byteArrayOf(4, 5), byteArrayOf(6), expectedEpoch = epoch.epoch)
            val files = LedgerGenerationFiles(root)

            files.brainFile(committed.generationId).writeBytes(byteArrayOf(0))
            val corruptBrain = writer.inspect()
            assertThat(corruptBrain).isInstanceOf(GenerationInspection.Corrupt::class.java)
            assertThat((corruptBrain as GenerationInspection.Corrupt).reason).contains("brain checksum")

            files.brainFile(committed.generationId).delete()
            val missingBrain = writer.inspect()
            assertThat((missingBrain as GenerationInspection.Corrupt).reason).contains("missing brain")

            files.writeBrain(committed.generationId, byteArrayOf(4, 5))
            files.fingerprintsFile(committed.generationId).delete()
            val missingPrints = writer.inspect()
            assertThat((missingPrints as GenerationInspection.Corrupt).reason).contains("missing fingerprint")
        }
}
