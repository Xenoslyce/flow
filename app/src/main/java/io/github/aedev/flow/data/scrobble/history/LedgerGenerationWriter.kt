package io.github.aedev.flow.data.scrobble.history

import io.github.aedev.flow.data.local.dao.LedgerGenerationDao
import io.github.aedev.flow.data.local.entity.LedgerGenerationEntity
import java.util.UUID

internal sealed interface GenerationInspection {
    data object Absent : GenerationInspection

    data class Valid(
        val entity: LedgerGenerationEntity,
        val brainBytes: ByteArray,
        val fingerprintsBytes: ByteArray,
        val baseBytes: ByteArray?,
    ) : GenerationInspection

    data class Corrupt(
        val reason: String,
    ) : GenerationInspection
}

/**
 * Durable ledger generation writer (ULTRA-044): writes immutable brain/fingerprint/base files,
 * commits the Room pointer (and any removal tombstone + row deletion) in one transaction, and
 * validates active generations by checksum. A failed commit deletes its staged files so the
 * previous generation stays authoritative; [inspect] fails closed on missing or tampered files.
 */
internal class LedgerGenerationWriter(
    private val dao: LedgerGenerationDao,
    private val files: LedgerGenerationFiles,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    suspend fun current(): LedgerGenerationEntity? = dao.current()

    /** Pins the epoch and its immutable base generation once, even when the ledger has no rows yet. */
    suspend fun ensureEpoch(
        baseBrainBytes: ByteArray,
        fingerprintsBytes: ByteArray,
    ): LedgerGenerationEntity {
        dao.current()?.let { return it }
        val epoch = newId()
        val generationId = newId()
        val baseSha = LedgerGenerationFiles.sha256Hex(baseBrainBytes)
        val fingerprintSha = LedgerGenerationFiles.sha256Hex(fingerprintsBytes)
        val entity =
            LedgerGenerationEntity(
                generationId = generationId,
                epoch = epoch,
                sequence = 0L,
                brainFile = files.brainFile(generationId).name,
                brainSha256 = baseSha,
                fingerprintsFile = files.fingerprintsFile(generationId).name,
                fingerprintsSha256 = fingerprintSha,
                baseSha256 = baseSha,
                reducerVersion = ImportOperationPayload.CURRENT_VERSION,
                committedAtMs = clock(),
            )
        try {
            files.writeBase(epoch, baseBrainBytes)
            files.writeBrain(generationId, baseBrainBytes)
            files.writeFingerprints(generationId, fingerprintsBytes)
            dao.upsertGeneration(entity)
        } catch (t: Throwable) {
            files.deleteGeneration(generationId)
            files.baseFile(epoch).delete()
            throw t
        }
        files.cleanupExcept(generationId, epoch)
        return entity
    }

    /**
     * Commits a new generation pointer; when [removedBatchId] is set its ledger rows are deleted
     * and its operation tombstoned in the same transaction. [expectedEpoch] fences a stale
     * caller against a profile/epoch switch.
     */
    suspend fun commit(
        brainBytes: ByteArray,
        fingerprintsBytes: ByteArray,
        expectedEpoch: String? = null,
        removedBatchId: String? = null,
    ): LedgerGenerationEntity {
        val previous = dao.current()
        if (expectedEpoch != null && previous?.epoch != expectedEpoch) {
            throw IllegalStateException("ledger epoch changed")
        }
        val epoch = previous?.epoch ?: newId()
        val generationId = newId()
        val brainSha = LedgerGenerationFiles.sha256Hex(brainBytes)
        val fingerprintSha = LedgerGenerationFiles.sha256Hex(fingerprintsBytes)
        val entity =
            LedgerGenerationEntity(
                generationId = generationId,
                epoch = epoch,
                sequence = (previous?.sequence ?: 0L) + 1L,
                brainFile = files.brainFile(generationId).name,
                brainSha256 = brainSha,
                fingerprintsFile = files.fingerprintsFile(generationId).name,
                fingerprintsSha256 = fingerprintSha,
                baseSha256 = previous?.baseSha256 ?: brainSha,
                reducerVersion = ImportOperationPayload.CURRENT_VERSION,
                committedAtMs = clock(),
            )
        try {
            if (previous == null) files.writeBase(epoch, brainBytes)
            files.writeBrain(generationId, brainBytes)
            files.writeFingerprints(generationId, fingerprintsBytes)
            dao.commitGeneration(
                generation = entity,
                removedBatchId = removedBatchId,
                removedAtMs = if (removedBatchId != null) clock() else null,
            )
        } catch (t: Throwable) {
            files.deleteGeneration(generationId)
            throw t
        }
        files.cleanupExcept(generationId, epoch)
        return entity
    }

    /** Validates the active generation and cleans orphan staging files on success. */
    suspend fun inspect(): GenerationInspection {
        val entity = dao.current() ?: return GenerationInspection.Absent
        val brain =
            files.readBrain(entity.generationId)
                ?: return GenerationInspection.Corrupt("missing brain generation ${entity.brainFile}")
        if (LedgerGenerationFiles.sha256Hex(brain) != entity.brainSha256) {
            return GenerationInspection.Corrupt("brain checksum mismatch")
        }
        val fingerprints =
            files.readFingerprints(entity.generationId)
                ?: return GenerationInspection.Corrupt("missing fingerprint generation ${entity.fingerprintsFile}")
        if (LedgerGenerationFiles.sha256Hex(fingerprints) != entity.fingerprintsSha256) {
            return GenerationInspection.Corrupt("fingerprint checksum mismatch")
        }
        val base = files.readBase(entity.epoch)
        val expectedBase = entity.baseSha256
        if (expectedBase != null) {
            if (base == null) return GenerationInspection.Corrupt("missing epoch base snapshot")
            if (LedgerGenerationFiles.sha256Hex(base) != expectedBase) {
                return GenerationInspection.Corrupt("epoch base checksum mismatch")
            }
        }
        files.cleanupExcept(entity.generationId, entity.epoch)
        return GenerationInspection.Valid(entity, brain, fingerprints, base)
    }
}
