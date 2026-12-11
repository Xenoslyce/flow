package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.toMusicTrack
import io.github.aedev.flow.ui.components.search.SUGGESTION_DEBOUNCE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

private const val SHARING_TIMEOUT_MS = 5_000L

/** One source's answer to the current search. */
sealed interface WebSourceResult {
    data object Idle : WebSourceResult

    data object Loading : WebSourceResult

    data object Failed : WebSourceResult

    data class Songs(
        val songs: List<MusicTrack>,
    ) : WebSourceResult
}

/** What the Web pane shows: SoundCloud and Bandcamp side by side, each settling on its own. */
data class WebMusicResults(
    val query: String = "",
    val soundCloud: WebSourceResult = WebSourceResult.Idle,
    val bandcamp: WebSourceResult = WebSourceResult.Idle,
)

/**
 * Searches SoundCloud and Bandcamp at once, settled like every other search field, and cancelled
 * per keystroke. A pasted page link resolves to that one song instead, on its own source only.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class WebMusicViewModel
    @Inject
    constructor(
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
    ) : ViewModel() {
        private val typed = MutableStateFlow("")

        val query: StateFlow<String> = typed

        val results: StateFlow<WebMusicResults> =
            typed
                .map { it.trim() }
                .debounce(SUGGESTION_DEBOUNCE_MS)
                .distinctUntilChanged()
                .transformLatest { query ->
                    if (query.isEmpty()) {
                        emit(WebMusicResults())
                        return@transformLatest
                    }
                    val link = ExternalMusicIds.linkKind(query)
                    val sc = answer(query, link, MusicSourceKind.SOUNDCLOUD, { soundCloud.search(it) }, { soundCloud.resolve(it) })
                    val bc = answer(query, link, MusicSourceKind.BANDCAMP, { bandcamp.search(it) }, { bandcamp.resolve(it) })
                    emitAll(combine(sc, bc) { first, second -> WebMusicResults(query, first, second) })
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), WebMusicResults())

        fun setQuery(query: String) {
            typed.value = query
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
