package io.github.aedev.flow.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Durable ledger generation pointer (ULTRA-044 generation writer): one row names the immutable
 * brain/fingerprint generation files, the ledger epoch and the commit sequence that produced it.
 * A committed pointer is the only source of truth; files not named by it are staged or stale.
 */
@Entity(tableName = "ledger_generation")
data class LedgerGenerationEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val generationId: String,
    val epoch: String,
    val sequence: Long,
    val brainFile: String,
    val brainSha256: String,
    val fingerprintsFile: String,
    val fingerprintsSha256: String,
    val baseSha256: String?,
    val reducerVersion: Int,
    val committedAtMs: Long,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

/**
 * One committed history import operation (ULTRA-044 generation writer): the versioned replay
 * payload that reproduces the detached import brain and its merge clock, so a rebuild uses the
 * same import reducers as live learning instead of booking imports as native signals.
 */
@Entity(
    tableName = "import_ledger_operations",
    indices = [Index("sequence")],
)
data class ImportLedgerOperationEntity(
    @PrimaryKey val batchId: String,
    val sequence: Long,
    val schemaVersion: Int,
    val replayNowMs: Long,
    val mergeNowMs: Long,
    val payloadJson: String,
    val committedAtMs: Long,
    /** Tombstone: set when the batch was removed; rows and files rebuild without it. */
    val removedAtMs: Long? = null,
)
