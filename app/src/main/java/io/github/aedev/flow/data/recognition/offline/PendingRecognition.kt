package io.github.aedev.flow.data.recognition.offline

import kotlinx.serialization.Serializable
import java.util.UUID

/** Only a reference to the captured audio is queued, never the samples themselves. */
@Serializable
sealed interface PendingAudioRef {
    @Serializable
    data class Wav(
        val path: String,
    ) : PendingAudioRef

    /** Raw PCM samples in a file; the hook decodes them with this layout. */
    @Serializable
    data class Pcm(
        val path: String,
        val sampleRateHz: Int,
        val channelCount: Int = 1,
        val bytesPerSample: Int = 2,
    ) : PendingAudioRef
}

/** One recognition captured offline and waiting for connectivity. */
@Serializable
data class PendingRecognition(
    val id: String = UUID.randomUUID().toString(),
    val createdAt: Long = System.currentTimeMillis(),
    val audio: PendingAudioRef,
    val attempts: Int = 0,
) {
    val path: String
        get() =
            when (audio) {
                is PendingAudioRef.Wav -> audio.path
                is PendingAudioRef.Pcm -> audio.path
            }

    companion object {
        fun wav(path: String): PendingRecognition = PendingRecognition(audio = PendingAudioRef.Wav(path))

        fun pcm(
            path: String,
            sampleRateHz: Int,
            channelCount: Int = 1,
            bytesPerSample: Int = 2,
        ): PendingRecognition =
            PendingRecognition(
                audio =
                    PendingAudioRef.Pcm(
                        path = path,
                        sampleRateHz = sampleRateHz,
                        channelCount = channelCount,
                        bytesPerSample = bytesPerSample,
                    ),
            )
    }
}
