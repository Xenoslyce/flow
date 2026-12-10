package io.github.aedev.flow.ui.components.musicplayer.mini

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.CoverShape
import io.github.aedev.flow.data.local.MiniCoverMotion
import io.github.aedev.flow.data.local.MiniCoverShape
import org.junit.Test

class TrackCoverShapeTest {
    private val shapes = listOf(CoverShape.COOKIE_9, CoverShape.HEART, CoverShape.GEM)

    @Test
    fun `a morphing look gives the song the shape the mini player picks by its id`() {
        val look = MiniPlayerLook(coverShape = MiniCoverShape.MORPHING, coverShapes = shapes, pausedShape = CoverShape.CIRCLE)

        val cover = look.trackCoverShape("dQw4w9WgXcQ")

        assertThat(cover.playing).isEqualTo(shapes[miniCoverShapeIndex("dQw4w9WgXcQ", shapes.size)])
        assertThat(cover.paused).isEqualTo(CoverShape.CIRCLE)
    }

    @Test
    fun `no paused shape keeps the song's own shape while paused`() {
        val look = MiniPlayerLook(coverShape = MiniCoverShape.MORPHING, coverShapes = shapes, pausedShape = null)

        val cover = look.trackCoverShape("a")

        assertThat(cover.paused).isEqualTo(cover.playing)
    }

    @Test
    fun `the paused shape counts only when the cover morphs on play`() {
        val still = MiniPlayerLook(coverShape = MiniCoverShape.MORPHING, coverMotion = MiniCoverMotion.STILL, coverShapes = shapes)
        val always = still.copy(coverMotion = MiniCoverMotion.ALWAYS)

        assertThat(still.trackCoverShape("a").paused).isEqualTo(still.trackCoverShape("a").playing)
        assertThat(always.trackCoverShape("a").paused).isEqualTo(always.trackCoverShape("a").playing)
    }

    @Test
    fun `a circle look is a circle whatever the song`() {
        val look = MiniPlayerLook(coverShape = MiniCoverShape.CIRCLE, coverShapes = shapes, pausedShape = CoverShape.HEART)

        assertThat(look.trackCoverShape("anything")).isEqualTo(TrackCoverShape(CoverShape.CIRCLE, CoverShape.CIRCLE))
    }

    @Test
    fun `a classic look is the plain square everywhere and never moves`() {
        val look =
            MiniPlayerLook(
                coverShape = MiniCoverShape.CLASSIC,
                coverMotion = MiniCoverMotion.ALWAYS,
                coverShapes = shapes,
                pausedShape = CoverShape.HEART,
            )

        assertThat(look.trackCoverShape("anything")).isEqualTo(TrackCoverShape(CoverShape.CLASSIC, CoverShape.CLASSIC))
        assertThat(look.gridCoverShape).isEqualTo(CoverShape.CLASSIC)
        assertThat(look.drawnCoverMotion).isEqualTo(MiniCoverMotion.STILL)
        assertThat(look.copy(coverShape = MiniCoverShape.MORPHING).drawnCoverMotion).isEqualTo(MiniCoverMotion.ALWAYS)
    }

    @Test
    fun `an empty shape list falls back to the defaults instead of failing`() {
        val look = MiniPlayerLook(coverShape = MiniCoverShape.MORPHING, coverShapes = emptyList(), pausedShape = null)

        assertThat(look.trackCoverShape("a").playing).isNotNull()
    }

    @Test
    fun `a grid wears one shape from the setting`() {
        assertThat(MiniPlayerLook(coverShape = MiniCoverShape.MORPHING, coverShapes = shapes).gridCoverShape).isEqualTo(CoverShape.COOKIE_9)
        assertThat(MiniPlayerLook(coverShape = MiniCoverShape.CIRCLE, coverShapes = shapes).gridCoverShape).isEqualTo(CoverShape.CIRCLE)
        assertThat(
            MiniPlayerLook(coverShape = MiniCoverShape.MORPHING, coverShapes = emptyList()).gridCoverShape,
        ).isEqualTo(CoverShape.CIRCLE)
    }
}
