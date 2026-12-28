package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.DeviceMusic
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.localSearchStates
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.toMusicTrack
import io.github.aedev.flow.data.recommendation.meaning.MeaningMemory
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
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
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
    /** Fork (Milestone 2): songs you've played whose lyrics are about the search, from the meaning model. */
    val aboutIt: List<MusicTrack> = emptyList(),
) {
    /** True while anything beside YouTube has a song to show or is still looking. */
    val shows: Boolean
        get() =
            device.isNotEmpty() ||
                aboutIt.isNotEmpty() ||
                listOf(soundCloud, bandcamp).any { it == WebSourceResult.Loading || it.songs.isNotEmpty() }

    /** True when a web source could not be reached; shown in place of "no results" when YouTube has none. */
    val failed: Boolean
        get() = soundCloud == WebSourceResult.Failed || bandcamp == WebSourceResult.Failed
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
        private val deviceMusic: DeviceMusic,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
        private val meanings: MeaningMemory,
    ) : ViewModel() {
        private val submitted = MutableStateFlow("")

        private val library: Flow<LocalMusicLibrary> = deviceMusic.searchable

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

        // Fork: a settled answer is kept, so coming back from an album or artist doesn't search again; a new
        // submit (Retry, the same text again) asks again only when a source failed.
        private val asked = MutableStateFlow(0)
        private var settled: MusicSourcesResults? = null

        private val web: Flow<MusicSourcesResults> =
            combine(submitted.map { it.trim() }, asked) { query, id -> query to id }
                .distinctUntilChanged()
                .transformLatest { (query, _) ->
                    if (query.isEmpty()) {
                        emit(MusicSourcesResults())
                        return@transformLatest
                    }
                    settled
                        ?.takeIf { it.query == query && it.soundCloud != WebSourceResult.Failed && it.bandcamp != WebSourceResult.Failed }
                        ?.let {
                            emit(it)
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
                        }.onEach { if (it.soundCloud != WebSourceResult.Loading && it.bandcamp != WebSourceResult.Loading) settled = it },
                    )
                }

        private val aboutIt: Flow<Pair<String, List<MusicTrack>>> =
            submitted
                .map { it.trim() }
                .distinctUntilChanged()
                .mapLatest { query -> query to if (ExternalMusicIds.linkKind(query) != null) emptyList() else meanings.search(query) }
                .onStart { emit("" to emptyList()) }

        val results: StateFlow<MusicSourcesResults> =
            combine(web, deviceSongs, aboutIt) { web, (deviceQuery, songs), (meaningQuery, about) ->
                val withDevice = if (deviceQuery == web.query && web.query.isNotEmpty()) web.copy(device = songs) else web
                if (meaningQuery == web.query && web.query.isNotEmpty()) withDevice.copy(aboutIt = about) else withDevice
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), MusicSourcesResults())

        /** Fork (Dec 27): reads the device's files again, after search was given access to them. */
        fun refreshDevice() = deviceMusic.refresh()

        /** Searches the other sources for [query]; an empty one clears them. */
        fun search(
            query: String,
            searchId: Int = 0,
        ) {
            submitted.value = query
            asked.value = searchId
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
