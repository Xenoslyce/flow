package io.github.aedev.flow.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import io.github.aedev.flow.data.local.entity.ImportedListenEntity

/** One imported batch as listed for review/removal (ULTRA-044). */
data class ImportedBatchSummary(
    val batchId: String,
    val count: Int,
    val firstAtMs: Long,
    val lastAtMs: Long,
)

@Dao
interface ImportedListenDao {
    @Insert
    suspend fun insertAll(events: List<ImportedListenEntity>)

    @Query("DELETE FROM imported_listen_events WHERE batchId = :batchId")
    suspend fun deleteBatch(batchId: String)

    /** Apply order (insertion id), which replay must follow to reproduce the brain. */
    @Query("SELECT * FROM imported_listen_events ORDER BY id ASC")
    suspend fun allEvents(): List<ImportedListenEntity>

    @Query("SELECT COUNT(*) FROM imported_listen_events")
    suspend fun countAll(): Int

    @Query(
        "SELECT batchId, COUNT(*) AS count, MIN(atMs) AS firstAtMs, MAX(atMs) AS lastAtMs " +
            "FROM imported_listen_events GROUP BY batchId ORDER BY firstAtMs ASC",
    )
    suspend fun batchSummaries(): List<ImportedBatchSummary>

    @Query("SELECT COUNT(*) FROM imported_listen_events WHERE batchId = :batchId")
    suspend fun countInBatch(batchId: String): Int
}
