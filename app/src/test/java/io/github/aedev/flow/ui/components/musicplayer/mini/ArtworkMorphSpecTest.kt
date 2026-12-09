@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.aedev.flow.ui.components.musicplayer.mini

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * OMEGA Part 16, motion classes. The cover morph encodes playback state, so it keeps one timing
 * whatever motion scheme the screen around it sets: the player sheet sets expressive, the root sets
 * standard, and neither may change how the cover moves.
 */
class ArtworkMorphSpecTest {
    @Test
    fun `the cover morph is the standard spatial spring and never the expressive one`() {
        assertThat(ArtworkMorphSpec).isEqualTo(MotionScheme.standard().slowSpatialSpec<Float>())
        assertThat(ArtworkMorphSpec).isNotEqualTo(MotionScheme.expressive().slowSpatialSpec<Float>())
    }
}
