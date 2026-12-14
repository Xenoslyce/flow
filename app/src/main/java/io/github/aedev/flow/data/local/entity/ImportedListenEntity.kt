package io.github.aedev.flow.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One kept learned event (ULTRA-044): imports by batch, native listens under batch "native".
 * Rows are written only for listens/likes/skips the brain actually applied, in apply order, so
 * removal rebuilds exactly: base snapshot + replay of everything that remains.
 */
@Entity(
    tableName = "imported_listen_events",
    indices = [Index("batchId"), Index("atMs")],
)
data class ImportedListenEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: String,
    /** HistorySource name for imports; "NATIVE" for on-device learning events. */
    val source: String,
    /** "LISTEN", "LIKE" or "SKIP". */
    val kind: String,
    val artist: String,
    val title: String,
    val atMs: Long,
    val videoId: String? = null,
    val artistId: String? = null,
    /** Engine artist key at apply time (native rows); null recomputes from [artist]/[artistId]. */
    val artistKey: String? = null,
    /** Played fraction x1000 at apply time, so replay rebooks the same milestones. */
    @ColumnInfo(defaultValue = "1000")
    val pctPermille: Int = 1000,
    val genre: String? = null,
    val thumbnail: String? = null,
    val album: String? = null,
)
