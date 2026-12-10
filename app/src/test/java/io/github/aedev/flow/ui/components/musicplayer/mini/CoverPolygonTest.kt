package io.github.aedev.flow.ui.components.musicplayer.mini

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.CoverShape
import org.junit.Test

class CoverPolygonTest {
    @Test
    fun `a cover that never turns fills its slot edge to edge`() {
        val bounds = CoverShape.CLASSIC.filledPolygon().calculateBounds(approximate = false)

        assertThat(bounds[0]).isWithin(EPSILON).of(0f)
        assertThat(bounds[1]).isWithin(EPSILON).of(0f)
        assertThat(bounds[2]).isWithin(EPSILON).of(1f)
        assertThat(bounds[3]).isWithin(EPSILON).of(1f)
    }

    @Test
    fun `a turning cover shrinks a square so every angle of it fits`() {
        val bounds = CoverShape.CLASSIC.coverPolygon().calculateBounds(approximate = false)

        assertThat(bounds[2] - bounds[0]).isLessThan(0.8f)
    }

    private companion object {
        const val EPSILON = 0.01f
    }
}
