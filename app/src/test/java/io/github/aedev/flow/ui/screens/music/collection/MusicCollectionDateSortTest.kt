package io.github.aedev.flow.ui.screens.music.collection

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** Date orders never flip a list that has no dates, and a song with no date yet counts as the newest. */
class MusicCollectionDateSortTest {
    private fun track(id: String) = MusicTrack(videoId = id, title = id, artist = "", thumbnailUrl = "", duration = 100)

    private val tracks = listOf(track("a"), track("b"), track("c"))

    @Test
    fun `newest added on a list with no dates keeps the collection order`() {
        val sorted = tracks.sortedForCollection(MusicSortOrder.NEWEST_ADDED, addedAt = emptyMap())

        assertThat(sorted.map { it.videoId }).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `a song picked up since the dates were read sorts as the newest`() {
        val sorted = tracks.sortedForCollection(MusicSortOrder.NEWEST_ADDED, addedAt = mapOf("a" to 10L, "b" to 20L))

        assertThat(sorted.map { it.videoId }).containsExactly("c", "b", "a").inOrder()
    }

    @Test
    fun `oldest added puts the undated song last`() {
        val sorted = tracks.sortedForCollection(MusicSortOrder.OLDEST_ADDED, addedAt = mapOf("b" to 10L, "c" to 20L))

        assertThat(sorted.map { it.videoId }).containsExactly("b", "c", "a").inOrder()
    }
}
