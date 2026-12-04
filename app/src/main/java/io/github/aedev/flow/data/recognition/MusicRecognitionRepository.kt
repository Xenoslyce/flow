package io.github.aedev.flow.data.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.recognition.audio.PcmCapture
import io.github.aedev.flow.data.recognition.audio.PcmSlice
import io.github.aedev.flow.data.recognition.audio.RecognitionAudioSource
import io.github.aedev.flow.data.recognition.offline.OfflineRecognitionHookRegistry
import io.github.aedev.flow.data.recognition.offline.OfflineRecognitionOutcome
import io.github.aedev.flow.data.recognition.offline.OfflineRecognitionQueueStore
import io.github.aedev.flow.data.recognition.offline.OfflineRecognitionWorker
import io.github.aedev.flow.data.recognition.offline.PendingAudioRef
import io.github.aedev.flow.data.recognition.offline.PendingRecognition
import io.github.aedev.flow.data.recognition.provider.RecordingScheme
import io.github.aedev.flow.data.recognition.provider.RemoteResult
import io.github.aedev.flow.data.recognition.provider.ShazamProvider
import io.github.aedev.flow.data.recognition.provider.recognizeUntilFirstMatch
import io.github.aedev.flow.utils.NetworkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// Music recognizer is built based on Metrolist's implementation, view https://github.com/MetrolistGroup/Metrolist

/**
 * Orchestrates one recognition: record → resample → fingerprint → query Shazam.
 * Owns the shared [status] so the screen reflects progress in real time.
 */
