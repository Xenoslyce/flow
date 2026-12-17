package io.github.aedev.flow.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.local.entity.LedgerGenerationEntity

/** Generation pointer and versioned import operations for reversible learning (ULTRA-044). */
@Dao
interface LedgerGenerationDao {
    @Query("SELECT * FROM ledger_generation WHERE id = 1")
    suspend fun current(): LedgerGenerationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGeneration(generation: LedgerGenerationEntity)

    @Query("SELECT * FROM import_ledger_operations ORDER BY sequence ASC")
    suspend fun operations(): List<ImportLedgerOperationEntity>

    @Query("SELECT * FROM import_ledger_operations WHERE batchId = :batchId")
    suspend fun operation(batchId: String): ImportLedgerOperationEntity?

    @Query("SELECT COALESCE(MAX(sequence), 0) FROM import_ledger_operations")
    suspend fun maxSequence(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOperation(operation: ImportLedgerOperationEntity)

    @Query("DELETE FROM imported_listen_events WHERE batchId = :batchId")
    suspend fun deleteBatchRows(batchId: String)

    @Query("UPDATE import_ledger_operations SET removedAtMs = :removedAtMs WHERE batchId = :batchId")
    suspend fun markRemoved(
        batchId: String,
        removedAtMs: Long,
    )

    /**
     * Commits one generation pointer and, when a batch is removed, its row deletion and operation
     * tombstone in one Room transaction: either the new pointer and lineage land together or the
     * previous generation stays authoritative.
     */
    @Transaction
    suspend fun commitGeneration(
        generation: LedgerGenerationEntity,
        removedBatchId: String? = null,
        removedAtMs: Long? = null,
    ) {
        if (removedBatchId != null && removedAtMs != null) {
            deleteBatchRows(removedBatchId)
            markRemoved(removedBatchId, removedAtMs)
        }
        upsertGeneration(generation)
    }
}
