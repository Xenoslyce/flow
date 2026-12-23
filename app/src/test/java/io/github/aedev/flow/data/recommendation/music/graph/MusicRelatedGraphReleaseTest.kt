package io.github.aedev.flow.data.recommendation.music.graph

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** ULTRA-029: a shared related-graph fetch leaves the table when it ends, even with nobody waiting. */
class MusicRelatedGraphReleaseTest {
    private val seedId = "dQw4w9WgXcQ"
    private val calls = AtomicInteger()
    private val firstGate = CompletableDeferred<Unit>()
    private val firstEnded = CompletableDeferred<Unit>()

    @Before
    fun setUp() {
        mockkObject(InnertubeMusicService)
        coEvery { InnertubeMusicService.getRelatedPage(seedId, true) } coAnswers {
            if (calls.incrementAndGet() == 1) {
                firstGate.await()
                firstEnded.complete(Unit)
            }
            null
        }
    }

    @After
    fun tearDown() {
        unmockkObject(InnertubeMusicService)
    }

    private val store =
        mockk<MusicGraphStore> {
            coEvery { relatedFor(any()) } returns null
            coEvery { recordRelated(any(), any(), any()) } just Runs
        }

    @Test
    fun `a fetch every caller left is not served to the next ask`() =
        runBlocking {
            val related = MusicRelatedGraph(store)
            val waiter = launch { related.related(seedId) }
            withTimeout(WAIT_MS) { while (calls.get() == 0) delay(STEP_MS) }
            waiter.cancelAndJoin()

            firstGate.complete(Unit)
            firstEnded.await()
            // Let the finished fetch run its completion handler before the next ask.
            delay(SETTLE_MS)
            related.related(seedId)

            assertThat(calls.get()).isEqualTo(2)
        }

    private companion object {
        const val WAIT_MS = 5_000L
        const val STEP_MS = 10L
        const val SETTLE_MS = 200L
    }
}
