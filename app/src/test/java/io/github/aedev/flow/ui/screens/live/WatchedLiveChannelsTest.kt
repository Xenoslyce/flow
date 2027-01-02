package io.github.aedev.flow.ui.screens.live

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.live.LiveChannel
import io.github.aedev.flow.data.live.LivePlatform
import io.github.aedev.flow.data.live.LiveStream
import org.junit.Test

/** Jan 2, Milestone 2 B3: the live guide lists the Twitch and Kick channels you watched, newest first, each once. */
class WatchedLiveChannelsTest {
    private fun stream(
        login: String,
        platform: LivePlatform = LivePlatform.TWITCH,
    ) = LiveStream(LiveChannel(platform, login), login, null, null, null, null, "", null)

    @Test
    fun `a channel watched again moves to the top instead of showing twice`() {
        WatchedLiveChannels.add(stream("a"))
        WatchedLiveChannels.add(stream("b", LivePlatform.KICK))
        WatchedLiveChannels.add(stream("a"))
        val logins = WatchedLiveChannels.channels.value.map { it.channel.login }
        assertThat(logins.take(2)).containsExactly("a", "b").inOrder()
        assertThat(logins.count { it == "a" }).isEqualTo(1)
    }
}
