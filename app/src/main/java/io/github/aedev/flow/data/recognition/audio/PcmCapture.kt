package io.github.aedev.flow.data.recognition.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.aedev.flow.data.recognition.provider.RecordingScheme
import io.github.aedev.flow.data.recognition.provider.SliceSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

// Music recognizer is built based on Metrolist's implementation, view https://github.com/MetrolistGroup/Metrolist

/** One growing-capture slice handed to a recognition provider. */
data class PcmSlice(
    val data: ByteArray,
    val startMs: Long,
    val durationMs: Long,
    val sampleRate: Int,
    val pcmEncoding: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PcmSlice
        return data.contentEquals(other.data) &&
            startMs == other.startMs &&
            durationMs == other.durationMs &&
            sampleRate == other.sampleRate &&
            pcmEncoding == other.pcmEncoding
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + startMs.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + sampleRate
        result = 31 * result + pcmEncoding
        return result
    }
}

/**
 * Records one audio source and emits slices as soon as the buffer reaches each
 * slice's end. Cancelling the collector stops and releases the recorder and the
 * projection when device audio was requested.
 */
@Singleton
class PcmCapture
    @Inject
    constructor() {
        @SuppressLint("MissingPermission")
        fun capture(
            scheme: RecordingScheme,
            source: RecognitionAudioSource = RecognitionAudioSource.Microphone,
        ): Flow<PcmSlice> =
            flow {
                val specs = scheme.slices()
                val bytesPerSecond = SAMPLE_RATE * BYTES_PER_SAMPLE
                val endBytes = specs.map { it.endSec * bytesPerSecond }

                withContext(Dispatchers.IO) {
                    val projection = (source as? RecognitionAudioSource.DeviceAudio)?.projection
                    try {
                        val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
                        require(bufferSize > 0) { "Microphone is unavailable on this device" }
                        val recorder =
                            when (source) {
                                RecognitionAudioSource.Microphone -> {
                                    AudioRecord(
                                        MediaRecorder.AudioSource.MIC,
                                        SAMPLE_RATE,
                                        CHANNEL_CONFIG,
                                        AUDIO_FORMAT,
                                        bufferSize,
                                    )
                                }

                                is RecognitionAudioSource.DeviceAudio -> {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        deviceAudioRecorder(source.projection, bufferSize)
                                    } else {
                                        throw IllegalStateException(
                                            "Device audio capture requires Android 10 (API 29) or newer",
                                        )
                                    }
                                }
                            }
                        try {
                            check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                                "Failed to initialize the microphone"
                            }

                            val buffer = ByteArray(bufferSize)
                            val pcm = ByteArrayOutputStream()
                            var next = 0
                            recorder.startRecording()
                            while (next < specs.size && isActive) {
                                val read = recorder.read(buffer, 0, bufferSize)
                                if (read > 0) {
                                    pcm.write(buffer, 0, read)
                                    while (next < specs.size && pcm.size() >= endBytes[next]) {
                                        emit(sliceOf(pcm.toByteArray(), specs[next], bytesPerSecond))
                                        next++
                                    }
                                } else if (read < 0) {
                                    break
                                }
                            }
                        } finally {
                            try {
                                recorder.stop()
                            } catch (_: IllegalStateException) {
                                // The recorder may never have started when capture was cancelled.
                            }
                            recorder.release()
                        }
                        currentCoroutineContext().ensureActive()
                    } finally {
                        projection?.stop()
                    }
                }
            }

        @RequiresApi(Build.VERSION_CODES.Q)
        private fun deviceAudioRecorder(
            projection: MediaProjection,
            bufferSize: Int,
        ): AudioRecord =
            AudioRecord
                .Builder()
                .setAudioPlaybackCaptureConfiguration(
                    AudioPlaybackCaptureConfiguration
                        .Builder(projection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .build(),
                ).setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setEncoding(AUDIO_FORMAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(CHANNEL_CONFIG)
                        .build(),
                ).setBufferSizeInBytes(bufferSize)
                .build()

        private fun sliceOf(
            pcm: ByteArray,
            spec: SliceSpec,
            bytesPerSecond: Int,
        ): PcmSlice {
            val start = spec.startSec * bytesPerSecond
            val end = spec.endSec * bytesPerSecond
            return PcmSlice(
                data = pcm.copyOfRange(start, end),
                startMs = spec.startSec * 1000L,
                durationMs = (spec.endSec - spec.startSec) * 1000L,
                sampleRate = SAMPLE_RATE,
                pcmEncoding = AUDIO_FORMAT,
            )
        }

        companion object {
            const val SAMPLE_RATE = 44100
            const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
            private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
            private const val BYTES_PER_SAMPLE = 2
        }
    }
