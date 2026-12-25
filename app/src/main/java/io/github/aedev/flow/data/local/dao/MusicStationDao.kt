package io.github.aedev.flow.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class MusicStationDao {
    @Query("SELECT * FROM music_station WHERE id = 0")
    abstract suspend fun station(): MusicStationEntity?

    /** Only whether a station is running: watching it reads one column, not the whole row's JSON. */
    @Query("SELECT active FROM music_station WHERE id = 0")
    abstract fun activeFlow(): Flow<Boolean?>

    @Upsert
    abstract suspend fun upsertStation(station: MusicStationEntity)

    @Query("SELECT songKey FROM music_station_feedback WHERE banned = 1")
    abstract suspend fun bannedKeys(): List<String>

    @Query("SELECT * FROM music_station_feedback WHERE songKey IN (:keys)")
    abstract suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity>

    @Query("SELECT * FROM music_station_feedback WHERE songKey = :key")
    abstract suspend fun feedbackFor(key: String): MusicStationFeedbackEntity?

    @Upsert
    abstract suspend fun upsertFeedback(row: MusicStationFeedbackEntity)

    /** Feedback for [keys], read in chunks under SQLite's bound-variable limit. */
    open suspend fun feedback(keys: Collection<String>): List<MusicStationFeedbackEntity> =
        keys.distinct().chunked(KEY_CHUNK).flatMap { feedbackChunk(it) }

    /** Folds one more signal into the song's row: [skip] and [like] add, [ban] only ever sets. */
    @Transaction
    open suspend fun record(
        songKey: String,
        videoId: String,
        skip: Int,
        like: Int,
        ban: Boolean,
        now: Long,
    ) {
        val row = feedbackFor(songKey) ?: MusicStationFeedbackEntity(songKey = songKey, videoId = videoId, updatedAt = now)
        upsertFeedback(
            row.copy(
                videoId = videoId.ifBlank { row.videoId },
                skips = (row.skips + skip).coerceAtLeast(0),
                likes = (row.likes + like).coerceAtLeast(0),
                banned = row.banned || ban,
                updatedAt = now,
            ),
        )
    }

    /** Fork (ULTRA-003, Dec 12 review): a ban and the reserve without the song commit together or not at all. */
    @Transaction
    open suspend fun banAndSave(
        songKey: String,
        videoId: String,
        now: Long,
        station: MusicStationEntity,
    ) {
        record(songKey, videoId, skip = 0, like = 0, ban = true, now = now)
        upsertStation(station)
    }

    private companion object {
        const val KEY_CHUNK = 500
    }
}
