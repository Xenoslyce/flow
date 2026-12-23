package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.radio.RadioEdits
import org.junit.Test

/** A radio pool saved before the fan-edit rules comes back without its fan edits, even when one is playing. */
class RestoredPoolEditsTest {
    private fun track(
        id: String,
        title: String,
        video: Boolean = false,
    ) = MusicTrack(videoId = id, title = title, artist = "Playboi Carti", thumbnailUrl = "", duration = 200, isVideoSong = video)

    @Test
    fun `fan-edit uploads leave and songs stay`() {
        val pool =
            listOf(
                track("a", "Sky"),
                track("soundcloud_1234", "POP OUT But beis actually fixed and got an intro (Ultimate)"),
                track("b", "CARTI (Narcissist intro)", video = true),
                track("c", "Strobe (Extended Mix)"),
                track("d", "Intro"),
                track("e", "Sky (Extended Intro)"),
            )

        assertThat(RadioEdits.restoredPool(pool).map { it.videoId }).containsExactly("a", "c", "d", "e").inOrder()
    }
}
