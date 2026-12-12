package io.github.aedev.flow.ui.screens.live

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.live.LiveChatEvent
import io.github.aedev.flow.data.live.LiveLine
import org.junit.Test

class LiveChatBufferTest {
    private fun line(id: String) = LiveLine(id = id, author = "a", authorArgb = null, text = id, pieces = emptyList())

    @Test
    fun keepsTheNewestLinesAndDropsDuplicates() {
        val buffer = LiveChatBuffer(limit = 2)
        assertThat(buffer.apply(LiveChatEvent.Message(line("1"), "u1"))).isTrue()
        assertThat(buffer.apply(LiveChatEvent.Message(line("1"), "u1"))).isFalse()
        buffer.apply(LiveChatEvent.Message(line("2"), "u2"))
        buffer.apply(LiveChatEvent.Message(line("3"), "u1"))
        assertThat(buffer.lines().map { it.id }).containsExactly("2", "3").inOrder()
    }

    @Test
    fun moderationRemovesLines() {
        val buffer = LiveChatBuffer()
        listOf("1" to "u1", "2" to "u2", "3" to "u1").forEach { (id, who) -> buffer.apply(LiveChatEvent.Message(line(id), who)) }
        buffer.apply(LiveChatEvent.UserCleared("u1"))
        assertThat(buffer.lines().map { it.id }).containsExactly("2")
        buffer.apply(LiveChatEvent.Deleted("2"))
        assertThat(buffer.lines()).isEmpty()
        assertThat(buffer.apply(LiveChatEvent.Connected)).isTrue()
        assertThat(buffer.status).isEqualTo(LiveChatStatus.CONNECTED)
    }
}
