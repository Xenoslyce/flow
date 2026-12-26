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

/** An imported play known only by artist and title (fork, Milestone 2 A0). */
data class TextOnlyListen(
    val artist: String,
    val title: String,
    val atMs: Long,
)

/** Fork (Milestone 2, A9): a listen or a skip, for the next-song model, with the YouTube id it was played or matched as. */
data class LedgerPlay(
    val artist: String,
    val title: String,
    val atMs: Long,
    val kind: String,
    val videoId: String? = null,
)

/** Fork (Milestone 2): one song of your listening history, how often you played it, and any YouTube id it played as. */
data class HistorySong(
    val artist: String,
    val title: String,
    val videoId: String? = null,
    val plays: Int,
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

    /** Imported plays that never got a YouTube id, oldest first, a page at a time (fork, Milestone 2 A0). */
    @Query(
        "SELECT artist, title, atMs FROM imported_listen_events WHERE kind = 'LISTEN' AND source != 'NATIVE' " +
            "AND (videoId IS NULL OR videoId = '') ORDER BY atMs ASC, id ASC LIMIT :limit OFFSET :offset",
    )
    suspend fun textOnlyListens(
        limit: Int,
        offset: Int,
    ): List<TextOnlyListen>

    @Query("SELECT COUNT(*) FROM imported_listen_events")
    suspend fun countAll(): Int

    /** Fork (Milestone 2, A9): every listen and skip, imported or played here, oldest first, for the next-song model. */
    @Query(
        "SELECT artist, title, atMs, kind, videoId FROM imported_listen_events WHERE kind IN ('LISTEN', 'SKIP') " +
            "ORDER BY atMs ASC, id ASC LIMIT :limit OFFSET :offset",
    )
    suspend fun listensAndSkips(
        limit: Int,
        offset: Int,
    ): List<LedgerPlay>

    /** The newest [limit] listens, newest first. */
    @Query("SELECT artist, title, atMs FROM imported_listen_events WHERE kind = 'LISTEN' ORDER BY atMs DESC, id DESC LIMIT :limit")
    suspend fun latestListens(limit: Int): List<TextOnlyListen>

    @Query("SELECT COUNT(*) FROM imported_listen_events WHERE kind = 'LISTEN'")
    suspend fun countListens(): Int

    @Query(
        "SELECT batchId, COUNT(*) AS count, MIN(atMs) AS firstAtMs, MAX(atMs) AS lastAtMs " +
            "FROM imported_listen_events GROUP BY batchId ORDER BY firstAtMs ASC",
    )
    suspend fun batchSummaries(): List<ImportedBatchSummary>

    @Query("SELECT COUNT(*) FROM imported_listen_events WHERE batchId = :batchId")
    suspend fun countInBatch(batchId: String): Int

    /** Fork (Milestone 2): every song you've played, here or imported, most played first, for the models' catch-up. */
    @Query(
        "SELECT artist, title, MAX(videoId) AS videoId, COUNT(*) AS plays FROM imported_listen_events WHERE kind = 'LISTEN' " +
            "GROUP BY LOWER(artist), LOWER(title) ORDER BY plays DESC LIMIT :limit",
    )
    suspend fun historySongs(limit: Int): List<HistorySong>
}
