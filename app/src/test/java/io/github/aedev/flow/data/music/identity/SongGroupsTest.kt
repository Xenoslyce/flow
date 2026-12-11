package io.github.aedev.flow.data.music.identity

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Recognizing one song again joins its earlier recognitions instead of adding a row. */
class SongGroupsTest {
    private data class Heard(
        val title: String,
        val artist: String,
        val trackId: String? = null,
        val isrc: String? = null,
    )

    private fun groups(vararg rows: Heard) =
        SongGroups.of(rows.toList(), Heard::title, Heard::artist) { listOf(it.trackId, it.isrc) }.map { group -> group.map { it.title } }

    @Test
    fun `one song heard three times is one group, newest first`() {
        val result =
            groups(
                Heard("Blinding Lights", "The Weeknd", trackId = "1"),
                Heard("Intro", "The xx"),
                Heard("Blinding Lights (Radio Edit)", "The Weeknd"),
                Heard("Blinding Lights", "The Weeknd", trackId = "1"),
            )
        assertThat(
            result,
        ).containsExactly(listOf("Blinding Lights", "Blinding Lights (Radio Edit)", "Blinding Lights"), listOf("Intro")).inOrder()
    }

    @Test
    fun `a shared ISRC joins titles that differ`() {
        val result =
            groups(Heard("Song A", "X", isrc = "USUM71900001"), Heard("Song A - 2019 Remaster", "X Official", isrc = "USUM71900001"))
        assertThat(result).hasSize(1)
    }

    @Test
    fun `remixes and namesakes stay apart`() {
        val result =
            groups(
                Heard("Intro", "The xx"),
                Heard("Intro", "M83"),
                Heard("Blinding Lights", "The Weeknd"),
                Heard("Blinding Lights (Chromatics Remix)", "The Weeknd"),
            )
        assertThat(result).hasSize(4)
    }
}
