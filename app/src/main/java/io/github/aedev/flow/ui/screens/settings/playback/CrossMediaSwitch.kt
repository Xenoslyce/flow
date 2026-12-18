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
import io.github.aedev.flow.data.music.video.ForkCrossMedia
import io.github.aedev.flow.ui.components.settings.SettingEntry
import io.github.aedev.flow.ui.components.settings.isNew
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CrossMediaViewModel
    @Inject
    constructor(
        private val crossMedia: ForkCrossMedia,
    ) : ViewModel() {
        val musicToVideo: StateFlow<Boolean> = crossMedia.musicToVideo

        fun setMusicToVideo(value: Boolean) {
            viewModelScope.launch(Dispatchers.IO) { crossMedia.setMusicToVideo(value) }
        }
    }

/** Fork-only switch for manual music-to-video performances; off by default (ULTRA-060). */
@Composable
internal fun CrossMediaSwitch(
    entry: SettingEntry,
    shape: Shape,
) {
    val viewModel = hiltViewModel<CrossMediaViewModel>()
    val enabled by viewModel.musicToVideo.collectAsStateWithLifecycle()
    FlowSwitchRow(
        title = stringResource(entry.title),
        supportingText = entry.summary?.let { stringResource(it) },
        checked = enabled,
        onCheckedChange = viewModel::setMusicToVideo,
        shape = shape,
        titleBadge = entry.isNew(),
    )
}
