package io.github.aedev.flow.ui.screens.settings.index

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppearanceClassesTest {
    private val pageKeys = AppearanceClasses.pages.map { it.key }

    @Test
    fun `every appearance setting declares its class`() {
        val unclassified = pageKeys.filter { it !in AppearanceClasses.byKey && it !in AppearanceClasses.actions }
        assertThat(unclassified).isEmpty()
    }

    @Test
    fun `every class names a setting that still exists`() {
        assertThat(AppearanceClasses.byKey.keys - pageKeys.toSet()).isEmpty()
        assertThat(AppearanceClasses.actions - pageKeys.toSet()).isEmpty()
    }

    @Test
    fun `home display mode and cards per row are modes`() {
        assertThat(AppearanceClasses.byKey["appearance.home_view_mode"]).isEqualTo(AppearanceClass.MODE)
        assertThat(AppearanceClasses.byKey["appearance.home_columns"]).isEqualTo(AppearanceClass.MODE)
    }

    @Test
    fun `every setting with a restrained default is a look, never a mode`() {
        val moved =
            listOf(
                "appearance.music_artwork_size",
                "player_appearance.music_background",
                "player_appearance.mini_background",
                "player_appearance.mini_cover_shapes",
                "player_appearance.idle_progress_bar",
                "player_appearance.scrub_preview",
                "player_appearance.lyrics_animation",
                "player_appearance.lyrics_glow",
                "player_appearance.lyrics_blur_other_lines",
                "player_appearance.lyrics_alignment",
                "player_appearance.artwork_control_colors",
                "player_appearance.video_artwork_colors",
            )
        moved.forEach { key ->
            assertThat(AppearanceClasses.byKey[key]).isAnyOf(AppearanceClass.PRESENTATION, AppearanceClass.PLAYER_ONLY)
        }
    }
}
