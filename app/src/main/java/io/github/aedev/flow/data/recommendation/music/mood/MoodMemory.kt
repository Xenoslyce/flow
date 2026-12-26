package io.github.aedev.flow.data.recommendation.music.mood

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.catchup.HistoryCatchUpWorker
import io.github.aedev.flow.data.recommendation.models.MatchCheck
import io.github.aedev.flow.data.recommendation.models.MatchScore
import io.github.aedev.flow.data.recommendation.models.ModelDownload
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.data.recommendation.music.songKey
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Milestone 2): what the mood model heard in one song: the [mood] it leans toward, if any, and its strongest
 * [sounds], both as YAMNet class numbers ([MoodProfiles.CLASSES]).
 */
data class MoodReading(
    val mood: Int?,
    val sounds: List<Int>,
    /** Whether [mood] stood out (at least [MoodProfiles.MOOD_FLOOR]) rather than only leaning that way. */
    val strong: Boolean = false,
)

/**
 * Fork (Milestone 2): the mood model. Off until you turn it on; then it downloads YAMNet once from Google, checks it,
 * and listens to [MoodCapture.SECONDS] of each song you play, from [LISTEN_FROM_MS] in, the first time you play it.
 * What it heard is kept per song on this phone, and radio leans toward songs that sound like the one it started from.
 */
