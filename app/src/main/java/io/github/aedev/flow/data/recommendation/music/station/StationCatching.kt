package io.github.aedev.flow.data.recommendation.music.station

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.cancellation.CancellationException

/**
 * [runCatching] for a station source call that respects cancellation (ULTRA-002). A source that
 * fails still contributes nothing, as before; a cancelled caller stops instead of carrying on with
 * empty sources while holding the engine lock and then saving what it made of them.
 *
 * - The caller's job is checked before the call, so a cancel between two sources stops the next
 *   one from starting.
 * - A [CancellationException] that escapes the call is rethrown, whoever raised it.
 * - The job is checked again after the call, so a source that swallowed the cancel and returned
 *   normally (a catch-all around a network call) still stops the caller.
 */
internal suspend inline fun <T> runSuspendCatching(block: () -> T): Result<T> {
    currentCoroutineContext().ensureActive()
    val result =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    currentCoroutineContext().ensureActive()
    return result
}
