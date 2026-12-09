package io.github.aedev.flow.ui.screens.settings.index

import io.github.aedev.flow.ui.components.settings.SettingEntry

/**
 * Fork: what a restrained default may touch (OMEGA 8.1, 8.9).
 *
 * MODE chooses what a surface is: list or grid, shelf or feed, card or row, aspect ratio, what a surface
 * holds. It also holds behaviour, what a tap, swipe or scroll does, because restraint is about looks.
 * Defaults never move a MODE setting. PRESENTATION is how a chosen layout looks, and PLAYER_ONLY is a
 * look only the player shows; both may ship a restrained default (AppearanceDefaults).
 */
internal enum class AppearanceClass {
    MODE,
    PRESENTATION,
    PLAYER_ONLY,
}

/**
 * Every Appearance and Player Appearance setting by its index key, with its class. The class sits here
 * rather than on each entry so the upstream index files stay as they are; AppearanceClassesTest fails
 * when an entry on these pages has no class, so a new setting cannot slip in unclassified.
 */
internal object AppearanceClasses {
    /** The pages whose settings are classified: Appearance, its sub-pages and Player Appearance. */
    val pages: List<SettingEntry>
        get() =
            AppearanceIndex.all + NavigationBarIndex.all + ThemeIndex.all + CustomThemeIndex.all +
                DateTimeIndex.all + FontIndex.all + PlayerAppearanceIndex.all

    /** Rows that open something rather than hold a value, so they have no default to classify. */
    val actions = setOf("custom_themes.create", "custom_themes.import")

    private val mode = AppearanceClass.MODE
    private val look = AppearanceClass.PRESENTATION
    private val player = AppearanceClass.PLAYER_ONLY

    val byKey: Map<String, AppearanceClass> =
        mapOf(
            // Appearance
            "appearance.app_icon" to look,
            "appearance.interface_mode" to mode,
            "appearance.flow_next" to mode,
            "appearance.skeleton_gradient" to look,
            "appearance.loading_animation" to look,
            "appearance.marquee" to look,
            "appearance.classic_loading_indicator" to look,
            "appearance.haptics" to mode,
            "appearance.haptics_ignore_system" to mode,
            "appearance.highlight_new_settings" to look,
            "appearance.highlight_new_settings_days" to look,
            "appearance.home_view_mode" to mode,
            "appearance.home_columns" to mode,
            "appearance.music_artwork_size" to look,
            "appearance.library_previews" to mode,
            "appearance.separate_playlists" to mode,
            "appearance.app_logo" to mode,
            "appearance.top_bar_profile" to mode,
            "appearance.settings_in_profile_menu" to mode,
            "appearance.top_bar_hide_on_scroll" to mode,
            "appearance.video_card_style" to mode,
            "appearance.group_badges" to mode,
            "appearance.card_like_buttons" to mode,
            "appearance.card_watch_progress" to mode,
            "appearance.card_mark_watched" to mode,
            // Navigation bar
            "navigation_bar.style" to look,
            "navigation_bar.labels" to look,
            "navigation_bar.scroll" to mode,
            "navigation_bar.mini_beside" to mode,
            "navigation_bar.scrub" to mode,
            "navigation_bar.icon_pop" to look,
            "navigation_bar.home" to mode,
            "navigation_bar.shorts" to mode,
            "navigation_bar.music" to mode,
            "navigation_bar.search" to mode,
            "navigation_bar.hide_top_search" to mode,
            "navigation_bar.explore" to mode,
            "navigation_bar.downloads" to mode,
            "navigation_bar.local_media" to mode,
            "navigation_bar.hide_on_scroll" to mode,
            "navigation_bar.show_on_search" to mode,
            "navigation_bar.show_on_other_pages" to mode,
            "navigation_bar.order" to mode,
            // Theme, date and time, font
            "theme.follow_system" to mode,
            "theme.light_mode_theme" to look,
            "theme.dark_mode_theme" to look,
            "theme.dark_mode_style" to look,
            "theme.style" to look,
            "theme.palettes" to look,
            "theme.material_you" to look,
            "date_time.mode" to look,
            "date_time.format" to look,
            "date_time.override.lists" to look,
            "date_time.override.watch" to look,
            "date_time.override.description" to look,
            "font.choice" to look,
            "font.custom_file" to look,
            // Player appearance: video player
            "player_appearance.slider_style" to player,
            "player_appearance.portrait_width" to player,
            "player_appearance.portrait_custom" to player,
            "player_appearance.fullscreen_width" to player,
            "player_appearance.fullscreen_custom" to player,
            "player_appearance.idle_progress_bar" to player,
            "player_appearance.scrub_preview" to player,
            "player_appearance.frame_step" to player,
            "player_appearance.adaptive_size" to mode,
            "player_appearance.fullscreen_zoom_to_fill" to mode,
            "player_appearance.scroll_away" to mode,
            "player_appearance.ambient_mode" to player,
            "player_appearance.ambient_glow" to player,
            "player_appearance.immersive_glow" to player,
            "player_appearance.immersive_scroll_dim" to player,
            "player_appearance.glow_battery_saver" to player,
            "player_appearance.ambient_motion" to player,
            "player_appearance.video_artwork_colors" to player,
            "player_appearance.grouped_quality" to mode,
            "player_appearance.paid_promotion" to mode,
            "player_appearance.gesture_overlay" to player,
            "player_appearance.side_panel_width" to player,
            "player_appearance.shorts_ui" to player,
            // Player appearance: music player
            "player_appearance.music_background" to player,
            "player_appearance.music_title_align" to player,
            "player_appearance.music_layout_style" to mode,
            "player_appearance.music_follow_light_theme" to player,
            "player_appearance.music_lyrics_on_cover" to mode,
            "player_appearance.hide_music_artwork" to mode,
            "player_appearance.animated_artwork" to player,
            "player_appearance.animated_artwork_source" to player,
            "player_appearance.animated_artwork_wifi_only" to player,
            "player_appearance.animated_artwork_quality" to player,
            "player_appearance.artwork_control_colors" to player,
            "player_appearance.plain_control_colors" to player,
            "player_appearance.music_split_transport" to player,
            "player_appearance.music_sleep_timer_button" to mode,
            "player_appearance.lyrics_animation" to player,
            "player_appearance.lyrics_glow" to player,
            "player_appearance.lyrics_blur_other_lines" to player,
            "player_appearance.lyrics_background" to player,
            "player_appearance.lyrics_alignment" to player,
            // Player appearance: mini players, seen on every page
            "player_appearance.mini_cover_shape" to look,
            "player_appearance.mini_cover_motion" to look,
            "player_appearance.mini_cover_shapes" to look,
            "player_appearance.mini_cover_paused_shape" to look,
            "player_appearance.mini_bar_progress" to look,
            "player_appearance.mini_cover_ring" to look,
            "player_appearance.mini_background" to look,
            "player_appearance.mini_buttons" to mode,
            "player_appearance.mini_cover_tap" to mode,
            "player_appearance.mini_long_press" to mode,
            "player_appearance.mini_bar_swipe_left" to mode,
            "player_appearance.mini_bar_swipe_right" to mode,
            "player_appearance.queue_swipe_left" to mode,
            "player_appearance.queue_swipe_right" to mode,
            "player_appearance.mini_player_size" to look,
            "player_appearance.mini_player_skip" to mode,
            "player_appearance.mini_player_next_prev" to mode,
        )
}
