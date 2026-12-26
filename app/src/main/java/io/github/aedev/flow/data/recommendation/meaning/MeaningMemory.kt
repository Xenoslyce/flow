package io.github.aedev.flow.data.recommendation.meaning

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.lyrics.LyricsHelper
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.catchup.HistoryCatchUpWorker
import io.github.aedev.flow.data.recommendation.models.MatchCheck
import io.github.aedev.flow.data.recommendation.models.MatchScore
import io.github.aedev.flow.data.recommendation.models.ModelDownload
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.utils.ThumbnailUrlResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Fork (Milestone 2): the meaning model. Off until you turn it on; then it downloads potion-base-8M once, and each
 * song you play past [READ_FROM_MS] has its lyrics read (the same lyrics the player shows, fetched the same way) and
 * their meaning kept on this phone. Music search then also finds your songs by what they're about.
 */
@Singleton
class MeaningMemory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope private val scope: CoroutineScope,
        private val client: OkHttpClient,
        private val lyrics: Provider<LyricsHelper>,
    ) {
        private val index = MeaningIndex(DIM)
        private val started = AtomicBoolean(false)
        private val _state = MutableStateFlow<ModelState>(ModelState.Off)
        val state: StateFlow<ModelState> = _state.asStateFlow()
        private val loading = Mutex()
        private val tried = HashSet<String>()
        private var model: MeaningModel? = null
        private var reading: Job? = null

        private val modelFile get() = ProfileFiles.file(context, StoreScope.DEVICE, MODEL_FILE)
        private val tokenizerFile get() = ProfileFiles.file(context, StoreScope.DEVICE, TOKENIZER_FILE)
        private val indexFile get() = ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, INDEX_FILE)

        private fun downloaded() =
            ModelDownload.present(MeaningFile.MODEL, modelFile) && ModelDownload.present(MeaningFile.TOKENIZER, tokenizerFile)

        /** Starts with the music service: loads what was read before and, if the model is here, keeps reading. */
        fun start() {
            if (!started.compareAndSet(false, true)) return
            scope.launch(Dispatchers.IO) {
                runCatching { index.read(indexFile) }.onFailure { Log.w(TAG, "Meaning index not read", it) }
                if (downloaded()) on()
            }
        }

        fun turnOn() {
            start()
            if (_state.value is ModelState.Downloading) return
            scope.launch(Dispatchers.IO) {
                try {
                    val total = MeaningFile.MODEL.size + MeaningFile.TOKENIZER.size
                    if (!ModelDownload.present(MeaningFile.TOKENIZER, tokenizerFile)) {
                        ModelDownload.fetch(client, MeaningFile.TOKENIZER, tokenizerFile) { progress(it, total) }
                    }
                    if (!ModelDownload.present(MeaningFile.MODEL, modelFile)) {
                        ModelDownload.fetch(client, MeaningFile.MODEL, modelFile) { progress(MeaningFile.TOKENIZER.size + it, total) }
                    }
                    on()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Meaning model download failed", e)
                    _state.value = ModelState.Failed
                }
            }
        }

        /** Turns the model off and deletes it; songs already read stay searchable once it's back on. */
        fun turnOff() {
            reading?.cancel()
            scope.launch(Dispatchers.IO) {
                loading.withLock { model = null }
                modelFile.delete()
                tokenizerFile.delete()
                _state.value = ModelState.Off
            }
        }

        /** Songs you've played whose lyrics are about [query], closest first; empty while the model is off. */
        suspend fun search(query: String): List<MusicTrack> =
            withContext(Dispatchers.Default) {
                if (_state.value !is ModelState.On || index.size == 0) return@withContext emptyList()
                val asked = query.trim().replace(LEAD_IN, "")
                if (asked.split(' ').count { it.isNotBlank() } < MIN_WORDS) return@withContext emptyList()
                val vector = loaded()?.embed(asked) ?: return@withContext emptyList()
                index.search(vector, RESULTS, FLOOR).map {
                    MusicTrack(
                        videoId = it.videoId,
                        title = it.title,
                        artist = it.artist,
                        thumbnailUrl = ThumbnailUrlResolver.buildFallbackYoutubeThumbnail(it.videoId),
                        duration = 0,
                    )
                }
            }

        private fun progress(
            read: Long,
            total: Long,
        ) {
            _state.value = ModelState.Downloading((read * PERCENT / total).toInt())
        }

        private suspend fun loaded(): MeaningModel? =
            loading.withLock {
                model ?: runCatching { MeaningModel.read(modelFile, tokenizerFile) }
                    .onFailure { Log.w(TAG, "Meaning model not loaded", it) }
                    .getOrNull()
                    ?.also { model = it }
            }

        private fun on() {
            _state.value = ModelState.On(index.size)
            HistoryCatchUpWorker.schedule(context)
            if (reading?.isActive == true) return
            reading =
                scope.launch {
                    combine(EnhancedMusicPlayerManager.currentTrack, EnhancedMusicPlayerManager.playerState) { track, player ->
                        track?.takeIf { player.isPlaying && player.position >= READ_FROM_MS }
                    }.distinctUntilChanged { a, b -> a?.videoId == b?.videoId }
                        .collect { track -> track?.let { read(it) } }
                }
        }

        /** Whether the lyrics of the song with [videoId] have been read. */
        fun knows(videoId: String): Boolean = index.contains(videoId)

        /**
         * Fork: the match check (see [MatchCheck]) on the lyrics read so far: how often the closest song by lyrics is by
         * the same artist, with the library's average taken off (as the About section compares) and as stored.
         */
        suspend fun checkMatches(): Pair<MatchScore?, MatchScore?> =
            withContext(Dispatchers.Default) {
                fun run(centred: Boolean): MatchScore? {
                    val songs = index.vectors(centred).take(CHECK_SONGS).map { it to SongIdentity.credit(it.artist) }
                    return MatchCheck.score(songs, { a, b -> SongIdentity.sameArtist(a.second, b.second) }) { a, b ->
                        var sum = 0.0
                        for (i in a.first.vector.indices) sum += a.first.vector[i] * b.first.vector[i]
                        sum
                    }
                }
                run(centred = true) to run(centred = false)
            }

        /** Fork: songs you've played whose lyrics read closest to [track]'s, for its About section; empty until they're read. */
        suspend fun lyricsLike(
            track: MusicTrack,
            limit: Int,
        ): List<MusicTrack> =
            withContext(Dispatchers.Default) {
                if (_state.value !is ModelState.On) return@withContext emptyList()
                index
                    .near(track.videoId, limit + LIKE_SLACK, LIKE_FLOOR)
                    .filterNot { SongIdentity.sameSong(it.title, it.artist, track.title, track.artist) }
                    .take(limit)
                    .map {
                        MusicTrack(
                            videoId = it.videoId,
                            title = it.title,
                            artist = it.artist,
                            thumbnailUrl = ThumbnailUrlResolver.buildFallbackYoutubeThumbnail(it.videoId),
                            duration = 0,
                        )
                    }
            }

        /** Reads [track]'s lyrics now, for the history catch-up, the same way as a song played past 30 s. */
        suspend fun readNow(track: MusicTrack) = read(track)

        private suspend fun read(track: MusicTrack) {
            val id = track.videoId
            if (id.isBlank() || index.contains(id) || !synchronized(tried) { tried.add(id) }) return
            try {
                val found = lyrics.get().getLyrics(id, track.title, track.artist, track.duration, track.album.ifBlank { null }) ?: return
                val text = found.first.joinToString("\n") { it.text }.trim()
                if (text.length < MIN_LYRICS_CHARS) return
                val vector = loaded()?.embed(text) ?: return
                index.put(id, track.title, track.artist, vector)
                withContext(
                    Dispatchers.IO,
                ) { runCatching { index.write(indexFile) }.onFailure { Log.w(TAG, "Meaning index not saved", it) } }
                if (_state.value is ModelState.On) _state.value = ModelState.On(index.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Lyrics not read for meaning", e)
            }
        }

        private companion object {
            const val TAG = "MeaningMemory"
            const val MODEL_FILE = "models/potion-base-8M.safetensors"
            const val TOKENIZER_FILE = "models/potion-base-8M-tokenizer.json"
            const val INDEX_FILE = "lyrics_meaning_v1.bin"
            const val DIM = 256
            const val READ_FROM_MS = 30_000L
            const val MIN_LYRICS_CHARS = 80
            const val MIN_WORDS = 2
            const val RESULTS = 12
            const val FLOOR = 0.2
            const val LIKE_FLOOR = 0.25
            const val LIKE_SLACK = 3
            const val CHECK_SONGS = 3_000
            const val PERCENT = 100
            val LEAD_IN =
                Regex("""^(?:songs?|music|tracks?|tunes)\s+(?:about|that\s+say|that\s+talk\s+about|on|for)\s+""", RegexOption.IGNORE_CASE)
        }
    }
