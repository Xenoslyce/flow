package io.github.aedev.flow.ui.screens.history

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.VideoHistoryEntry
import org.junit.Test

class HistoryProgressFilterTest {
    private fun entry(
        id: String,
        position: Long,
        duration: Long,
    ) = VideoHistoryEntry(
        videoId = id,
        position = position,
        duration = duration,
        timestamp = 1_000L,
        title = "Title $id",
        thumbnailUrl = "",
    )

    @Test
    fun `unfinished matches started videos below the watched threshold`() {
        val partial = entry("partial", position = 120_000L, duration = 600_000L)
        val untouched = entry("untouched", position = 0L, duration = 600_000L)
        val unknown = entry("unknown", position = 0L, duration = 0L)
        val finished = entry("finished", position = 590_000L, duration = 600_000L)

        assertThat(HistoryProgressFilter.Unfinished.matches(partial)).isTrue()
        assertThat(HistoryProgressFilter.Unfinished.matches(untouched)).isFalse()
        assertThat(HistoryProgressFilter.Unfinished.matches(unknown)).isFalse()
        assertThat(HistoryProgressFilter.Unfinished.matches(finished)).isFalse()
    }

    @Test
    fun `finished matches watched history and all keeps every row`() {
        val partial = entry("partial", position = 120_000L, duration = 600_000L)
        val finished = entry("finished", position = 590_000L, duration = 600_000L)
        val imported = entry("imported", position = 0L, duration = 0L)

        assertThat(HistoryProgressFilter.Finished.matches(finished)).isTrue()
        assertThat(HistoryProgressFilter.Finished.matches(partial)).isFalse()
        assertThat(HistoryProgressFilter.Finished.matches(imported)).isFalse()
        listOf(partial, finished, imported).forEach { entry ->
            assertThat(HistoryProgressFilter.All.matches(entry)).isTrue()
        }
    }
}
