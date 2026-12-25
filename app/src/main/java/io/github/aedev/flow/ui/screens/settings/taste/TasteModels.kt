package io.github.aedev.flow.ui.screens.settings.taste

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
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
import io.github.aedev.flow.data.recommendation.meaning.MeaningMemory
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import javax.inject.Inject

/** Fork (Milestone 2): the on-device models' switches; turning one on downloads it once, turning it off deletes it. */
@HiltViewModel
class OnDeviceModelsViewModel
    @Inject
    constructor(
        private val moods: MoodMemory,
        private val meanings: MeaningMemory,
    ) : ViewModel() {
        val mood = moods.state
        val meaning = meanings.state

        init {
            moods.start()
            meanings.start()
        }

        fun setMood(on: Boolean) = if (on) moods.turnOn() else moods.turnOff()

        fun setMeaning(on: Boolean) = if (on) meanings.turnOn() else meanings.turnOff()
    }

/** The mood-from-sound and lyrics-meaning switches, each with what it has read so far. */
internal fun SettingsListScope.onDeviceModels() {
    group(key = "taste.music.models") {
        row("taste.music.mood.row") { shape ->
            val models: OnDeviceModelsViewModel = hiltViewModel()
            val state by models.mood.collectAsState()
            ModelRow(
                shape,
                state,
                R.string.mood_model_title,
                R.string.mood_model_off,
                R.plurals.mood_model_on,
                R.string.mood_model_failed,
                models::setMood,
            )
        }
        row("taste.music.meaning.row") { shape ->
            val models: OnDeviceModelsViewModel = hiltViewModel()
            val state by models.meaning.collectAsState()
            ModelRow(
                shape,
                state,
                R.string.meaning_model_title,
                R.string.meaning_model_off,
                R.plurals.meaning_model_on,
                R.string.mood_model_failed,
                models::setMeaning,
            )
        }
    }
}

@Composable
private fun ModelRow(
    shape: Shape,
    state: ModelState,
    @StringRes title: Int,
    @StringRes off: Int,
    @PluralsRes on: Int,
    @StringRes failed: Int,
    set: (Boolean) -> Unit,
) {
    val active = state is ModelState.On || state is ModelState.Downloading
    val detail =
        when (state) {
            ModelState.Off -> stringResource(off)
            is ModelState.Downloading -> stringResource(R.string.mood_model_downloading, state.percent)
            is ModelState.On -> pluralStringResource(on, state.count, state.count)
            ModelState.Failed -> stringResource(failed)
        }
    TasteMeterRow(
        title = stringResource(title),
        value = null,
        shape = shape,
        detail = detail,
        trailing = { Switch(checked = active, onCheckedChange = set) },
        onDpadClick = { set(!active) },
    )
}
