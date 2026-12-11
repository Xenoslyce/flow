package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.toMusicTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

private const val SHARING_TIMEOUT_MS = 5_000L
private const val DEVICE_SHELF = 24

/**
 * The Music page's shelves from every source beside YouTube: the songs newest on this device,
 * SoundCloud's New & hot chart and Bandcamp's best sellers. The device shelf follows the library
 * as it changes; each web shelf is read once, the first time it scrolls into view, and again on a
 * pull to refresh. A web shelf that cannot be read stays empty, so the page simply skips it.
 */
@HiltViewModel
class MusicSourceShelvesViewModel
    @Inject
    constructor(
        localRepository: LocalMediaRepository,
        localPreferences: LocalMediaPreferences,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
    ) : ViewModel() {
        /** The newest songs on the device, hidden folders and files left out. */
        val deviceSongs: StateFlow<List<MusicTrack>> =
            combine(localRepository.library, localPreferences.settings) { library, settings ->
                library.music
                    .filter { !it.isVideo && it.hiddenReason(settings) == null }
                    .sortedByDescending { it.dateAddedMs }
                    .take(DEVICE_SHELF)
                    .map { it.toMusicTrack() }
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), emptyList())

        private val soundCloudSongs = MutableStateFlow<List<MusicTrack>>(emptyList())
        private val bandcampSongs = MutableStateFlow<List<MusicTrack>>(emptyList())
        private var soundCloudJob: Job? = null
        private var bandcampJob: Job? = null

        /** SoundCloud's New & hot, or its Top 50 when New & hot gives nothing. */
        val soundCloudCharts: StateFlow<List<MusicTrack>> = soundCloudSongs.asStateFlow()

        /** Bandcamp's best-selling releases, each as its featured track. */
        val bandcampTop: StateFlow<List<MusicTrack>> = bandcampSongs.asStateFlow()

        fun loadSoundCloud() {
            if (soundCloudSongs.value.isNotEmpty() || soundCloudJob?.isActive == true) return
            soundCloudJob =
                viewModelScope.launch {
                    soundCloudSongs.value =
                        read {
                            soundCloud.charts(SoundCloudClient.CHART_TRENDING).ifEmpty { soundCloud.charts(SoundCloudClient.CHART_TOP) }
                        }
                }
        }

        fun loadBandcamp() {
            if (bandcampSongs.value.isNotEmpty() || bandcampJob?.isActive == true) return
            bandcampJob = viewModelScope.launch { bandcampSongs.value = read { bandcamp.discover(BandcampClient.DISCOVER_TOP) } }
        }

        /** Reads again the web shelves already showing, keeping what they show until the new answer lands. */
        fun refresh() {
            if (soundCloudSongs.value.isNotEmpty()) {
                soundCloudJob?.cancel()
                soundCloudJob = viewModelScope.launch { keepIfAny(soundCloudSongs) { soundCloud.charts(SoundCloudClient.CHART_TRENDING) } }
            }
            if (bandcampSongs.value.isNotEmpty()) {
                bandcampJob?.cancel()
                bandcampJob = viewModelScope.launch { keepIfAny(bandcampSongs) { bandcamp.discover(BandcampClient.DISCOVER_TOP) } }
            }
        }

        private suspend fun keepIfAny(
            shelf: MutableStateFlow<List<MusicTrack>>,
            songs: suspend () -> List<SourceSong>,
        ) {
            val read = read(songs)
            if (read.isNotEmpty()) shelf.value = read
        }

        private suspend fun read(songs: suspend () -> List<SourceSong>): List<MusicTrack> =
            try {
                songs().map(SourceSong::toMusicTrack).distinctBy { it.videoId }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
    }