@Singleton
class MoodMemory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope private val scope: CoroutineScope,
        private val client: OkHttpClient,
    ) {
        private val profiles = MoodProfiles()
        private val prints = SoundPrints()
        private val started = AtomicBoolean(false)
        private val _state = MutableStateFlow<ModelState>(ModelState.Off)
        val state: StateFlow<ModelState> = _state.asStateFlow()
        private val working = Mutex()
        private val pending = HashSet<Long>()
        private var net: MoodNet? = null
        private var unload: Job? = null
        private var listening: Job? = null

        private val modelFile get() = ProfileFiles.file(context, StoreScope.DEVICE, MODEL_FILE)
        private val profileFile get() = ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, PROFILE_FILE)
        private val printFile get() = ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, PRINT_FILE)

        /** Starts with the music service: loads what was heard before and, if the model is here, starts listening. */
        fun start() {
            if (!started.compareAndSet(false, true)) return
            MoodCapture.enabled = ModelDownload.present(MoodFile.PART, modelFile)
            MoodCapture.receiver = ::received
            scope.launch(Dispatchers.IO) {
                runCatching { profiles.read(profileFile) }.onFailure { Log.w(TAG, "Mood profiles not read", it) }
                runCatching { prints.read(printFile) }.onFailure { Log.w(TAG, "Sound prints not read", it) }
                if (MoodCapture.enabled) on()
            }
        }

        /** Turns the model on, downloading it first if this phone doesn't have it. */
        fun turnOn() {
            start()
            if (_state.value is ModelState.Downloading) return
            scope.launch(Dispatchers.IO) {
                try {
                    if (!ModelDownload.present(MoodFile.PART, modelFile)) download()
                    on()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Mood model download failed", e)
                    _state.value = ModelState.Failed
                }
            }
        }

        /** Turns the model off and deletes it; what it already heard stays, so radio keeps using it. */
        fun turnOff() {
            listening?.cancel()
            MoodCapture.enabled = false
            MoodCapture.armed = null
            scope.launch(Dispatchers.IO) {
                working.withLock { net = null }
                modelFile.delete()
                _state.value = ModelState.Off
            }
        }

        /** How alike the two songs sound, 0..1; 0 when either hasn't been heard. */
        fun alike(
            a: MusicTrack,
            b: MusicTrack,
        ): Double = alike(hash(a), hash(b))

        /** Fork: the full fingerprints' likeness when both songs have one, else the genre and mood scores'. */
        private fun alike(
            a: Long,
            b: Long,
        ): Double = prints.alike(a, b) ?: profiles.alike(a, b)

        /** Whether the model has heard this song. */
        fun heard(track: MusicTrack): Boolean = profiles.contains(hash(track))

        /** Fork: what the model heard in [track], for its About section; null when it hasn't heard it. */
        fun reading(track: MusicTrack): MoodReading? {
            val key = hash(track)
            if (!profiles.contains(key)) return null
            val lean = profiles.leaning(key)
            return MoodReading(lean?.first, profiles.sounds(key, SOUNDS_SHOWN), (lean?.second ?: 0f) >= MoodProfiles.MOOD_FLOOR)
        }

        /**
         * Fork: the match check (see [MatchCheck]) on [songs]: how often the closest song by the full fingerprint, and by
         * the genre and mood scores, is by the same artist. Each is null until enough songs have been heard that way.
         */
        fun checkMatches(songs: List<MusicTrack>): Pair<MatchScore?, MatchScore?> {
            val heard =
                songs
                    .distinctBy { it.songKey() }
                    .take(CHECK_SONGS)
                    .map { CheckSong(hash(it), SongIdentity.credit(it.artist)) }
                    .filter { profiles.contains(it.key) }
            val same = { a: CheckSong, b: CheckSong -> SongIdentity.sameArtist(a.credit, b.credit) }
            val printed = prints.centered(heard.map { it.key })
            val scored = profiles.centered(heard.map { it.key })
            return MatchCheck.score(
                heard.filter { it.key in printed },
                same,
            ) { a, b -> dot(printed.getValue(a.key), printed.getValue(b.key)) } to
                MatchCheck.score(heard, same) { a, b -> dot(scored.getValue(a.key), scored.getValue(b.key)) }
        }

        private class CheckSong(
            val key: Long,
            val credit: SongIdentity.Credit,
        )

        /** Fork: up to [limit] of [among] that sound most like [track], closest first; none that are only loosely alike. */
        fun soundsLike(
            track: MusicTrack,
            among: List<MusicTrack>,
            limit: Int,
        ): List<MusicTrack> {
            val key = hash(track)
            if (!profiles.contains(key)) return emptyList()
            val own = track.songKey()
            val floor = if (prints.contains(key)) PRINT_ALIKE_MIN else SOUND_ALIKE_MIN
            return among
                .asSequence()
                .filter { it.songKey() != own }
                .distinctBy { it.songKey() }
                .map { it to alike(key, hash(it)) }
                .filter { it.second >= floor }
                .sortedByDescending { it.second }
                .take(limit)
                .map { it.first }
                .toList()
        }

        /**
         * Whether the model has heard the song with this history key and kept its full fingerprint; a song heard before
         * fingerprints were kept is heard once more.
         */
        fun heard(key: String): Boolean = prints.contains(HistoryKeys.hash(key))

        /** A song's sound fetched outside playback, by the history catch-up: scored the same as one the tap copied. */
        suspend fun listenTo(
            key: String,
            samples: FloatArray,
            rate: Int,
        ) {
            val hash = HistoryKeys.hash(key)
            if (prints.contains(hash) || !synchronized(pending) { pending.add(hash) }) return
            try {
                withContext(Dispatchers.Default) { analyze(hash, samples, rate) }
            } finally {
                synchronized(pending) { pending.remove(hash) }
            }
        }

        private fun on() {
            MoodCapture.enabled = true
            _state.value = ModelState.On(profiles.size)
            HistoryCatchUpWorker.schedule(context)
            if (listening?.isActive == true) return
            listening =
                scope.launch {
                    combine(EnhancedMusicPlayerManager.currentTrack, EnhancedMusicPlayerManager.playerState) { track, player ->
                        val key = track?.songKey().orEmpty()
                        val due =
                            key.isNotEmpty() &&
                                player.isPlaying &&
                                player.duration >= MIN_LENGTH_MS &&
                                player.position in LISTEN_FROM_MS..LISTEN_UNTIL_MS &&
                                !prints.contains(HistoryKeys.hash(key)) &&
                                synchronized(pending) { HistoryKeys.hash(key) !in pending }
                        key.takeIf { due }
                    }.collect { key ->
                        val playing = EnhancedMusicPlayerManager.currentTrack.value?.songKey()
                        if (key != null) {
                            MoodCapture.armed = key
                        } else if (MoodCapture.armed != null && MoodCapture.armed != playing) {
                            MoodCapture.armed = null
                        }
                    }
                }
        }

        /** The tap's copy of [key]'s sound, on the audio thread: queue it and get off that thread at once. */
        private fun received(
            key: String,
            samples: FloatArray,
            rate: Int,
        ) {
            val hash = HistoryKeys.hash(key)
            if (!synchronized(pending) { pending.add(hash) }) return
            scope.launch(Dispatchers.Default) {
                try {
                    analyze(hash, samples, rate)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Mood analysis failed", e)
                } finally {
                    synchronized(pending) { pending.remove(hash) }
                }
            }
        }

        private suspend fun analyze(
            hash: Long,
            samples: FloatArray,
            rate: Int,
        ) = working.withLock {
            val model = net ?: MoodNet.read(modelFile).also { net = it }
            val patches = MoodFeatures.patches(MoodFeatures.logMel(MoodFeatures.resample(samples, rate)), MoodFeatures.PATCH_FRAMES)
            if (patches.isEmpty()) return@withLock
            val sum = FloatArray(MoodProfiles.CLASSES.size)
            val print = FloatArray(MoodNet.EMBEDDING)
            for (patch in patches) {
                val embedding = model.embed(patch)
                val scores = model.classify(embedding, MoodProfiles.CLASSES)
                for (i in sum.indices) sum[i] += scores[i] / patches.size
                for (i in print.indices) print[i] += embedding[i] / patches.size
                yield()
            }
            profiles.put(hash, sum)
            prints.put(hash, print)
            runCatching { profiles.write(profileFile) }.onFailure { Log.w(TAG, "Mood profiles not saved", it) }
            runCatching { prints.write(printFile) }.onFailure { Log.w(TAG, "Sound prints not saved", it) }
            if (_state.value is ModelState.On) _state.value = ModelState.On(profiles.size)
            unload?.cancel()
            unload =
                scope.launch {
                    delay(UNLOAD_AFTER_MS)
                    working.withLock { net = null }
                }
        }

        /** YAMNet from Google, checked against its size and SHA-256 before it takes the model's place. */
        private fun download() {
            _state.value = ModelState.Downloading(0)
            ModelDownload.fetch(client, MoodFile.PART, modelFile) { read ->
                _state.value = ModelState.Downloading((read * PERCENT / MoodFile.SIZE).toInt())
            }
        }

        private fun hash(track: MusicTrack) = HistoryKeys.hash(track.songKey())

        private companion object {
            const val SOUNDS_SHOWN = 3
            const val SOUND_ALIKE_MIN = 0.6
            const val PRINT_ALIKE_MIN = 0.4
            const val PRINT_FILE = "music_sound_v1.bin"
            const val CHECK_SONGS = 3_000
            const val TAG = "MoodMemory"
            const val MODEL_FILE = "models/yamnet.h5"
            const val PROFILE_FILE = "music_mood_v1.bin"
            const val LISTEN_FROM_MS = 30_000L
            const val LISTEN_UNTIL_MS = 60_000L
            const val MIN_LENGTH_MS = 75_000L
            const val UNLOAD_AFTER_MS = 120_000L
            const val PERCENT = 100
        }
    }
