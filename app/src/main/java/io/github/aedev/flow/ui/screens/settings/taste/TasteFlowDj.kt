package io.github.aedev.flow.ui.screens.settings.taste

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.player.dj.DjVoice
import io.github.aedev.flow.player.dj.FlowDjSettings
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Fork (Milestone 2): the Flow DJ's switch and voice, here and in Up next. */
@HiltViewModel
class FlowDjViewModel
    @Inject
    constructor(
        private val settings: FlowDjSettings,
    ) : ViewModel() {
        val on = settings.enabled
        val voice = settings.voice
        val voices = settings.phonon.state

        /** Whether this phone can make Micah's and Trevor's voices at all. */
        val phononHere: Boolean get() = settings.phonon.supported

        fun set(on: Boolean) {
            viewModelScope.launch { settings.setEnabled(on) }
        }

        fun pick(voice: DjVoice) {
            viewModelScope.launch { settings.setVoice(voice) }
        }
    }

/** Whether the Flow DJ talks between radio songs, and in whose voice. */
internal fun SettingsListScope.flowDj() {
    group(key = "taste.music.dj") {
        row("taste.music.dj.row") { shape -> FlowDjRow(shape) }
        row("taste.music.dj.voice") { shape -> FlowDjVoiceRow(shape) }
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

@Composable
private fun FlowDjVoiceRow(shape: Shape) {
    val model: FlowDjViewModel = hiltViewModel()
    val voice by model.voice.collectAsState()
    val state by model.voices.collectAsState()
    var open by remember { mutableStateOf(false) }
    val detail = voiceDetail(voice, model.phononHere, state)
    TasteMeterRow(
        title = stringResource(R.string.dj_voice_title),
        value = (state as? ModelState.Downloading)?.takeIf { voice.phonon }?.let { it.percent / 100f },
        shape = shape,
        detail = detail,
        trailing = {
            Box {
                TextButton(onClick = { open = true }) { Text(voiceName(voice)) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DjVoice.entries.forEach { choice ->
                        DropdownMenuItem(
                            text = { Text(voiceName(choice)) },
                            onClick = {
                                open = false
                                if (choice != voice) model.pick(choice)
                            },
                        )
                    }
                }
            }
        },
        onDpadClick = { open = true },
    )
}

@Composable
private fun voiceDetail(
    voice: DjVoice,
    here: Boolean,
    state: ModelState,
): String =
    when {
        !voice.phonon -> stringResource(R.string.dj_voice_phone_detail)
        !here -> stringResource(R.string.dj_voice_unsupported)
        state is ModelState.On -> stringResource(R.string.dj_voice_ready)
        state == ModelState.Failed -> stringResource(R.string.dj_voice_failed)
        else -> stringResource(R.string.dj_voice_downloading, (state as? ModelState.Downloading)?.percent ?: 0)
    }

@Composable
internal fun voiceName(voice: DjVoice): String =
    stringResource(
        when (voice) {
            DjVoice.PHONE -> R.string.dj_voice_phone
            DjVoice.MICAH -> R.string.dj_voice_micah
            DjVoice.TREVOR -> R.string.dj_voice_trevor
        },
    )
