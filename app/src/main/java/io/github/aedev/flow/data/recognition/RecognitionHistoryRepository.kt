package io.github.aedev.flow.data.recognition

import io.github.aedev.flow.data.local.dao.RecognitionHistoryDao
import io.github.aedev.flow.data.local.entity.RecognitionHistoryEntity
import io.github.aedev.flow.data.music.identity.SongGroups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

// Music recognizer is built based on Metrolist's implementation, view https://github.com/MetrolistGroup/Metrolist

@Singleton
class RecognitionHistoryRepository
    @Inject
    constructor(
        private val dao: RecognitionHistoryDao,
    ) {
        /** Every recognition, repeats included; Replay counts how often each song was recognized. */
        val history: Flow<List<RecognitionHistoryEntity>> = dao.getAll()

        /** One row per song, newest first: recognizing a song again moves it up instead of adding a row. */
        fun search(query: String): Flow<List<RecognitionHistoryEntity>> =
            (if (query.isBlank()) dao.getAll() else dao.search(query.trim()))
                .map { rows -> songs(rows).map(::shown) }
                .flowOn(Dispatchers.Default)

        suspend fun save(result: RecognitionResult): Long =
            dao.insert(
                RecognitionHistoryEntity(
                    trackId = result.trackId,
                    title = result.title,
                    artist = result.artist,
                    album = result.album,
                    coverArtUrl = result.coverArtUrl,
                    coverArtHqUrl = result.coverArtHqUrl,
                    genre = result.genre,
                    releaseDate = result.releaseDate,
                    label = result.label,
                    shazamUrl = result.shazamUrl,
                    appleMusicUrl = result.appleMusicUrl,
                    spotifyUrl = result.spotifyUrl,
                    isrc = result.isrc,
                    youtubeVideoId = result.youtubeVideoId,
                ),
            )

        /** REPLACE keeps the row at [id] when Odesli later fills in a YouTube id. */
        suspend fun updateYoutubeVideoId(
            id: Long,
            videoId: String,
        ) {
            val row = dao.getById(id) ?: return
            dao.insert(row.copy(youtubeVideoId = videoId))
        }

        suspend fun setLiked(
            id: Long,
            liked: Boolean,
        ) = dao.setLiked(id, liked)

        /** Removes [id] and every other recognition of the same song, since the list shows them as one row. */
        suspend fun delete(id: Long) {
            val all = dao.getAll().first()
            val song = songs(all).firstOrNull { group -> group.any { it.id == id } } ?: return dao.delete(id)
            song.forEach { dao.delete(it.id) }
        }

        private fun songs(rows: List<RecognitionHistoryEntity>) =
            SongGroups.of(rows, RecognitionHistoryEntity::title, RecognitionHistoryEntity::artist) { listOf(it.trackId, it.isrc) }

        /** The newest recognition of a song, liked if any was and with any YouTube id one found. */
        private fun shown(song: List<RecognitionHistoryEntity>): RecognitionHistoryEntity {
            val newest = song.first()
            return newest.copy(
                liked = song.any { it.liked },
                youtubeVideoId = newest.youtubeVideoId ?: song.firstNotNullOfOrNull { it.youtubeVideoId },
            )
        }

        suspend fun clearAll() = dao.clearAll()
    }
