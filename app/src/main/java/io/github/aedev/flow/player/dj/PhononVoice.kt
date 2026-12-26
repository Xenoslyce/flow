package io.github.aedev.flow.player.dj

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.models.ModelDownload
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Milestone 2): the Flow DJ's own voices. The first time you pick one, Phonon and both voices download once
 * (about 65 MB, see [PhononFiles]); after that each line is made on the phone, a song ahead, and nothing leaves it.
 * The engine stays loaded only while it's in use, so its memory goes back to the phone between breaks.
 */
@Singleton
class PhononVoice
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope private val scope: CoroutineScope,
        private val client: OkHttpClient,
    ) {
        private val _state = MutableStateFlow<ModelState>(ModelState.Off)
        val state: StateFlow<ModelState> = _state.asStateFlow()

        /** One line at a time, on one thread: the engine isn't made to be shared. */
        private val worker = Dispatchers.IO.limitedParallelism(1)
        private var handle = 0L
        private var idle: Job? = null
        private var downloading: Job? = null

        private val dir get() = ProfileFiles.file(context, StoreScope.DEVICE, DIR)

        /** Whether this phone can make the voices at all: arm64 phones only. */
        val supported: Boolean get() = PhononNative.loaded

        fun downloaded(): Boolean = PhononFiles.PARTS.all { (name, part) -> ModelDownload.present(part, File(dir, name)) }

        /** Shows the voices as ready if they're already here, without fetching anything. */
        fun start() {
            scope.launch(Dispatchers.IO) { if (_state.value == ModelState.Off && downloaded()) _state.value = ready() }
        }

        fun download() {
            if (downloading?.isActive == true) return
            downloading =
                scope.launch(Dispatchers.IO) {
                    try {
                        var done = 0L
                        for ((name, part) in PhononFiles.PARTS) {
                            val file = File(dir, name)
                            if (!ModelDownload.present(part, file)) {
                                ModelDownload.fetch(client, part, file) { read ->
                                    _state.value = ModelState.Downloading(((done + read) * PERCENT / PhononFiles.TOTAL).toInt())
                                }
                            }
                            done += part.size
                        }
                        _state.value = ready()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Phonon download failed", e)
                        _state.value = ModelState.Failed
                    }
                }
        }

        /** Deletes Phonon and the voices, for when the DJ goes back to the phone's voice. */
        fun delete() {
            downloading?.cancel()
            scope.launch(worker) {
                closeNow()
                dir.deleteRecursively()
                _state.value = ModelState.Off
            }
        }

        /** [line] in [voice] as 24 kHz mono samples, or null if this phone can't make it right now. */
        suspend fun say(
            line: String,
            voice: DjVoice,
            seed: Long,
        ): FloatArray? =
            withContext(worker) {
                val speaker = voice.speaker ?: return@withContext null
                if (!supported || !downloaded()) return@withContext null
                idle?.cancel()
                if (handle == 0L && !open()) return@withContext null
                val pcm = PhononNative.say(handle, line, speaker, TEMPERATURE, seed, DURATION_DELTA)
                if (pcm == null) Log.w(TAG, "Phonon line failed: ${PhononNative.lastError()}")
                idle =
                    scope.launch(worker) {
                        delay(IDLE_MS)
                        closeNow()
                    }
                pcm
            }

        private fun open(): Boolean {
            val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, MAX_THREADS)
            handle = PhononNative.open(dir.path, threads)
            if (handle == 0L) {
                Log.w(TAG, "Phonon not loaded: ${PhononNative.lastError()}")
                return false
            }
            for (voice in DjVoice.entries) {
                val speaker = voice.speaker ?: continue
                if (!PhononNative.addVoice(handle, speaker, File(dir, voice.file).path)) {
                    Log.w(TAG, "Voice $speaker not added: ${PhononNative.lastError()}")
                }
            }
            return true
        }

        private fun closeNow() {
            if (handle != 0L) PhononNative.close(handle)
            handle = 0L
        }

        private fun ready() = ModelState.On(DjVoice.entries.count { it.phonon })

        private companion object {
            const val TAG = "PhononVoice"
            const val DIR = "models/phonon"
            const val PERCENT = 100

            /** Livelier than Phonon's default, and about 15% quicker, the way a radio host talks. */
            const val TEMPERATURE = 0.8f
            const val DURATION_DELTA = -0.15f
            const val MAX_THREADS = 4
            const val IDLE_MS = 90_000L
        }
    }
