package io.github.aedev.flow.data.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LiveLinksTest {
    @Test
    fun readsTwitchAndKickChannelLinks() {
        assertThat(LiveLinks.parse("https://www.twitch.tv/Shroud")).isEqualTo(LiveChannel(LivePlatform.TWITCH, "shroud"))
        assertThat(LiveLinks.parse("twitch.tv/xqc?sr=a")).isEqualTo(LiveChannel(LivePlatform.TWITCH, "xqc"))
        assertThat(LiveLinks.parse("m.twitch.tv/some_one/")).isEqualTo(LiveChannel(LivePlatform.TWITCH, "some_one"))
        assertThat(LiveLinks.parse("https://kick.com/some-streamer")).isEqualTo(LiveChannel(LivePlatform.KICK, "some-streamer"))
    }

    @Test
    fun findsTheLinkInsideSharedText() {
        assertThat(LiveLinks.parse("Watch me live! https://twitch.tv/bandit #gaming"))
            .isEqualTo(LiveChannel(LivePlatform.TWITCH, "bandit"))
    }

    @Test
    fun leavesSitePagesClipsAndVideosAlone() {
        assertThat(LiveLinks.parse("https://www.twitch.tv/directory")).isNull()
        assertThat(LiveLinks.parse("https://www.twitch.tv/videos/123")).isNull()
        assertThat(LiveLinks.parse("https://clips.twitch.tv/SomeClip")).isNull()
        assertThat(LiveLinks.parse("https://www.twitch.tv/shroud/clip/SomeClip")).isNull()
        assertThat(LiveLinks.parse("https://kick.com/categories")).isNull()
        assertThat(LiveLinks.parse("https://notkick.com/someone")).isNull()
        assertThat(LiveLinks.parse("https://youtube.com/watch?v=abc")).isNull()
    }

    @Test
    fun routeAndAddressRoundTrip() {
        val channel = LiveChannel(LivePlatform.KICK, "abc")
        assertThat(LiveLinks.route(channel)).isEqualTo("live/kick/abc")
        assertThat(LiveLinks.parse(LiveLinks.webUrl(channel))).isEqualTo(channel)
    }
}
