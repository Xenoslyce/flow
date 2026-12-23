package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** ULTRA-002: a source call that fails contributes nothing; a cancelled caller stops. */
class StationCatchingTest {
    @Test
    fun `an ordinary failure is a failed result for a live caller`() =
        runTest {
            val result = runSuspendCatching { throw IOException("offline") }
            assertThat(result.exceptionOrNull()).isInstanceOf(IOException::class.java)
        }

    @Test
    fun `a value comes back as a success`() =
        runTest {
            assertThat(runSuspendCatching { 7 }.getOrNull()).isEqualTo(7)
        }

    @Test
    fun `an escaping cancellation is rethrown`() =
        runTest {
            var caught: Throwable? = null
            try {
                runSuspendCatching<Int> { throw CancellationException("timed out inside") }
            } catch (e: CancellationException) {
                caught = e
            }
            assertThat(caught).isInstanceOf(CancellationException::class.java)
        }

    @Test
    fun `an already cancelled caller never enters the call`() =
        runTest {
            var entries = 0
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    currentCoroutineContext().job.cancel()
                    runSuspendCatching { entries++ }
                }
            job.join()
            assertThat(entries).isEqualTo(0)
            assertThat(job.isCancelled).isTrue()
        }

    @Test
    fun `a call that swallows the cancel and returns still stops the caller`() =
        runTest {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var afterCall = false
            val job =
                async {
                    runSuspendCatching {
                        try {
                            started.complete(Unit)
                            release.await()
                            awaitCancellation()
                        } catch (_: CancellationException) {
                            // A source with a catch-all around its network call.
                        }
                        "swallowed"
                    }
                    afterCall = true
                }
            started.await()
            job.cancelAndJoin()
            assertThat(afterCall).isFalse()
            assertThat(job.isCancelled).isTrue()
        }
}
