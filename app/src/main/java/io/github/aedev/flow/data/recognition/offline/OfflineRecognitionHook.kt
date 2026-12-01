package io.github.aedev.flow.data.recognition.offline

import io.github.aedev.flow.data.recognition.RecognitionResult
import javax.inject.Inject
import javax.inject.Singleton

/** What the integrating code runs for a queued capture. No provider is wired in this package. */
fun interface OfflineRecognitionHook {
    suspend fun recognize(pending: PendingRecognition): OfflineRecognitionOutcome
}

sealed interface OfflineRecognitionOutcome {
    data class Success(
        val result: RecognitionResult,
    ) : OfflineRecognitionOutcome

    data object NoMatch : OfflineRecognitionOutcome

    data class Failure(
        val retryable: Boolean = true,
        val message: String? = null,
    ) : OfflineRecognitionOutcome
}

/** Process-local binding point. The integrating code binds its provider once it is available. */
@Singleton
class OfflineRecognitionHookRegistry
    @Inject
    constructor() {
        @Volatile
        private var bound: OfflineRecognitionHook? = null

        val isBound: Boolean
            get() = bound != null

        fun bind(hook: OfflineRecognitionHook) {
            bound = hook
        }

        fun clear() {
            bound = null
        }

        suspend fun recognize(pending: PendingRecognition): OfflineRecognitionOutcome =
            bound?.recognize(pending) ?: OfflineRecognitionOutcome.Failure(retryable = true)
    }
