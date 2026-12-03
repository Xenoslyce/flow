package io.github.aedev.flow.data.recognition.provider

import io.github.aedev.flow.data.recognition.audio.PcmSlice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** Stops the sample flow at the first non-NoMatch result. */
private class MatchFound(
    val result: RemoteResult,
) : RuntimeException()

/**
 * Consumes samples in order and stops the capture at the first non-NoMatch result.
 * Bad connections and 5xx responses get up to two retries with capped, jittered
 * backoff; other errors and NoMatch are returned as-is.
 */
suspend fun recognizeUntilFirstMatch(
    samples: Flow<PcmSlice>,
    provider: RecognitionProvider,
    onFirstSample: suspend () -> Unit = {},
): RemoteResult {
    var first = true
    var last: RemoteResult = RemoteResult.NoMatch
    try {
        samples.collect { sample ->
            if (first) {
                first = false
                onFirstSample()
            }
            val result = recognizeWithRetry(provider, sample)
            if (result !is RemoteResult.NoMatch) throw MatchFound(result)
            last = result
        }
    } catch (match: MatchFound) {
        return match.result
    }
    return last
}

private suspend fun recognizeWithRetry(
    provider: RecognitionProvider,
    sample: PcmSlice,
): RemoteResult {
    var last: RemoteResult = RemoteResult.NoMatch
    repeat(MAX_ATTEMPTS) { attempt ->
        val result =
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) { provider.recognize(sample) }
                ?: RemoteResult.Error.BadConnection
        last = result
        when {
            result is RemoteResult.Success -> {
                return result
            }

            result is RemoteResult.Error.BadConnection && attempt < MAX_ATTEMPTS - 1 -> {
                delay(backoffMs(attempt))
            }

            result is RemoteResult.Error.Http && result.code in 500..599 && attempt < MAX_ATTEMPTS - 1 -> {
                delay(backoffMs(attempt))
            }

            else -> {
                return result
            }
        }
    }
    return last
}

private fun backoffMs(attempt: Int): Long {
    val base = (BASE_BACKOFF_MS * (1L shl attempt)).coerceAtMost(MAX_BACKOFF_MS)
    return base + Random.nextLong(0, JITTER_MS + 1)
}

private const val MAX_ATTEMPTS = 3
private const val REQUEST_TIMEOUT_MS = 10_000L
private const val BASE_BACKOFF_MS = 1_000L
private const val MAX_BACKOFF_MS = 5_000L
private const val JITTER_MS = 1_000L
