package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** YouTube Music's own radio page leaves out fan-edit video uploads and keeps every song's own audio. */
class RadioEditsPageTest {
    private fun track(
        id: String,
        title: String,
        video: Boolean,
    ) = MusicTrack(videoId = id, title = title, artist = "Playboi Carti", thumbnailUrl = "", duration = 200, isVideoSong = video)

    @Test
    fun `fan-edit uploads leave, songs and official videos stay`() {
        val page =
            listOf(
                track("a", "Sky", video = false),
                track("b", "POP OUT (Extended Intro)", video = true),
                track("c", "Strobe (Extended Mix)", video = false),
                track("d", "Magnolia (Official Video)", video = true),
                track("e", "Sky (sped up)", video = true),
            )

        assertThat(RadioEdits.page(page, seedTitle = "CRUSH").map { it.videoId }).containsExactly("a", "c", "d", "e").inOrder()
    }

    @Test
    fun `an upload carrying the seed's own marker stays`() {
        val page = listOf(track("a", "POP OUT (Extended Intro)", video = true))

        assertThat(RadioEdits.page(page, seedTitle = "Sky (Extended Intro)")).hasSize(1)
    }
}
