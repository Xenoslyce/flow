package io.github.aedev.flow.data.playlist.importcsv

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * A playlist export is a sequence of occurrences, not a set: A B A C keeps four slots,
 * including the second A (ULTRA-037, case P01). Duplicate rows are the curator's intent
 * until matching/persistence says otherwise.
 */
class PlaylistCsvOccurrenceTest {
    @Test
    fun `repeated rows keep their occurrence in order`() {
        val csv =
            "Track Name,Artist Name(s),Album Name\n" +
                "Alpha,Fictional One,Record One\n" +
                "Beta,Fictional Two,Record Two\n" +
                "Alpha,Fictional One,Record One\n" +
                "Gamma,Fictional Three,Record Three\n"

        val result = PlaylistCsvParser.parse(csv)
        check(result is PlaylistCsvRead.Read)

        assertThat(result.tracks)
            .containsExactly(
                ImportedPlaylistTrack("Alpha", "Fictional One", "Record One"),
                ImportedPlaylistTrack("Beta", "Fictional Two", "Record Two"),
                ImportedPlaylistTrack("Alpha", "Fictional One", "Record One"),
                ImportedPlaylistTrack("Gamma", "Fictional Three", "Record Three"),
            ).inOrder()
        assertThat(result.skippedRows).isEqualTo(0)
    }

    @Test
    fun `adjacent repeats are occurrences too`() {
        val csv =
            "Title,Artist,Album\n" +
                "Loop,Loop Artist,Loop Album\n" +
                "Loop,Loop Artist,Loop Album\n"

        val result = PlaylistCsvParser.parse(csv)
        check(result is PlaylistCsvRead.Read)

        assertThat(result.tracks).hasSize(2)
        assertThat(result.skippedRows).isEqualTo(0)
    }
}
