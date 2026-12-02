package io.github.aedev.flow.ui.screens.settings.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.recommendation.musictitles.ForkMusicTitleSeeding
import io.github.aedev.flow.ui.components.settings.SettingEntry
import io.github.aedev.flow.ui.components.settings.isNew
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MusicTitleSeedingViewModel
    @Inject
    constructor(
        private val seeding: ForkMusicTitleSeeding,
    ) : ViewModel() {
        val enabled: StateFlow<Boolean> = seeding.enabled

        fun setEnabled(value: Boolean) {
            viewModelScope.launch(Dispatchers.IO) { seeding.setEnabled(value) }
        }
    }

/** Fork-only switch for seeding recommendations from song titles. */
@Composable
internal fun MusicTitleSeedingSwitch(
    entry: SettingEntry,
    shape: Shape,
) {
    val viewModel = hiltViewModel<MusicTitleSeedingViewModel>()
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    FlowSwitchRow(
        title = stringResource(entry.title),
        supportingText = entry.summary?.let { stringResource(it) },
        checked = enabled,
        onCheckedChange = viewModel::setEnabled,
        shape = shape,
        titleBadge = entry.isNew(),
    )
}
