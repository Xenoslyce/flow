package io.github.aedev.flow.data.recognition.provider

import io.github.aedev.flow.data.recognition.RecognitionResult
import io.github.aedev.flow.data.recognition.audio.PcmSlice

/** A recognition engine available to the fork. Shazam is always the primary one. */
enum class RecognitionProviderId { SHAZAM, AUDD, ACRCLOUD }

/** One recognition source. A call performs a single request and does no retrying. */
interface RecognitionProvider {
    val id: RecognitionProviderId
    val scheme: RecordingScheme

    suspend fun recognize(sample: PcmSlice): RemoteResult
}

/** Typed outcome of one recognition request, independent of the provider's wire format. */
sealed interface RemoteResult {
    data class Success(
        val result: RecognitionResult,
    ) : RemoteResult

    data object NoMatch : RemoteResult

    sealed interface Error : RemoteResult {
        data object BadConnection : Error

        data class Http(
            val code: Int,
        ) : Error

        data object BadKey : Error

        data object LimitReached : Error

        data class Other(
            val cause: Throwable?,
        ) : Error
    }
}
