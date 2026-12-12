package io.github.aedev.flow.data.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EmoteJsonTest {
    @Test
    fun sevenTv() {
        val body =
            """{"emote_set":{"emotes":[{"id":"1","name":"catJAM","data":{"host":{"url":"//cdn.7tv.app/emote/AB",""" +
                """"files":[{"name":"1x.webp","width":64,"height":32}]}}}]}}"""
        val emote = EmoteJson.sevenTvUser(body).single()
        assertThat(emote.url).isEqualTo("https://cdn.7tv.app/emote/AB/2x.webp")
        assertThat(emote.aspect).isEqualTo(2f)
        assertThat(EmoteJson.sevenTvSet("""{"emotes":[]}""")).isEmpty()
    }

    @Test
    fun bttv() {
        val body =
            """{"channelEmotes":[{"id":"abc123","code":"Pog"}],""" +
                """"sharedEmotes":[{"id":"def456","code":"Wow"},{"id":"../x","code":"Bad"}]}"""
        assertThat(EmoteJson.bttvUser(body).map { it.name }).containsExactly("Pog", "Wow").inOrder()
        assertThat(EmoteJson.bttvGlobal("""[{"id":"zz","code":"Z"}]""").single().url)
            .isEqualTo("https://cdn.betterttv.net/emote/zz/2x.webp")
    }

    @Test
    fun ffzOnlyDefaultGlobalSets() {
        val body =
            """{"default_sets":[3],"sets":{"3":{"emoticons":[{"name":"A","width":28,"height":28,"urls":{"1":"//cdn.ffz/1"}}]},""" +
                """"4":{"emoticons":[{"name":"B","urls":{"1":"https://cdn.ffz/2"}}]}}}"""
        val emotes = EmoteJson.ffzGlobal(body)
        assertThat(emotes.map { it.name }).containsExactly("A")
        assertThat(emotes.single().url).isEqualTo("https://cdn.ffz/1")
        assertThat(EmoteJson.ffzRoom(body).map { it.name }).containsExactly("A", "B")
    }
}
