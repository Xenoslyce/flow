package io.github.aedev.flow.data.local

import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import org.junit.Test

/** A re-import keeps what this device knows about a followed channel; a channel coming back starts its feed over. */
class SubscriptionKeepsLocalStateTest {
    private val repository = SubscriptionRepository.getInstance(mockk(relaxed = true))

    private val stored =
        ChannelSubscription(
            channelId = "UC1",
            channelName = "Old name",
            channelThumbnail = "https://yt3.ggpht.com/old",
            subscribedAt = 100L,
            lastVideoId = "seen",
            lastCheckTime = 5_000L,
            isNotificationEnabled = true,
            lastFeedFetchAt = 9_000L,
        )

    @Test
    fun `a takeout re-import keeps the bell and the last seen upload`() {
        val imported = ChannelSubscription(channelId = "UC1", channelName = "New name", channelThumbnail = "", subscribedAt = 200L)

        val kept = with(repository) { imported.keepingLocalState(stored) }

        assertThat(kept.isNotificationEnabled).isTrue()
        assertThat(kept.lastVideoId).isEqualTo("seen")
        assertThat(kept.lastCheckTime).isEqualTo(5_000L)
        assertThat(kept.lastFeedFetchAt).isEqualTo(9_000L)
        assertThat(kept.channelName).isEqualTo("New name")
        assertThat(kept.subscribedAt).isEqualTo(100L) // the first follow date stays
    }

    @Test
    fun `values the caller carries win over the stored ones`() {
        val synced = stored.copy(lastVideoId = "newer", lastCheckTime = 7_000L, lastFeedFetchAt = 11_000L)

        val kept = with(repository) { synced.keepingLocalState(stored) }

        assertThat(kept.lastVideoId).isEqualTo("newer")
        assertThat(kept.lastCheckTime).isEqualTo(7_000L)
        assertThat(kept.lastFeedFetchAt).isEqualTo(11_000L)
    }

    @Test
    fun `undo after an unsubscribe fetches the channel's feed again`() {
        val restored = with(repository) { stored.keepingLocalState(null) }

        assertThat(restored.lastFeedFetchAt).isEqualTo(0L)
        assertThat(restored.isNotificationEnabled).isTrue()
        assertThat(restored.lastVideoId).isEqualTo("seen")
    }
}
