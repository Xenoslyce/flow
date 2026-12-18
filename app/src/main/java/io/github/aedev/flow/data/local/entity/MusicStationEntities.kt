package io.github.aedev.flow.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * The station row (OMEGA 10.6): the station that is playing, or last played, with its seeds,
 * depth, weights and the songs it already emitted, so a relaunch carries on from the next batch.
 * One row, [id] [CURRENT]. The list columns hold JSON written by the station store.
 */
@Entity(tableName = "music_station")
data class MusicStationEntity(
    @PrimaryKey val id: Int = CURRENT,
    val seeds: String,
    val depth: Int,
    val weights: String,
    val filledDepth: Int,
    /** The ordered reserve the next batch is taken from, with the offered-but-unplayed songs. */
    val pending: String,
    /** Song keys the station already played, oldest first. */
    val emitted: String,
    /** Artist keys of the last songs, for the diversity window across batches. */
    val recentArtists: String,
    val active: Boolean,
    val startedAt: Long,
    val updatedAt: Long,
) {
    companion object {
        const val CURRENT = 0
    }
}

/**
 * What the listener told a station about one song (OMEGA 10.5): a play cut short under the skip
 * threshold counts against it, a like for it, and a ban keeps it off every station for good.
 */
@Entity(tableName = "music_station_feedback", indices = [Index("banned")])
data class MusicStationFeedbackEntity(
    @PrimaryKey val songKey: String,
    val videoId: String,
    val skips: Int = 0,
    val likes: Int = 0,
    val banned: Boolean = false,
    val updatedAt: Long,
)
