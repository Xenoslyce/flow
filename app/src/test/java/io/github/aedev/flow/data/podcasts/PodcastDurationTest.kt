package io.github.aedev.flow.data.podcasts

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PodcastDurationTest {
    @Test
    fun `plain, fractional and clock durations all read`() {
        assertThat(PodcastFeedParser.parseDurationMs("3600")).isEqualTo(3_600_000L)
        assertThat(PodcastFeedParser.parseDurationMs("1234.5")).isEqualTo(1_234_500L)
        assertThat(PodcastFeedParser.parseDurationMs("01:02:03")).isEqualTo(3_723_000L)
        assertThat(PodcastFeedParser.parseDurationMs("45:30")).isEqualTo(2_730_000L)
    }

    @Test
    fun `junk durations read as unknown`() {
        assertThat(PodcastFeedParser.parseDurationMs("")).isEqualTo(0L)
        assertThat(PodcastFeedParser.parseDurationMs("about an hour")).isEqualTo(0L)
        assertThat(PodcastFeedParser.parseDurationMs("-5")).isEqualTo(0L)
    }
}
