package io.github.aedev.flow.data.recognition.audio

import android.media.projection.MediaProjection

/** Where a recognition capture reads audio from. */
sealed interface RecognitionAudioSource {
    data object Microphone : RecognitionAudioSource

    /** Audio playing on the phone, reached through a user-approved MediaProjection. */
    data class DeviceAudio(
        val projection: MediaProjection,
    ) : RecognitionAudioSource
}
