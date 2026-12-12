package io.github.aedev.flow.data.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class KickChatJsonTest {
    @Test
    fun keepsOnlyKicksOwnGateway() {
        val good =
            """{"data":{"mode":"websocket","connections":[{"provider":"centrifugo",""" +
                """"credentials":{"url":"wss://realtime.us-west-2.platform.kick.com/connection/websocket"}}]}}"""
        assertThat(KickChatJson.socketUrl(good)).isEqualTo("wss://realtime.us-west-2.platform.kick.com/connection/websocket")
        assertThat(KickChatJson.isKickSocket("wss://evil.example/connection/websocket")).isFalse()
        assertThat(KickChatJson.isKickSocket("ws://realtime.platform.kick.com/connection/websocket")).isFalse()
        assertThat(KickChatJson.token("""{"data":{"token":"jwt"}}""")).isEqualTo("jwt")
    }

    @Test
    fun splitsBatchedFramesAndPings() {
        val payload =
            """{\"id\":\"m1\",\"content\":\"hi\",""" +
                """\"sender\":{\"id\":7,\"username\":\"A\",\"identity\":{\"color\":\"#00FF00\",\"badges\":[]}}}"""
        val text =
            "{}\n" +
                """{"push":{"channel":"chatrooms.1.v2","pub":{"data":{"event":"App\\Events\\ChatMessageEvent","data":"$payload"}}}}"""
        val frames = KickChatJson.frames(text)
        assertThat(frames[0]).isEqualTo(KickChatJson.Frame.Ping)
        val event = frames[1] as KickChatJson.Frame.Event
        assertThat(event.name).isEqualTo("ChatMessageEvent")
        val message = KickChatJson.event(event.name, event.payload, EmoteSet.EMPTY) as LiveChatEvent.Message
        assertThat(message.authorKey).isEqualTo("7")
        assertThat(message.line.authorArgb).isEqualTo(0xFF00FF00.toInt())
    }

    @Test
    fun kickEmotesInlineAndSevenTvWords() {
        val set = EmoteSet.of(listOf(ChatEmote("catJAM", "https://cdn.7tv.app/emote/x/2x.webp")))
        val pieces = KickChatJson.pieces("hi [emote:37227:LULW] catJAM", set)
        assertThat(pieces.map { it.text }).containsExactly("hi ", "LULW", " ", "catJAM").inOrder()
        assertThat(pieces[1].emote!!.url).isEqualTo("https://files.kick.com/emotes/37227/fullsize")
    }

    @Test
    fun moderationEvents() {
        assertThat(KickChatJson.event("MessageDeletedEvent", """{"message":{"id":"m1"}}""", EmoteSet.EMPTY))
            .isEqualTo(LiveChatEvent.Deleted("m1"))
        assertThat(KickChatJson.event("UserBannedEvent", """{"user":{"id":7}}""", EmoteSet.EMPTY))
            .isEqualTo(LiveChatEvent.UserCleared("7"))
        assertThat(KickChatJson.frames("""{"error":{"code":103}}""").single()).isEqualTo(KickChatJson.Frame.Failed(103))
    }

    @Test
    fun connectAndSubscribeReplies() {
        val frames = KickChatJson.frames("{\"id\":1,\"connect\":{\"client\":\"x\"}}\n{\"id\":2,\"subscribe\":{}}")
        assertThat(frames).containsExactly(KickChatJson.Frame.Connected, KickChatJson.Frame.Subscribed).inOrder()
        assertThat(KickChatJson.subscribeFrame(5)).contains("chatrooms.5.v2")
    }
}
