package io.github.aedev.flow.data.video.downloader.work

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.QueuedDownload
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import org.junit.Test

/** After a "YouTube is limiting" pause, one download probes, and it isn't the same refused one every time. */
class YouTubeLimitProbeTest {
    private var now = 1_000_000L
    private val waits = DownloadWaits { now }

    private fun row(id: String) = QueuedDownload(id, 0, DownloadItemStatus.PENDING)

    @Test
    fun `a queue that looks late after a pause still starts only one download`() {
        val until = waits.pace.limited()
        now = until + 15 * 60_000L

        assertThat(waits.pace.startBudget()).isEqualTo(1)
        waits.pace.took(1)
        now += 10 * 60_000L
        assertThat(waits.pace.startBudget()).isEqualTo(1)
    }

    @Test
    fun `once a download gets its streams the bucket fills again`() {
        now = waits.pace.limited()
        waits.pace.served()
        now += YouTubePace.BURST * YouTubePace.INTERVAL_MS

        assertThat(waits.pace.startBudget()).isEqualTo(YouTubePace.BURST)
    }

    @Test
    fun `the download limited most often tries last`() {
        val until = waits.pace.limited()
        waits.hold("a", DownloadWaitReason.YOUTUBE_LIMIT, until)
        waits.hold("a", DownloadWaitReason.YOUTUBE_LIMIT, until)
        waits.hold("b", DownloadWaitReason.YOUTUBE_LIMIT, until)
        now = until

        val plan =
            DownloadQueuePlan.of(
                listOf(row("a"), row("b"), row("c")),
                running = emptySet(),
                limit = 1,
                held = waits.held(),
                startBudget = waits.pace.startBudget(),
                limitTries = waits.limitTries(),
            )

        assertThat(plan.toStart).containsExactly("c")
        assertThat(waits.limitTries()).containsExactly("a", 2, "b", 1)
    }
}
