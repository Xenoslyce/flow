package io.github.aedev.flow.data.video.downloader.work

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class YouTubePaceTest {
    private var now = 1_000_000L
    private val pace = YouTubePace { now }

    @Test
    fun `a full bucket starts an album at once, then one download every interval`() {
        assertThat(pace.startBudget()).isEqualTo(YouTubePace.BURST)
        pace.took(YouTubePace.BURST)

        assertThat(pace.startBudget()).isEqualTo(0)
        assertThat(pace.nextStartInMs()).isEqualTo(YouTubePace.INTERVAL_MS)
        now += YouTubePace.INTERVAL_MS
        assertThat(pace.startBudget()).isEqualTo(1)
        assertThat(pace.nextStartInMs()).isNull()
    }

    @Test
    fun `an hour of a long queue stays under the guest limit`() {
        var started = 0
        repeat(3_600) {
            val budget = pace.startBudget()
            pace.took(budget)
            started += budget
            now += 1_000L
        }

        assertThat(started).isAtMost(YouTubePace.BURST + 240)
        assertThat(started).isLessThan(300)
    }

    @Test
    fun `the bucket never holds more than one burst`() {
        now += 24 * 3_600_000L

        assertThat(pace.startBudget()).isEqualTo(YouTubePace.BURST)
    }

    @Test
    fun `a limit pauses every start, and one download goes first when it ends`() {
        val until = pace.limited()

        assertThat(until).isEqualTo(now + YouTubePace.FIRST_PAUSE_MS)
        assertThat(pace.startBudget()).isEqualTo(0)
        assertThat(pace.nextStartInMs()).isEqualTo(YouTubePace.FIRST_PAUSE_MS)
        assertThat(pace.pauseLeftMs()).isEqualTo(YouTubePace.FIRST_PAUSE_MS)
        now = until
        assertThat(pace.pauseLeftMs()).isNull()
        assertThat(pace.startBudget()).isEqualTo(1)
        pace.took(1)
        assertThat(pace.startBudget()).isEqualTo(0)
    }

    @Test
    fun `downloads limited during the pause do not lengthen it`() {
        val until = pace.limited()
        now += 60_000L

        assertThat(pace.limited()).isEqualTo(until)
        assertThat(pace.limited()).isEqualTo(until)
    }

    @Test
    fun `limits in a row pause 10, 20, 40, then 60 minutes`() {
        val pauses =
            (1..5).map {
                val start = now
                val until = pace.limited()
                now = until
                (until - start) / 60_000L
            }

        assertThat(pauses).containsExactly(10L, 20L, 40L, 60L, 60L).inOrder()
    }

    @Test
    fun `a download that gets its streams starts the pauses over`() {
        now = pace.limited()
        now = pace.limited()
        pace.served()
        val start = now

        assertThat(pace.limited() - start).isEqualTo(YouTubePace.FIRST_PAUSE_MS)
    }

    @Test
    fun `a download finishing during the pause does not start the pauses over`() {
        now = pace.limited()
        val secondEnds = pace.limited()
        pace.served()
        now = secondEnds

        assertThat(pace.limited() - now).isEqualTo(40 * 60_000L)
    }
}
