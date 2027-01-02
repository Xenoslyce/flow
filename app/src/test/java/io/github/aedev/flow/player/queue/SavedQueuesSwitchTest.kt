package io.github.aedev.flow.player.queue

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.NamedMusicQueues
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Jan 2, owner: several radios, playlists or queues going at once, saved, each picked back up where it was left. */
class SavedQueuesSwitchTest {
    private fun songs(vararg ids: String) =
        ids.map { MusicTrack(videoId = it, title = "song $it", artist = "a", thumbnailUrl = "", duration = 120) }

    private fun live(
        tracks: List<MusicTrack>,
        on: String,
        at: Long = 0,
        radio: Boolean = false,
    ) = LiveQueue(tracks, on, at, source = "Radio for song a", radio = radio)

    private var ids = 0

    private fun NamedMusicQueues.keep(
        live: LiveQueue,
        name: String? = null,
        activate: Boolean = false,
    ) = keeping(live, name, fallbackName = "Queue", activate = activate, now = 1, newId = { "q${++ids}" })

    @Test
    fun `switching away keeps the queue playing at its song and place, and switching back picks it up there`() {
        val radio = live(songs("a", "b", "c"), on = "b", at = 61_000, radio = true)
        val kept = NamedMusicQueues().keep(radio)
        val queue = kept.queues.single()
        assertThat(queue.name).isEqualTo("Radio for song a")
        assertThat(queue.kept).isFalse()
        assertThat(queue.resumeTrack?.videoId).isEqualTo("b")
        assertThat(queue.resumePositionMs).isEqualTo(61_000L)
        assertThat(queue.radio).isTrue()
    }

    @Test
    fun `the saved queue playing moves on as it grows, and another queue over it is not it`() {
        val saved = NamedMusicQueues().keep(live(songs("a", "b"), on = "a"), name = "Late night", activate = true)
        val grown = live(songs("a", "b", "c", "d"), on = "c", at = 5_000)
        val moved = saved.keep(grown)
        assertThat(moved.queues).hasSize(1)
        assertThat(moved.active?.resumeTrack?.videoId).isEqualTo("c")
        assertThat(moved.active?.tracks).hasSize(4)
        assertThat(moved.active!!.isLive(live(songs("x", "y", "z"), on = "x"))).isFalse()
    }

    @Test
    fun `queues kept for you on a switch go before the ones you named`() {
        var state = NamedMusicQueues().keep(live(songs("n"), on = "n"), name = "Mine", activate = true)
        repeat(NamedMusicQueues.MAX_UNNAMED + 2) { index -> state = state.keep(live(songs("u$index"), on = "u$index")) }
        assertThat(state.queues.count { !it.kept }).isEqualTo(NamedMusicQueues.MAX_UNNAMED)
        assertThat(state.queues.map { it.name }).contains("Mine")
    }
}
