package io.github.aedev.flow.player.surface

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.player.surface.MissingPicturePolicy.Action
import org.junit.Test

class MissingPicturePolicyTest {
    private fun decide(
        watched: String = "next",
        current: String? = "next",
        firstFrame: String? = "previous",
        playing: Boolean = true,
        videoOff: Boolean = false,
        surfaceValid: Boolean = true,
        videoSelected: Boolean = true,
        localFile: Boolean = false,
        sabr: Boolean = false,
        alreadyRecovered: Boolean = false,
    ): Action =
        MissingPicturePolicy.decide(
            watchedVideoId = watched,
            currentVideoId = current,
            firstFrameVideoId = firstFrame,
            playing = playing,
            videoOff = videoOff,
            surfaceValid = surfaceValid,
            videoSelected = videoSelected,
            localFile = localFile,
            sabr = sabr,
            alreadyRecovered = alreadyRecovered,
        )

    @Test
    fun `a video track that drew nothing gets its codec flushed`() {
        assertThat(decide()).isEqualTo(Action.RESYNC)
    }

    @Test
    fun `a window with no video track is loaded again`() {
        assertThat(decide(videoSelected = false)).isEqualTo(Action.RELOAD)
    }

    @Test
    fun `a SABR session is loaded again rather than seeked, since a seek rebuilds it anyway`() {
        assertThat(decide(sabr = true)).isEqualTo(Action.RELOAD)
    }

    @Test
    fun `nothing happens once the first frame came`() {
        assertThat(decide(firstFrame = "next")).isEqualTo(Action.NONE)
        assertThat(decide(firstFrame = "next", videoSelected = false)).isEqualTo(Action.NONE)
    }

    @Test
    fun `nothing happens when the player has moved on to another video`() {
        assertThat(decide(current = "later")).isEqualTo(Action.NONE)
        assertThat(decide(current = null)).isEqualTo(Action.NONE)
    }

    @Test
    fun `sound only, a paused player and a missing surface are not a missing picture`() {
        assertThat(decide(videoOff = true)).isEqualTo(Action.NONE)
        assertThat(decide(playing = false)).isEqualTo(Action.NONE)
        assertThat(decide(surfaceValid = false)).isEqualTo(Action.NONE)
    }

    @Test
    fun `each video gets one recovery, so a picture that never comes cannot loop`() {
        assertThat(decide(alreadyRecovered = true)).isEqualTo(Action.NONE)
        assertThat(decide(alreadyRecovered = true, videoSelected = false)).isEqualTo(Action.NONE)
    }

    @Test
    fun `a downloaded file is flushed when it has video and left alone when it is sound only`() {
        assertThat(decide(localFile = true)).isEqualTo(Action.RESYNC)
        assertThat(decide(localFile = true, videoSelected = false)).isEqualTo(Action.NONE)
    }

    @Test
    fun `a detach for the attached holder or for whatever is attached forgets the first frame`() {
        val attached = Any()
        assertThat(MissingPicturePolicy.detachForgetsFrame(requested = attached, attached = attached)).isTrue()
        assertThat(MissingPicturePolicy.detachForgetsFrame(requested = null, attached = attached)).isTrue()
    }

    @Test
    fun `a stale detach keeps the first frame of the surface that is drawing`() {
        assertThat(MissingPicturePolicy.detachForgetsFrame(requested = Any(), attached = Any())).isFalse()
    }

    @Test
    fun `a detach with nothing attached has no frame to forget`() {
        assertThat(MissingPicturePolicy.detachForgetsFrame(requested = null, attached = null)).isFalse()
        assertThat(MissingPicturePolicy.detachForgetsFrame(requested = Any(), attached = null)).isFalse()
    }
}
