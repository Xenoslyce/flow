package io.github.aedev.flow.data.playlist.importcsv

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/**
 * Slot building preserves the export's sequence (ULTRA-037, P01): matched rows play their copy,
 * unmatched rows stay as unresolved stubs carrying the row's own credit, repeats stay repeated.
 */
class CsvSlotsTest {
    private fun track(
        id: String,
        title: String,
        artist: String,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 180)

    private val a = ImportedPlaylistTrack("Alpha", "Fictional One", "Record One")
    private val b = ImportedPlaylistTrack("Beta", "Fictional Two", "Record Two")
    private val c = ImportedPlaylistTrack("Gamma", "Fictional Three", "Record Three")

    @Test
    fun `A B A C keeps four slots with B unresolved in place`() {
        val matched =
            listOf(
                track("vidA", "Alpha", "Fictional One"),
                null,
                track("vidA", "Alpha", "Fictional One"),
                track("vidC", "Gamma", "Fictional Three"),
            )

        val slots = csvSlots(listOf(a, b, a, c), matched)

        assertThat(slots.map { it.id }).containsExactly("vidA", slots[1].id, "vidA", "vidC").inOrder()
        assertThat(slots[1].id).startsWith("csv_unresolved_")
        assertThat(slots[1].title).isEqualTo("Beta")
        assertThat(slots[1].channelName).isEqualTo("Fictional Two")
        assertThat(slots[1].duration).isEqualTo(0)
    }

    @Test
    fun `unresolved stubs for the same row in two exports share one id`() {
        val first = a.toUnresolvedVideo(0)
        val again = a.toUnresolvedVideo(0)

        assertThat(again.id).isEqualTo(first.id)
        assertThat(a.toUnresolvedVideo(2).id).isNotEqualTo(first.id)
    }
}
