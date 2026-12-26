package io.github.aedev.flow.data.recommendation.catchup

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.local.dao.HistorySong
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.meaning.MeaningMemory
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.data.recommendation.music.songKey
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import io.github.aedev.flow.utils.ThumbnailUrlResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Milestone 2): brings the mood and lyrics models up to date with your whole listening history, Last.fm imports
 * included, not only the songs you play from now on. [HistoryCatchUpWorker] runs it about every 15 minutes on Wi-Fi.
 * Each run does a bounded slice, most-played songs first: mood reads downloaded songs straight from their files first,
 * then streams [MOOD_STREAMS] more; lyrics reads [LYRICS_PER_RUN]. A song known only by name is found with one search,
 * [LOOKUPS] at most per run, and kept only when [SongIdentity.sameSong] agrees. The pace keeps YouTube from seeing
 * anything like a scraper.
 */
@Singleton
class HistoryCatchUp
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val listens: ImportedListenDao,
        private val downloads: DownloadDao,
        private val moods: MoodMemory,
        private val meanings: MeaningMemory,
        private val client: OkHttpClient,
    ) {
        private val moodTried by lazy { TriedSongs(ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, MOOD_TRIED_FILE)) }
        private val lyricsTried by lazy { TriedSongs(ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, LYRICS_TRIED_FILE)) }
        private var lookups = 0

        /** One slice of catch-up; false when both models are off, so there's nothing to schedule. */
        suspend fun run(): Boolean {
            moods.start()
            meanings.start()
            val mood = on(moods.state)
            val meaning = on(meanings.state)
            if (!mood && !meaning) return false
            val deadline = System.currentTimeMillis() + BUDGET_MS
            lookups = 0
            try {
                if (mood) moodFromDownloads(deadline)
                val songs =
                    listens
                        .historySongs(MAX_SONGS)
                        .map(::track)
                        .distinctBy { it.songKey() }
                        .filter { it.songKey().isNotEmpty() }
                if (meaning) lyrics(songs, deadline)
                if (mood) moodFromStreams(songs, deadline)
            } finally {
                moodTried.save()
                lyricsTried.save()
            }
            return true
        }

        private suspend fun moodFromDownloads(deadline: Long) {
            var done = 0
            for (song in downloads.completedAudioSongs()) {
                if (done >= DOWNLOADED_PER_RUN || System.currentTimeMillis() > deadline) return
                val key = track(HistorySong(song.artist, song.title, song.videoId, 0)).songKey()
                val hash = HistoryKeys.hash(key)
                if (key.isEmpty() || moods.heard(key) || moodTried.contains(hash)) continue
                attempt { MoodHead.fromDownload(context, song.filePath)?.let { moods.listenTo(key, it.samples, it.rate) } }
                moodTried.add(hash)
                done++
            }
        }

        private suspend fun lyrics(
            songs: List<MusicTrack>,
            deadline: Long,
        ) {
            var done = 0
            for (song in songs) {
                if (done >= LYRICS_PER_RUN || System.currentTimeMillis() > deadline) return
                val hash = HistoryKeys.hash(song.songKey())
                if (lyricsTried.contains(hash) || (song.videoId.isNotBlank() && meanings.knows(song.videoId))) continue
                val found = withId(song) ?: continue
                found.getOrNull()?.let { track -> if (!meanings.knows(track.videoId)) attempt { meanings.readNow(track) } }
                lyricsTried.add(hash)
                done++
            }
        }

        private suspend fun moodFromStreams(
            songs: List<MusicTrack>,
            deadline: Long,
        ) {
            var done = 0
            for (song in songs) {
                if (done >= MOOD_STREAMS || System.currentTimeMillis() > deadline) return
                val key = song.songKey()
                val hash = HistoryKeys.hash(key)
                if (moods.heard(key) || moodTried.contains(hash)) continue
                val found = withId(song) ?: continue
                found.getOrNull()?.let { track ->
                    attempt { MoodHead.listen(client, track.videoId, context.cacheDir)?.let { moods.listenTo(key, it.samples, it.rate) } }
                }
                moodTried.add(hash)
                done++
                delay(STREAM_GAP_MS)
            }
        }

        /**
         * [song] with a YouTube id: its own, or one found by searching its artist and title. A success holding null means
         * the search found no copy of this song; null means the search couldn't run, so the song is left for later.
         */
        private suspend fun withId(song: MusicTrack): Result<MusicTrack?>? {
            if (song.videoId.isNotBlank()) return Result.success(song)
            if (lookups >= LOOKUPS) return null
            lookups++
            val results =
                withTimeoutOrNull(LOOKUP_MS) {
                    runCatching { YouTubeMusicService.searchMusic("${song.artist} ${song.title}", SEARCH_LIMIT) }.getOrNull()
                } ?: return null
            val match = results.firstOrNull { SongIdentity.sameSong(song.title, song.artist, it.title, it.artist) }
            return Result.success(match?.copy(title = song.title, artist = song.artist))
        }

        private suspend fun attempt(block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Catch-up step failed", e)
            }
        }

        /** Whether a model is on, once it has had a moment to load. */
        private suspend fun on(state: StateFlow<ModelState>): Boolean =
            withTimeoutOrNull(SETTLE_MS) {
                while (state.value !is ModelState.On) delay(POLL_MS)
                true
            } ?: false

        private fun track(song: HistorySong): MusicTrack {
            val id = song.videoId.orEmpty()
            return MusicTrack(
                videoId = id,
                title = song.title,
                artist = song.artist,
                thumbnailUrl = ThumbnailUrlResolver.buildFallbackYoutubeThumbnail(id),
                duration = 0,
            )
        }

        private companion object {
            const val TAG = "HistoryCatchUp"

            // Fork: v2 since the mood model keeps full fingerprints, so songs tried before are heard once more.
            const val MOOD_TRIED_FILE = "mood_catch_up_v2.bin"
            const val LYRICS_TRIED_FILE = "lyrics_catch_up_v1.bin"
            const val MAX_SONGS = 50_000
            const val BUDGET_MS = 8 * 60_000L
            const val DOWNLOADED_PER_RUN = 80
            const val LYRICS_PER_RUN = 40
            const val MOOD_STREAMS = 8
            const val LOOKUPS = 12
            const val LOOKUP_MS = 8_000L
            const val SEARCH_LIMIT = 5
            const val STREAM_GAP_MS = 3_000L
            const val SETTLE_MS = 15_000L
            const val POLL_MS = 250L
        }
    }
