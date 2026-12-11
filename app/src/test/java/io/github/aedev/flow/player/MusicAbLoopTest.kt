package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicAbLoopTest {
    private var position = 0L
    private var song: String? = "song"
    private val sent = mutableListOf<AbLoop?>()
    private val loop = MusicAbLoop({ position }, { song }, { sent += it })

    @Test
    fun `every tap goes to the service, the third one as no loop`() {
        position = 10_000
        loop.advance()
        position = 20_000
        loop.advance()
        loop.advance()

        assertThat(sent).containsExactly(AbLoop("song", 10_000), AbLoop("song", 10_000, 20_000), null).inOrder()
        assertThat(loop.state.value).isNull()
    }

    @Test
    fun `a new song clears the buttons and leaves the service to drop its own loop`() {
        position = 10_000
        loop.advance()
        position = 20_000
        loop.advance()

        loop.songChanged("song")
        assertThat(loop.state.value).isEqualTo(AbLoop("song", 10_000, 20_000))
        loop.songChanged("other")

        assertThat(loop.state.value).isNull()
        assertThat(sent).hasSize(2)
    }

    @Test
    fun `nothing playing, nothing set`() {
        song = null
        loop.advance()

        assertThat(sent).isEmpty()
    }
}
