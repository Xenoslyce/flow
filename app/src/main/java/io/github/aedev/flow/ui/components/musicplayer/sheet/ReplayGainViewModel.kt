package io.github.aedev.flow.ui.components.musicplayer.sheet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.audio.ReplayGainStore
import io.github.aedev.flow.player.audio.ReplayGainMode
import io.github.aedev.flow.player.audio.ReplayGainSettings
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** ReplayGain for files on this device, as the music player's audio settings show it. */
@HiltViewModel
class ReplayGainViewModel
    @Inject
    constructor(
        private val store: ReplayGainStore,
    ) : ViewModel() {
        val settings: StateFlow<ReplayGainSettings> = store.settings

        fun setMode(mode: ReplayGainMode) {
            viewModelScope.launch { store.setMode(mode) }
        }

        fun setPreampDb(db: Float) {
            viewModelScope.launch { store.setPreampDb(db) }
        }

        fun setUntaggedDb(db: Float) {
            viewModelScope.launch { store.setUntaggedDb(db) }
        }
    }
