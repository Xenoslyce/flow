package io.github.aedev.flow.data.video.downloader.work

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.dao.QueuedDownload
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.video.downloader.resolve.DownloadStreamResolver
import io.github.aedev.flow.player.stream.PlaybackBlock
import io.github.aedev.flow.ui.components.library.ActiveDownloadStatus
import io.github.aedev.flow.ui.components.library.activeDownloadStatus
import org.junit.Test

class YouTubeLimitDownloadsTest {
    private var now = 1_000_000L
    private val waits = DownloadWaits { now }

    private fun row(id: String) = QueuedDownload(id, 0, DownloadItemStatus.PENDING)

    @Test
    fun `a limit waits instead of failing, and only a limit does`() {
        assertThat(waitFor(FetchFailure.YOUTUBE_LIMIT)).isEqualTo(DownloadWaitReason.YOUTUBE_LIMIT)
        assertThat(waitFor(FetchFailure.UNAVAILABLE)).isNull()
    }

    @Test
    fun `a refusal of this network is a limit, a refusal of the video is not`() {
        assertThat(DownloadStreamResolver.isYouTubeLimit(gone = false, block = PlaybackBlock.RATE_LIMITED)).isTrue()
        assertThat(DownloadStreamResolver.isYouTubeLimit(gone = false, block = PlaybackBlock.BOT_WALL)).isTrue()
        assertThat(DownloadStreamResolver.isYouTubeLimit(gone = false, block = PlaybackBlock.NETWORK_WALL)).isTrue()
        assertThat(DownloadStreamResolver.isYouTubeLimit(gone = false, block = PlaybackBlock.REGION)).isFalse()
        assertThat(DownloadStreamResolver.isYouTubeLimit(gone = false, block = PlaybackBlock.LOGIN_REQUIRED)).isFalse()
        assertThat(DownloadStreamResolver.isYouTubeLimit(gone = false, block = null)).isFalse()
        assertThat(DownloadStreamResolver.isYouTubeLimit(gone = true, block = PlaybackBlock.RATE_LIMITED)).isFalse()
    }

    @Test
    fun `the limited download is held until the shared pause ends`() {
        val until = waits.pace.limited()
        val wait = waits.hold("a", DownloadWaitReason.YOUTUBE_LIMIT, until)!!

        assertThat(wait.retryAtMs).isEqualTo(until)
        assertThat(waits.held()).containsExactly("a")
        assertThat(waits.nextRetryInMs()).isEqualTo(YouTubePace.FIRST_PAUSE_MS)
    }

    @Test
    fun `the pause alone is enough to wake the queue when it ends`() {
        waits.pace.limited()

        assertThat(waits.nextRetryInMs()).isEqualTo(YouTubePace.FIRST_PAUSE_MS)
        now += YouTubePace.FIRST_PAUSE_MS
        assertThat(waits.nextRetryInMs()).isNull()
    }

    @Test
    fun `the queue starts no more than the pace allows`() {
        val rows = listOf(row("a"), row("b"), row("c"))

        assertThat(DownloadQueuePlan.of(rows, running = emptySet(), limit = 3, startBudget = 1).toStart).containsExactly("a")
        assertThat(DownloadQueuePlan.of(rows, running = emptySet(), limit = 3, startBudget = 0).toStart).isEmpty()
        assertThat(DownloadQueuePlan.of(rows, running = emptySet(), limit = 2, startBudget = 5).toStart).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `a pause still lets a paused or removed download stop`() {
        val rows = listOf(QueuedDownload("a", 0, DownloadItemStatus.PAUSED), row("b"))

        val plan = DownloadQueuePlan.of(rows, running = setOf("a"), limit = 2, startBudget = 0)

        assertThat(plan.toStop).containsExactly("a")
        assertThat(plan.toStart).isEmpty()
    }

    @Test
    fun `a download that waited out limits for a day says why it failed`() {
        assertThat(FetchFailure.YOUTUBE_LIMIT.asDownloadFailure().message).isEqualTo(R.string.error_rate_limited)
    }

    @Test
    fun `a held download's row says YouTube is limiting`() {
        assertThat(activeDownloadStatus(DownloadItemStatus.PENDING, isMerging = false, waitingFor = DownloadWaitReason.YOUTUBE_LIMIT))
            .isEqualTo(ActiveDownloadStatus.WAITING_YOUTUBE)
    }
}
