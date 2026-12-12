package io.github.aedev.flow.player.surface

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MissingPictureMarkTest {
    private fun pictureIsUp(
        watched: String = "next",
        current: String? = "next",
        firstFrame: String? = "previous",
        playing: Boolean = true,
        videoOff: Boolean = false,
        surfaceValid: Boolean = true,
        drawn: Int = 12,
    ): Boolean =
        MissingPicturePolicy.pictureIsUp(
            watchedVideoId = watched,
            currentVideoId = current,
            firstFrameVideoId = firstFrame,
            playing = playing,
            videoOff = videoOff,
            surfaceValid = surfaceValid,
            drawnSincePlaying = drawn,
        )

    @Test
    fun `frames drawn to a live surface with another video's mark mean the picture is up`() {
        assertThat(pictureIsUp()).isTrue()
        assertThat(pictureIsUp(firstFrame = null)).isTrue()
    }

    @Test
    fun `a picture that already has its mark needs nothing`() {
        assertThat(pictureIsUp(firstFrame = "next")).isFalse()
    }

    @Test
    fun `nothing drawn, or a frame left over from a surface swap, is no picture`() {
        assertThat(pictureIsUp(drawn = 0)).isFalse()
        assertThat(pictureIsUp(drawn = 1)).isFalse()
        assertThat(pictureIsUp(drawn = MissingPicturePolicy.MIN_DRAWN_FRAMES)).isTrue()
    }

    @Test
    fun `frames drawn where nobody can see them don't count`() {
        assertThat(pictureIsUp(surfaceValid = false)).isFalse()
        assertThat(pictureIsUp(videoOff = true)).isFalse()
    }

    @Test
    fun `a video the player has moved on from, or that isn't playing, is left alone`() {
        assertThat(pictureIsUp(current = "after")).isFalse()
        assertThat(pictureIsUp(playing = false)).isFalse()
    }

    @Test
    fun `counts since an earlier reading are the difference`() {
        val earlier = FrameCounts(fed = 100, drawn = 90, skipped = 3, dropped = 2, toKeyframe = 0, decoderStarts = 1)
        val later = FrameCounts(fed = 190, drawn = 178, skipped = 3, dropped = 5, toKeyframe = 1, decoderStarts = 2)
        assertThat(later.since(earlier))
            .isEqualTo(FrameCounts(fed = 90, drawn = 88, skipped = 0, dropped = 3, toKeyframe = 1, decoderStarts = 1))
    }

    @Test
    fun `with no earlier reading from the same counters, all of it counts`() {
        val counts = FrameCounts(fed = 30, drawn = 28)
        assertThat(counts.since(null)).isEqualTo(counts)
    }
}
