package io.github.aedev.flow.ui.screens.settings.taste

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.player.dj.FlowDjSettings
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Fork (Milestone 2): the Flow DJ's switch. */
@HiltViewModel
class FlowDjViewModel
    @Inject
    constructor(
        private val settings: FlowDjSettings,
    ) : ViewModel() {
        val on = settings.enabled

        fun set(on: Boolean) {
            viewModelScope.launch { settings.setEnabled(on) }
        }
    }

/** Whether the Flow DJ talks between radio songs. */
internal fun SettingsListScope.flowDj() {
    group(key = "taste.music.dj") {
        row("taste.music.dj.row") { shape -> FlowDjRow(shape) }
    }
}

@Composable
private fun FlowDjRow(shape: Shape) {
    val model: FlowDjViewModel = hiltViewModel()
    val on by model.on.collectAsState()
    TasteMeterRow(
        title = stringResource(R.string.dj_title),
        value = null,
        shape = shape,
        detail = stringResource(R.string.dj_detail),
        trailing = { Switch(checked = on, onCheckedChange = model::set) },
        onDpadClick = { model.set(!on) },
    )
}
