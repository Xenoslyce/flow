package io.github.aedev.flow.data.live

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class LiveSourceJsonTest {
    private val twitch = LiveChannel(LivePlatform.TWITCH, "someone")
    private val kick = LiveChannel(LivePlatform.KICK, "someone")

    @Test
    fun twitchTokenAndPlaylist() {
        val body = """{"data":{"streamPlaybackAccessToken":{"value":"{\"a\":1}","signature":"abc123"}}}"""
        val (sig, token) = TwitchJson.playbackToken(body)!!
        assertThat(sig).isEqualTo("abc123")
        val url = TwitchJson.playlistUrl("someone", sig, token)
        assertThat(url).startsWith("https://usher.ttvnw.net/api/v2/channel/hls/someone.m3u8?sig=abc123&token=")
        assertThat(url).contains("%7B%22a%22%3A1%7D")
    }

    @Test
    fun twitchOfflineHasNoToken() {
        assertThat(TwitchJson.playbackToken("""{"data":{"streamPlaybackAccessToken":null}}""")).isNull()
        assertThrows(LiveStreamError.Refused::class.java) {
            TwitchJson.playbackToken("""{"errors":[{"message":"no"}]}""")
        }
    }

    @Test
    fun twitchChannel() {
        val body =
            """{"data":{"user":{"id":"42","login":"someone","displayName":"SomeOne","profileImageURL":"https://x/y.png",
            |"broadcastSettings":{"title":"Hi"},"stream":{"id":"9","viewersCount":1200,"game":{"displayName":"Chess"}}}}}
            """.trimMargin()
        val stream = TwitchJson.channel(body, twitch, "https://usher/x.m3u8")!!
        assertThat(stream.displayName).isEqualTo("SomeOne")
        assertThat(stream.channelUserId).isEqualTo("42")
        assertThat(stream.viewerCount).isEqualTo(1200)
        assertThat(stream.category).isEqualTo("Chess")
        assertThat(TwitchJson.isLive(body)).isTrue()
        assertThat(TwitchJson.channel("""{"data":{"user":null}}""", twitch, "")).isNull()
    }

    @Test
    fun kickLiveChannel() {
        val body =
            """{"id":5,"user_id":77,"playback_url":"https://abc.us-west-2.playback.live-video.net/api/video/v1/x.m3u8?token=t",
            |"chatroom":{"id":123},"user":{"username":"SomeOne","profile_pic":"https://files.kick.com/p.webp"},
            |"livestream":{"session_title":"Hello","viewer_count":50,"categories":[{"name":"Just Chatting"}]}}
            """.trimMargin()
        val stream = KickJson.stream(body, kick)
        assertThat(stream.chatroomId).isEqualTo(123L)
        assertThat(stream.channelUserId).isEqualTo("77")
        assertThat(stream.title).isEqualTo("Hello")
        assertThat(stream.category).isEqualTo("Just Chatting")
    }

    @Test
    fun kickOfflineAndForeignPlaylists() {
        assertThrows(LiveStreamError.Offline::class.java) {
            KickJson.stream("""{"playback_url":null,"livestream":null}""", kick)
        }
        assertThrows(LiveStreamError.Refused::class.java) {
            KickJson.stream("""{"playback_url":"https://evil.example/x.m3u8","livestream":{}}""", kick)
        }
        assertThat(KickJson.isKickPlaylist("http://stream.kick.com/x.m3u8")).isFalse()
        assertThat(KickJson.isKickPlaylist("https://u:p@stream.kick.com/x.m3u8")).isFalse()
        assertThat(KickJson.isKickPlaylist("https://stream.kick.com/x.m3u8")).isTrue()
    }
}
