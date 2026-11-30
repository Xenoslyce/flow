package io.github.aedev.flow.data.scrobble.override

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedChannel
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedVideo
import org.junit.Test

class MusicOverridesTest {
    @Test
    fun `a marked video or channel is marked, nothing else is`() {
        val marks =
            MusicOverrides()
                .withVideo(MarkedVideo("v1", "Song", "Band"), marked = true)
                .withChannel(MarkedChannel("UC1", "Band"), marked = true)

        assertThat(marks.marks("v1", "UCother")).isTrue()
        assertThat(marks.marks("v2", "UC1")).isTrue()
        assertThat(marks.marks("v2", "UC2")).isFalse()
        assertThat(marks.marks("v2", "")).isFalse()
        assertThat(marks.marks("", null)).isFalse()
    }

    @Test
    fun `unmarking removes the entry and marking again moves it last`() {
        val marks =
            MusicOverrides()
                .withVideo(MarkedVideo("a"), true)
                .withVideo(MarkedVideo("b"), true)
                .withVideo(MarkedVideo("a"), true)
        assertThat(marks.videos.map { it.id }).containsExactly("b", "a").inOrder()
        assertThat(marks.withVideo(MarkedVideo("b"), false).videos.map { it.id }).containsExactly("a")
    }

    @Test
    fun `blank ids are never stored`() {
        val marks = MusicOverrides().withVideo(MarkedVideo(" "), true).withChannel(MarkedChannel(""), true)
        assertThat(marks.isEmpty).isTrue()
    }

    @Test
    fun `the oldest video drops off past the cap`() {
        var marks = MusicOverrides()
        repeat(MusicOverrides.MAX_VIDEOS + 1) { marks = marks.withVideo(MarkedVideo("v$it"), true) }
        assertThat(marks.videos).hasSize(MusicOverrides.MAX_VIDEOS)
        assertThat(marks.marksVideo("v0")).isFalse()
        assertThat(marks.marksVideo("v${MusicOverrides.MAX_VIDEOS}")).isTrue()
    }

    @Test
    fun `round trips through the shared JSON shape`() {
        val marks =
            MusicOverrides()
                .withVideo(MarkedVideo("dQw4w9WgXcQ", "Never Gonna Give You Up", "Rick Astley"), true)
                .withChannel(MarkedChannel("UCuAXFkgsw1L7xaCfnd5JJOw", "Rick Astley"), true)
        val json = MusicOverrides.encode(marks)

        assertThat(json).isEqualTo(
            """{"v":1,"videos":[{"id":"dQw4w9WgXcQ","title":"Never Gonna Give You Up","channel":"Rick Astley"}],""" +
                """"channels":[{"id":"UCuAXFkgsw1L7xaCfnd5JJOw","name":"Rick Astley"}]}""",
        )
        assertThat(MusicOverrides.decode(json)).isEqualTo(marks)
    }

    @Test
    fun `reads the desktop's JSON, unknown fields and duplicates included`() {
        val json = """{"v":1,"videos":[{"id":"a","title":"A","extra":1},{"id":"a"},{"id":""}],"channels":[],"later":true}"""
        val marks = MusicOverrides.decode(json)
        assertThat(marks.videos.map { it.id }).containsExactly("a")
        assertThat(marks.videos.single().title).isEqualTo("A")
    }

    @Test
    fun `a missing or broken value reads as no marks`() {
        assertThat(MusicOverrides.decode(null).isEmpty).isTrue()
        assertThat(MusicOverrides.decode("").isEmpty).isTrue()
        assertThat(MusicOverrides.decode("{not json").isEmpty).isTrue()
        assertThat(MusicOverrides.decode("[]").isEmpty).isTrue()
    }
}
