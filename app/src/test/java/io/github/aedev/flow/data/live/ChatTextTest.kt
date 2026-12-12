package io.github.aedev.flow.data.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ChatTextTest {
    private val set =
        EmoteSet.of(
            listOf(ChatEmote("catJAM", "https://cdn.7tv.app/emote/a/2x.webp", 2f)),
            listOf(ChatEmote("catJAM", "https://other/b"), ChatEmote("OMEGALUL", "https://cdn.betterttv.net/emote/c/2x.webp")),
        )

    @Test
    fun channelEmoteWinsOverLaterSet() {
        assertThat(set["catJAM"]!!.url).contains("7tv")
        assertThat(set.size).isEqualTo(2)
    }

    @Test
    fun wordsBecomeEmotesAndTextStaysJoined() {
        val pieces = ChatText.pieces("so good catJAM catJAM ok", set)
        assertThat(pieces.map { it.text }).containsExactly("so good ", "catJAM", " ", "catJAM", " ok").inOrder()
        assertThat(pieces[1].emote!!.aspect).isEqualTo(2f)
        assertThat(ChatText.pieces("catJAMs", set).single().emote).isNull()
    }

    @Test
    fun twitchPlacedEmotesCountCodePoints() {
        // "😀 Kappa hi": the emoji is two chars but one code point, so Kappa is at 2-6.
        val pieces = ChatText.pieces("😀 Kappa hi", EmoteSet.EMPTY, listOf(PlacedEmote("25", 2, 6)))
        assertThat(pieces.map { it.text }).containsExactly("😀 ", "Kappa", " hi").inOrder()
        assertThat(pieces[1].emote!!.url).isEqualTo("https://static-cdn.jtvnw.net/emoticons/v2/25/default/dark/2.0")
    }

    @Test
    fun badPositionsAreIgnored() {
        val pieces = ChatText.pieces("hi", EmoteSet.EMPTY, listOf(PlacedEmote("1", 0, 9)))
        assertThat(pieces.single().text).isEqualTo("hi")
    }
}
