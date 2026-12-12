package io.github.aedev.flow.data.local

/**
 * Fork: the shipped look of the presentation and player-only settings that moved to a restrained
 * default, in one place so the store, the view models and every first frame agree (OMEGA 8.2, 8.3).
 *
 * Solid surfaces over blur and gradient, artwork colour kept off the controls, one cover shape with no
 * per-track pick, decoration still, text leading. Motion that shows playback state keeps its
 * behaviour: the cover still morphs on play and synced lyrics still fill and follow the song. Mode
 * settings (grid or list, columns, what a surface holds) are not here; they ship as they always did
 * (OMEGA 8.5). A value someone already chose is never rewritten (OMEGA 8.7): these only answer for a
 * key nobody has set. The classes live in [AppearanceClasses][io.github.aedev.flow.ui.screens.settings.index.AppearanceClasses].
 */
object AppearanceDefaults {
    /** Music artwork size: the small preset, 104dp cards, well over the 48dp touch minimum. */
    const val GRID_ITEM_SIZE = "SMALL"

    /** The app's own surface behind the music player, not the cover blurred into a gradient. */
    val musicPlayerBackground = MusicPlayerBackgroundStyle.DEFAULT

    /** The app's surface behind the mini player, the look Flow Next already forced. */
    val miniBarBackground = MiniBarBackground.APP_THEME

    /** With the video's controls hidden, the progress line sits under the picture, not over it. */
    val idleProgressBar = IdleProgressBar.BELOW_VIDEO

    /** A scrub shows the single frame under the thumb rather than a filmstrip. */
    val scrubPreview = ScrubPreviewStyle.FRAME

    /** Synced lines fill as they are sung and nothing more: no rising letters, no swell. */
    val lyricsAnimation = LyricsAnimationStyle.CALM

    /** Held notes do not glow. */
    val lyricsGlow = LyricsGlow.OFF

    /** Lines that are not being sung stay sharp. */
    const val LYRICS_BLUR_OTHER_LINES = false

    /** Lyrics read from the leading edge, like every other block of text. */
    const val LYRICS_TEXT_ALIGN = LYRICS_ALIGN_LEFT

    /** Flow Next, the quieter look, is how Flow Ultra looks out of the box (owner, Dec 12). */
    const val FLOW_NEXT_UI = true
}