@Singleton
class MusicRecognitionRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val pcmCapture: PcmCapture,
        private val shazamProvider: ShazamProvider,
        private val hooks: OfflineRecognitionHookRegistry,
        private val queue: OfflineRecognitionQueueStore,
    ) {
        private val _status = MutableStateFlow<RecognitionStatus>(RecognitionStatus.Ready)
        val status: StateFlow<RecognitionStatus> = _status.asStateFlow()

        init {
            hooks.bind(::recognizePending)
        }

        fun hasRecordPermission(): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        /** Records a 10s clip while offline and queues it, so it is identified once the network is back. */
        private suspend fun queueOfflineCapture(source: RecognitionAudioSource): Boolean {
            val slice =
                try {
                    pcmCapture.capture(fallbackScheme, source).first()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    return false
                }
            return queueSlice(slice)
        }

        /** Writes [slice] as a WAV into the recognition queue folder and wakes the offline worker. */
        private suspend fun queueSlice(slice: PcmSlice): Boolean {
            if (slice.data.isEmpty()) return false
            val folder = File(context.filesDir, QUEUE_FOLDER)
            val file = File(folder, "${UUID.randomUUID()}.wav")
            try {
                folder.mkdirs()
                file.writeBytes(wavBytes(slice.data, slice.sampleRate))
            } catch (_: Exception) {
                file.delete()
                return false
            }
            val added =
                try {
                    queue.enqueue(PendingRecognition.wav(file.absolutePath))
                } catch (_: Exception) {
                    false
                }
            if (!added) {
                file.delete()
                return false
            }
            try {
                OfflineRecognitionWorker.enqueue(context)
            } catch (_: Exception) {
                Unit
            }
            return true
        }

        private fun queued(saved: Boolean): RecognitionStatus =
            RecognitionStatus
                .Error(context.getString(if (saved) R.string.recognition_saved_offline else R.string.recognition_offline))
                .also { _status.value = it }

        fun reset() {
            _status.value = RecognitionStatus.Ready
        }

        /** Publishes an enriched copy of the last success after the result was already shown. */
        fun publishSuccess(result: RecognitionResult) {
            if (_status.value is RecognitionStatus.Success) _status.value = RecognitionStatus.Success(result)
        }

        suspend fun recognize(source: RecognitionAudioSource = RecognitionAudioSource.Microphone): RecognitionStatus =
            withContext(Dispatchers.IO) {
                if (source is RecognitionAudioSource.Microphone && !hasRecordPermission()) {
                    return@withContext RecognitionStatus
                        .Error(context.getString(R.string.recognition_mic_required))
                        .also { _status.value = it }
                }

                _status.value = RecognitionStatus.Listening
                if (!NetworkState.isOnline(context)) return@withContext queued(queueOfflineCapture(source))
                var lastSlice: PcmSlice? = null
                try {
                    val remote =
                        recognizeUntilFirstMatch(
                            samples = pcmCapture.capture(shazamProvider.scheme, source).onEach { lastSlice = it },
                            provider = shazamProvider,
                            onFirstSample = { _status.value = RecognitionStatus.Processing },
                        )
                    if (remote == RemoteResult.Error.BadConnection) {
                        // The connection dropped mid-way: keep the longest clip heard so far for later.
                        return@withContext queued(lastSlice?.let { queueSlice(it) } == true)
                    }
                    when (remote) {
                        is RemoteResult.Success -> {
                            _status.value = RecognitionStatus.Success(remote.result)
                        }

                        RemoteResult.NoMatch -> {
                            _status.value =
                                RecognitionStatus.NoMatch(context.getString(R.string.recognition_no_match_hint))
                        }

                        is RemoteResult.Error -> {
                            _status.value = RecognitionStatus.Error(mapError(remote))
                        }
                    }
                    _status.value
                } catch (ce: CancellationException) {
                    _status.value = RecognitionStatus.Ready
                    throw ce
                } catch (e: Exception) {
                    fail(e.message ?: "Recognition failed. Try again.")
                }
            }

        private fun fail(message: String): RecognitionStatus = RecognitionStatus.Error(message).also { _status.value = it }

        private fun mapError(error: RemoteResult.Error): String =
            when (error) {
                RemoteResult.Error.BadConnection -> {
                    context.getString(R.string.recognition_offline)
                }

                RemoteResult.Error.LimitReached -> {
                    context.getString(R.string.recognition_busy)
                }

                RemoteResult.Error.BadKey -> {
                    context.getString(R.string.recognition_error)
                }

                is RemoteResult.Error.Http -> {
                    if (error.code in 500..599) {
                        context.getString(R.string.recognition_service_unavailable)
                    } else {
                        context.getString(R.string.recognition_error_code, error.code)
                    }
                }

                is RemoteResult.Error.Other -> {
                    error.cause?.message ?: context.getString(R.string.recognition_error)
                }
            }

        private suspend fun recognizePending(pending: PendingRecognition): OfflineRecognitionOutcome {
            val slice =
                try {
                    when (val audio = pending.audio) {
                        is PendingAudioRef.Wav -> readWav(File(audio.path))
                        is PendingAudioRef.Pcm -> readPcm(audio)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    return OfflineRecognitionOutcome.Failure(retryable = false)
                } ?: return OfflineRecognitionOutcome.Failure(retryable = false)

            val remote =
                try {
                    recognizeUntilFirstMatch(flowOf(slice), shazamProvider)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    return OfflineRecognitionOutcome.Failure(retryable = true)
                }
            return when (remote) {
                is RemoteResult.Success -> {
                    OfflineRecognitionOutcome.Success(remote.result)
                }

                RemoteResult.NoMatch -> {
                    OfflineRecognitionOutcome.NoMatch
                }

                is RemoteResult.Error -> {
                    OfflineRecognitionOutcome.Failure(
                        retryable =
                            remote is RemoteResult.Error.BadConnection ||
                                (remote is RemoteResult.Error.Http && remote.code in 500..599),
                    )
                }
            }
        }

        private fun readWav(file: File): PcmSlice? {
            val bytes = file.readBytes()
            if (bytes.size < WAV_HEADER_BYTES) return null
            if (
                String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE" ||
                String(bytes, 12, 4, Charsets.US_ASCII) != "fmt " ||
                String(bytes, 36, 4, Charsets.US_ASCII) != "data"
            ) {
                return null
            }
            val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val channels = header.getShort(22).toInt()
            val sampleRate = header.getInt(24)
            val bitsPerSample = header.getShort(34).toInt()
            val dataSize = header.getInt(40)
            if (
                header.getShort(20).toInt() != PCM_FORMAT ||
                channels != 1 ||
                bitsPerSample != BITS_PER_SAMPLE ||
                sampleRate <= 0 ||
                dataSize <= 0 ||
                WAV_HEADER_BYTES.toLong() + dataSize > bytes.size
            ) {
                return null
            }
            val pcm = bytes.copyOfRange(WAV_HEADER_BYTES, WAV_HEADER_BYTES + dataSize)
            return PcmSlice(
                data = pcm,
                startMs = 0L,
                durationMs = pcm.size / BYTES_PER_SAMPLE.toLong() * 1000L / sampleRate,
                sampleRate = sampleRate,
                pcmEncoding = PcmCapture.AUDIO_FORMAT,
            )
        }

        private fun readPcm(audio: PendingAudioRef.Pcm): PcmSlice? {
            if (audio.bytesPerSample != BYTES_PER_SAMPLE || audio.channelCount != 1) return null
            val data = File(audio.path).readBytes()
            if (data.isEmpty()) return null
            return PcmSlice(
                data = data,
                startMs = 0L,
                durationMs = data.size / BYTES_PER_SAMPLE.toLong() * 1000L / audio.sampleRateHz,
                sampleRate = audio.sampleRateHz,
                pcmEncoding = PcmCapture.AUDIO_FORMAT,
            )
        }

        private fun wavBytes(
            data: ByteArray,
            sampleRate: Int,
        ): ByteArray {
            val header = ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(WAV_HEADER_BYTES - 8 + data.size)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(PCM_CHUNK_BYTES)
            header.putShort(PCM_FORMAT.toShort())
            header.putShort(1)
            header.putInt(sampleRate)
            header.putInt(sampleRate * BYTES_PER_SAMPLE)
            header.putShort(BYTES_PER_SAMPLE.toShort())
            header.putShort(BITS_PER_SAMPLE.toShort())
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(data.size)
            return header.array() + data
        }

        companion object {
            private const val FALLBACK_SECONDS = 10

            /** Queued clips live here, inside the app's private files; see store_inventory.tsv. */
            private const val QUEUE_FOLDER = "recognition_queue"
            private const val WAV_HEADER_BYTES = 44
            private const val PCM_CHUNK_BYTES = 16
            private const val PCM_FORMAT = 1
            private const val BYTES_PER_SAMPLE = 2
            private const val BITS_PER_SAMPLE = 16
            private val fallbackScheme =
                RecordingScheme(
                    steps = listOf(listOf(FALLBACK_SECONDS)),
                    fallback = FALLBACK_SECONDS,
                    encodeSteps = false,
                )
        }
    }
