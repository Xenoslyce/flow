package io.github.aedev.flow.ui.screens.settings.index

import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.settings.SettingEntry
import io.github.aedev.flow.ui.components.settings.SettingsDestination

/** The radio dials under Player & playback › Music. */
internal object PlaybackRadioIndex {
    val radioMix =
        SettingEntry(
            key = "playback.radio_mix",
            title = R.string.settings_radio_mix_title,
            keywords = R.string.settings_keywords_radio_mix,
            section = R.string.settings_section_music,
            destination = SettingsDestination.PLAYBACK,
        )

    val all = listOf(radioMix)
}
