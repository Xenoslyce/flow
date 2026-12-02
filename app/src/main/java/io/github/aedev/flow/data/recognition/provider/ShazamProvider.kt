package io.github.aedev.flow.data.recognition.provider

import android.media.AudioFormat
import io.github.aedev.flow.data.recognition.audio.AudioResampler
import io.github.aedev.flow.data.recognition.audio.DecodedAudio
import io.github.aedev.flow.data.recognition.audio.PcmSlice
import io.github.aedev.flow.data.recognition.shazam.ShazamClient
import io.github.aedev.flow.data.recognition.signature.VibraSignature
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/** Shazam stays the primary engine: same fingerprint, now fed by growing slices. */
@Singleton
class ShazamProvider
    @Inject
    constructor(
        private val client: ShazamClient,
    ) : RecognitionProvider {
        override val id: RecognitionProviderId = RecognitionProviderId.SHAZAM
        override val scheme: RecordingScheme = RecordingScheme.shazam()

        override suspend fun recognize(sample: PcmSlice): RemoteResult {
            val decoded =
                DecodedAudio(
                    data = sample.data,
                    channelCount = 1,
                    sampleRate = sample.sampleRate,
                    pcmEncoding = sample.pcmEncoding,
                )
            val resampled =
                AudioResampler
                    .resample(decoded, VibraSignature.REQUIRED_SAMPLE_RATE)
                    .getOrElse { return RemoteResult.Error.Other(it) }
            if (
                resampled.channelCount != 1 ||
                resampled.sampleRate != VibraSignature.REQUIRED_SAMPLE_RATE ||
                resampled.pcmEncoding != AudioFormat.ENCODING_PCM_16BIT ||
                ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN ||
                resampled.data.isEmpty() ||
                resampled.data.size % 2 != 0
            ) {
                return RemoteResult.Error.Other(IllegalStateException("Invalid audio for fingerprint"))
            }
            val signature = VibraSignature.fromI16(resampled.data)
            val durationMs = (resampled.data.size / 2) * 1000L / VibraSignature.REQUIRED_SAMPLE_RATE
            return client.recognize(signature, durationMs)
        }
    }
