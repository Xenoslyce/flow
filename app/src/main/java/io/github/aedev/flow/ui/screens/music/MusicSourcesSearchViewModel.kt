package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.localmedia.localSearchStates
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.toMusicTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

private const val SHARING_TIMEOUT_MS = 5_000L
private const val DEVICE_RESULTS = 20

/** One web source's answer to the current search. */
sealed interface WebSourceResult {
    data object Idle : WebSourceResult

    data object Loading : WebSourceResult

    data object Failed : WebSourceResult

    data class Songs(
        val songs: List<MusicTrack>,
    ) : WebSourceResult
}

/** The songs a web source found; none while it is idle, searching or unreachable. */
val WebSourceResult.songs: List<MusicTrack> get() = (this as? WebSourceResult.Songs)?.songs.orEmpty()

/**
 * What the music search shows beside YouTube's answer: the device's matching songs, and SoundCloud
 * and Bandcamp side by side, each settling on its own. [isLink] marks a pasted SoundCloud or
 * Bandcamp page, whose one song leads the results.
 */
data class MusicSourcesResults(
    val query: String = "",
    val device: List<MusicTrack> = emptyList(),
    val soundCloud: WebSourceResult = WebSourceResult.Idle,
    val bandcamp: WebSourceResult = WebSourceResult.Idle,
    val isLink: Boolean = false,
) {
    /** True while anything beside YouTube has a song to show or is still looking. */
    val shows: Boolean
        get() =
            device.isNotEmpty() ||
                listOf(soundCloud, bandcamp).any { it == WebSourceResult.Loading || it.songs.isNotEmpty() }
}

/**
 * The music search's other sources: each submitted search also asks the device library (the
 * Library tab's own search), SoundCloud and Bandcamp, cancelling the last one. A pasted page link
 * resolves to that one song instead, on its own source only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MusicSourcesSearchViewModel
    @Inject
    constructor(
        localRepository: LocalMediaRepository,
        localPreferences: LocalMediaPreferences,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
    ) : ViewModel() {
        private val submitted = MutableStateFlow("")

        private val library: Flow<LocalMusicLibrary> =
            combine(localRepository.library, localPreferences.settings) { library, settings ->
                LocalMusicLibrary.fromItems(library.music.filter { it.hiddenReason(settings) == null }, settings.pinnedArtistNames)
            }

        private val deviceSongs: Flow<Pair<String, List<MusicTrack>>> =
            localSearchStates(library, submitted.map { if (ExternalMusicIds.linkKind(it.trim()) != null) "" else it }, debounceMs = 0L)
                .map { state ->
                    state.query to
                        state.results
                            ?.songs
                            .orEmpty()
                            .take(DEVICE_RESULTS)
                            .map(LocalSong::track)
                }.flowOn(Dispatchers.Default)
                // A library that is never read (no permission yet) must not hold back the web results.
                .onStart { emit("" to emptyList()) }

        private val web: Flow<MusicSourcesResults> =
            submitted
                .map { it.trim() }
                .distinctUntilChanged()
                .transformLatest { query ->
                    if (query.isEmpty()) {
                        emit(MusicSourcesResults())
                        return@transformLatest
                    }
                    val link = ExternalMusicIds.linkKind(query)
                    val sc = answer(query, link, MusicSourceKind.SOUNDCLOUD, { soundCloud.search(it) }, { soundCloud.resolve(it) })
                    val bc = answer(query, link, MusicSourceKind.BANDCAMP, { bandcamp.search(it) }, { bandcamp.resolve(it) })
                    emitAll(
                        combine(sc, bc) { first, second ->
                            MusicSourcesResults(
                                query,
                                soundCloud = first,
                                bandcamp = second,
                                isLink =
                                    link != null,
                            )
                        },
                    )
                }

        val results: StateFlow<MusicSourcesResults> =
            combine(web, deviceSongs) { web, (deviceQuery, songs) ->
                if (deviceQuery == web.query && web.query.isNotEmpty()) web.copy(device = songs) else web
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), MusicSourcesResults())

        /** Searches the other sources for [query]; an empty one clears them. */
        fun search(query: String) {
            submitted.value = query
        }

        private fun answer(
            query: String,
            link: MusicSourceKind?,
            kind: MusicSourceKind,
            search: suspend (String) -> List<SourceSong>,
            resolve: suspend (String) -> SourceSong?,
        ): Flow<WebSourceResult> {
            if (link != null && link != kind) return flowOf(WebSourceResult.Idle)
            return flow {
                emit(WebSourceResult.Loading)
                val songs =
                    try {
                        if (link == kind) listOfNotNull(resolve(query)) else search(query)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                emit(
                    songs?.let { found -> WebSourceResult.Songs(found.map(SourceSong::toMusicTrack).distinctBy { it.videoId }) }
                        ?: WebSourceResult.Failed,
                )
            }
        }
    }
