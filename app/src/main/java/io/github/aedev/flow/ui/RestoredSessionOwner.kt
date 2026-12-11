package io.github.aedev.flow.ui

/**
 * Fork: whether a Continue watching card brought back as the app opened gives way to music. The
 * video side restores its card at once, while the music queue only comes back once the music
 * service connects, so the song from last time lost the slot to a card the music pages hide and
 * nothing showed. The video restore already stands back when music is there first; this keeps
 * that rule when music arrives second. Music the restored mini player setting hides leaves the
 * card alone, and so does a setting not read yet.
 */
internal fun restoredVideoYieldsToMusic(
    videoRestored: Boolean,
    hasMusic: Boolean,
    musicSettingRead: Boolean,
    musicHidden: Boolean,
): Boolean = videoRestored && hasMusic && musicSettingRead && !musicHidden
