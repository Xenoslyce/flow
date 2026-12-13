package io.github.aedev.flow.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One kept imported listen/like (ULTRA-044): the ledger that makes imports removable.
 * Rows are written only for plays/likes that survived dedupe, grouped by [batchId] so a whole
 * import can be listed and removed (brain rebuilt by replaying the rest).
 */
@Entity(
    tableName = "imported_listen_events",
    indices = [Index("batchId"), Index("atMs")],
)
data class ImportedListenEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: String,
    /** [io.github.aedev.flow.data.scrobble.history.HistorySource] name. */
    val source: String,
    /** "LISTEN" or "LIKE". */
    val kind: String,
    val artist: String,
    val title: String,
    val atMs: Long,
    val videoId: String? = null,
    val artistId: String? = null,
)
