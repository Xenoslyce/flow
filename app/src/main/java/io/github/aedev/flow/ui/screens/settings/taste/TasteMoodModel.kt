package io.github.aedev.flow.ui.screens.settings.taste

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.data.recommendation.music.mood.MoodModelState
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import javax.inject.Inject

/** Fork (Milestone 2): the mood model's switch; turning it on downloads it once, turning it off deletes it. */
@HiltViewModel
class MoodModelViewModel
    @Inject
    constructor(
        private val moods: MoodMemory,
    ) : ViewModel() {
        val state = moods.state

        init {
            moods.start()
        }

        fun set(on: Boolean) = if (on) moods.turnOn() else moods.turnOff()
    }

/** Whether the mood model is on, downloading or off, and how many songs it has heard. */
internal fun SettingsListScope.moodModel() {
    group(key = "taste.music.mood") {
        row("taste.music.mood.row") { shape -> MoodModelRow(shape) }
    }
}

@Composable
private fun MoodModelRow(shape: Shape) {
    val model: MoodModelViewModel = hiltViewModel()
    val state by model.state.collectAsState()
    val on = state is MoodModelState.On || state is MoodModelState.Downloading
    val detail =
        when (val now = state) {
            MoodModelState.Off -> stringResource(R.string.mood_model_off)
            is MoodModelState.Downloading -> stringResource(R.string.mood_model_downloading, now.percent)
            is MoodModelState.On -> pluralStringResource(R.plurals.mood_model_on, now.songs, now.songs)
            MoodModelState.Failed -> stringResource(R.string.mood_model_failed)
        }
    TasteMeterRow(
        title = stringResource(R.string.mood_model_title),
        value = null,
        shape = shape,
        detail = detail,
        trailing = { Switch(checked = on, onCheckedChange = model::set) },
        onDpadClick = { model.set(!on) },
    )
}
