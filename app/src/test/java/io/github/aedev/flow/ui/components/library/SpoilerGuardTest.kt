package io.github.aedev.flow.ui.components.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.WatchProgress
import org.junit.Test

class SpoilerGuardTest {
    private fun row(
        position: Long,
        duration: Long,
    ) = WatchProgress(
        videoId = "video",
        position = position,
        duration = duration,
        timestamp = 1_000L,
    )

    @Test
    fun `masks unstarted saved videos only while spoiler hiding is on`() {
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = true, row = null)).isTrue()
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = true, row = row(position = 0L, duration = 600_000L))).isTrue()
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = false, row = null)).isFalse()
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = false, row = row(position = 0L, duration = 600_000L))).isFalse()
    }

    @Test
    fun `started and imported videos are already seen`() {
        val started = row(position = 30_000L, duration = 600_000L)
        val finished = row(position = 600_000L, duration = 600_000L)
        val imported = row(position = 0L, duration = 0L)
        val stoppedAtZero = row(position = 0L, duration = 600_000L)

        assertThat(watchProgressHasSeen(started)).isTrue()
        assertThat(watchProgressHasSeen(finished)).isTrue()
        assertThat(watchProgressHasSeen(imported)).isTrue()
        assertThat(watchProgressHasSeen(stoppedAtZero)).isFalse()
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = true, row = started)).isFalse()
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = true, row = finished)).isFalse()
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = true, row = imported)).isFalse()
        assertThat(shouldHideSpoiler(hideSpoilersEnabled = true, row = stoppedAtZero)).isTrue()
    }
}
