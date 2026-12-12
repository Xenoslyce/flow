package io.github.aedev.flow.data.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TwitchIrcTest {
    private val privmsg =
        "@badges=moderator/1,subscriber/12;color=#1E90FF;display-name=Some\\sOne;emotes=25:4-8;id=abc;mod=1;" +
            "tmi-sent-ts=1700000000000;user-id=99 :someone!someone@someone.tmi.twitch.tv PRIVMSG #chan :hey Kappa catJAM"

    @Test
    fun parsesTagsPrefixAndMessage() {
        val line = TwitchIrc.parse(privmsg)!!
        assertThat(line.command).isEqualTo("PRIVMSG")
        assertThat(line.tags["display-name"]).isEqualTo("Some One")
        assertThat(line.params).containsExactly("#chan", "hey Kappa catJAM").inOrder()
    }

    @Test
    fun chatLineWithBothKindsOfEmote() {
        val emotes = EmoteSet.of(listOf(ChatEmote("catJAM", "https://cdn.7tv.app/emote/x/2x.webp")))
        val event = TwitchIrc.event(TwitchIrc.parse(privmsg)!!, emotes) as LiveChatEvent.Message
        assertThat(event.authorKey).isEqualTo("99")
        val line = event.line
        assertThat(line.author).isEqualTo("Some One")
        assertThat(line.isModerator).isTrue()
        assertThat(line.isSubscriber).isTrue()
        assertThat(line.authorArgb).isEqualTo(0xFF1E90FF.toInt())
        assertThat(line.pieces.mapNotNull { it.emote?.name }).containsExactly("Kappa", "catJAM").inOrder()
    }

    @Test
    fun meActionsAndModeration() {
        val action = TwitchIrc.parse("@id=1;display-name=A :a!a@a PRIVMSG #c :\u0001ACTION waves\u0001")!!
        val line = (TwitchIrc.event(action, EmoteSet.EMPTY) as LiveChatEvent.Message).line
        assertThat(line.isAction).isTrue()
        assertThat(line.text).isEqualTo("waves")

        val delete = TwitchIrc.parse("@target-msg-id=abc :tmi.twitch.tv CLEARMSG #c :bad")!!
        assertThat(TwitchIrc.event(delete, EmoteSet.EMPTY)).isEqualTo(LiveChatEvent.Deleted("abc"))
        val ban = TwitchIrc.parse("@target-user-id=99 :tmi.twitch.tv CLEARCHAT #c :someone")!!
        assertThat(TwitchIrc.event(ban, EmoteSet.EMPTY)).isEqualTo(LiveChatEvent.UserCleared("99"))
        val clear = TwitchIrc.parse(":tmi.twitch.tv CLEARCHAT #c")!!
        assertThat(TwitchIrc.event(clear, EmoteSet.EMPTY)).isEqualTo(LiveChatEvent.Cleared)
    }

    @Test
    fun subNoticeUsesTwitchsOwnSentence() {
        val raw = "@id=n1;display-name=Fan;system-msg=Fan\\ssubscribed\\sfor\\s3\\smonths! :tmi.twitch.tv USERNOTICE #c :love it"
        val line = (TwitchIrc.event(TwitchIrc.parse(raw)!!, EmoteSet.EMPTY) as LiveChatEvent.Message).line
        assertThat(line.notice).isEqualTo("Fan subscribed for 3 months!")
        assertThat(line.text).isEqualTo("love it")
    }

    @Test
    fun pingAndEmoteTag() {
        assertThat(TwitchIrc.parse("PING :tmi.twitch.tv")!!.command).isEqualTo("PING")
        assertThat(TwitchIrc.placedEmotes("25:0-4,6-10/1902:12-16")).hasSize(3)
        assertThat(TwitchIrc.placedEmotes("bad")).isEmpty()
    }
}
