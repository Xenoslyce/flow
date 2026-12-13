package io.github.aedev.flow.data.recommendation.music.station

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Optional station inputs come from Room, local media and several network clients. Their failures
 * can leave a smaller pool. Cancellation must stop the whole gather, even when a client translates
 * cancellation into an ordinary failure or an empty response.
 */
internal suspend inline fun <T> stationRead(block: () -> T): Result<T> {
    val context = currentCoroutineContext()
    context.ensureActive()
    val result =
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    context.ensureActive()
    return result
}
