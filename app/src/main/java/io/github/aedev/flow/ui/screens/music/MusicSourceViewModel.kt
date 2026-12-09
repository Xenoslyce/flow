package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.hiddenReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val SHARING_TIMEOUT_MS = 5_000L

/** Which catalog the Music tab plays from; stored, so the choice survives a restart. */
enum class MusicSource { YOUTUBE, ON_DEVICE }

/** The device library the Music tab shows when its source is On this device. */
data class OnDeviceMusic(
    val songs: List<LocalSong> = emptyList(),
) {
    val isEmpty: Boolean get() = songs.isEmpty()
}

/**
 * The Music tab's source switch and the device library behind it. The device is read only while
 * the On this device view is showing, so YouTube browsing never pays for the folder scan.
 */
@HiltViewModel
class MusicSourceViewModel
    @Inject
    constructor(
        private val preferences: PlayerPreferences,
        private val localPreferences: LocalMediaPreferences,
        private val localRepository: LocalMediaRepository,
    ) : ViewModel() {
        val source: StateFlow<MusicSource> =
            preferences.musicSource
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), MusicSource.YOUTUBE)

        private val deviceMusic: StateFlow<List<LocalSong>?> =
            combine(localRepository.library, localPreferences.settings) { library, settings ->
                LocalMusicLibrary.fromItems(library.music.filter { it.hiddenReason(settings) == null }).songs
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), null)

        val onDevice: StateFlow<OnDeviceMusic?> =
            deviceMusic
                .map { songs -> songs?.let { OnDeviceMusic(songs = it) } }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), null)

        fun selectSource(next: MusicSource) {
            viewModelScope.launch {
                preferences.setMusicSource(next)
                if (next == MusicSource.ON_DEVICE) localRepository.refresh()
            }
        }
    }
