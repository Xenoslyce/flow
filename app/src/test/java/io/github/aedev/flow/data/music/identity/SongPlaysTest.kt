package io.github.aedev.flow.data.music.identity

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Play counts for one song played from several sources land on one row. */
class SongPlaysTest {
    private val titles =
        mapOf(
            "dQw4w9WgXcQ" to "Blinding Lights",
            "vid_upload1" to "The Weeknd - Blinding Lights (Official Video)",
            "soundcloud_42" to "Blinding Lights",
            "local_7" to "Blinding Lights",
            "remix_vid01" to "Blinding Lights (Chromatics Remix)",
            "other_song1" to "Blinding Lights",
            "no_artist01" to "Blinding Lights",
        )
    private val artists =
        mapOf(
            "dQw4w9WgXcQ" to "The Weeknd",
            "vid_upload1" to "The Weeknd",
            "soundcloud_42" to "The Weeknd & Ariana Grande",
            "local_7" to "The Weeknd",
            "remix_vid01" to "The Weeknd",
            "other_song1" to "Someone Else",
        )

    // The ledger stores each play's song key when it records the play.
    private val keys = titles.mapValues { (id, title) -> SongIdentity.titleKey(title, artists[id].orEmpty()) }

    private fun fold(counts: Map<String, Int>) =
        SongPlays.fold(counts, keys::get, artists::get) {
            !it.startsWith("soundcloud_") &&
                !it.startsWith("local_")
        }

    @Test
    fun `one song from four sources is one row on its YouTube id`() {
        val folded = fold(mapOf("soundcloud_42" to 5, "local_7" to 3, "dQw4w9WgXcQ" to 1, "vid_upload1" to 2))
        assertThat(folded).hasSize(1)
        // Both YouTube ids are preferred; the more played one keeps the row.
        assertThat(folded).containsEntry("vid_upload1", 11)
    }

    @Test
    fun `remixes, namesakes and songs without an artist stay apart`() {
        val counts = mapOf("dQw4w9WgXcQ" to 4, "remix_vid01" to 2, "other_song1" to 3, "no_artist01" to 1)
        assertThat(fold(counts)).isEqualTo(counts)
    }

    @Test
    fun `an off-YouTube song alone keeps its own id`() {
        val folded = fold(mapOf("soundcloud_42" to 2, "local_7" to 6, "other_song1" to 1))
        assertThat(folded).containsExactly("local_7", 8, "other_song1", 1)
    }
}
