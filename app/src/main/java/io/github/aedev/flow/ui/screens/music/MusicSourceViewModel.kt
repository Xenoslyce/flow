package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSearchState
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.localmedia.localSearchStates
import io.github.aedev.flow.ui.components.search.SUGGESTION_DEBOUNCE_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val SHARING_TIMEOUT_MS = 5_000L

/**
 * Which catalog the Music tab plays from. YouTube and On this device are stored, so the choice
 * survives a restart; Web (SoundCloud and Bandcamp) holds for this visit and reopens as the last
 * stored one.
 */
enum class MusicSource { YOUTUBE, ON_DEVICE, WEB }

/**
 * The device library the Music tab shows when its source is On this device, grouped once off the
 * main thread so composition never regroups thousands of songs.
 */
data class OnDeviceMusic(
    val library: LocalMusicLibrary = LocalMusicLibrary.Empty,
    val failed: Boolean = false,
) {
    val songs: List<LocalSong> get() = library.songs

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
        private val webPicked = MutableStateFlow(false)

        val source: StateFlow<MusicSource> =
            combine(preferences.musicSource, webPicked) { stored, web -> if (web) MusicSource.WEB else stored }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), MusicSource.YOUTUBE)

        val onDevice: StateFlow<OnDeviceMusic?> =
            combine(localRepository.library, localPreferences.settings) { library, settings ->
                OnDeviceMusic(
                    LocalMusicLibrary.fromItems(library.music.filter { it.hiddenReason(settings) == null }, settings.pinnedArtistNames),
                    failed = library.failed,
                )
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), null)

        private val searchQuery = MutableStateFlow("")

        /** What the viewer typed in the On this device search field. */
        val query: StateFlow<String> = searchQuery

        /** The same search path as the Library tab: settled, cancelled per keystroke, off the main thread. */
        val searchState: StateFlow<LocalSearchState> =
            localSearchStates(
                libraries = onDevice.filterNotNull().map { it.library },
                queries = searchQuery,
                debounceMs = SUGGESTION_DEBOUNCE_MS,
            ).flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), LocalSearchState())

        fun setQuery(query: String) {
            searchQuery.value = query
        }

        fun selectSource(next: MusicSource) {
            webPicked.value = next == MusicSource.WEB
            if (next == MusicSource.WEB) return
            viewModelScope.launch {
                preferences.setMusicSource(next)
                if (next == MusicSource.ON_DEVICE) localRepository.refresh()
            }
        }
    }
