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
import io.github.aedev.flow.data.recognition.RecognitionSettings
import io.github.aedev.flow.ui.components.settings.SettingEntry
import io.github.aedev.flow.ui.components.settings.isNew
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OdesliLinksViewModel
    @Inject
    constructor(
        private val recognitionSettings: RecognitionSettings,
    ) : ViewModel() {
        val enabled: StateFlow<Boolean> = recognitionSettings.odesliLinks

        fun setEnabled(value: Boolean) {
            viewModelScope.launch(Dispatchers.IO) { recognitionSettings.setLinksEnabled(value) }
        }
    }

/** Fork-only switch for enriching recognised songs with links to other services. */
@Composable
internal fun OdesliLinksSwitch(
    entry: SettingEntry,
    shape: Shape,
) {
    val viewModel = hiltViewModel<OdesliLinksViewModel>()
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
