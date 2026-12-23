package io.github.aedev.flow.ui.screens.library

import androidx.compose.runtime.Immutable
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalMusicSearchResults
import io.github.aedev.flow.data.localmedia.LocalSearchPhase
import io.github.aedev.flow.data.localmedia.searchLocalMusic
import io.github.aedev.flow.ui.components.shared.MediaKind
import io.github.aedev.flow.utils.searchWords
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest

/**
 * What a music search looks through for the chosen source (ULTRA-020): the device library, which
 * the grouped search ranks, and the Flow downloads the list shows, in its own order and filters.
 */
internal class LocalSearchCorpus(
    val source: LocalMusicSource,
    val library: LocalMusicLibrary,
    val downloads: List<LocalMusicEntry>,
) {
    /** The same corpus: the device library is the same object and the downloads the same rows. */
    fun sameAs(other: LocalSearchCorpus): Boolean = source == other.source && library === other.library && downloads == other.downloads

    /** Every source the chosen one lists, searched for [query]. */
    fun search(query: String): LocalSourceResults =
        LocalSourceResults(
            source = source,
            device = if (source == LocalMusicSource.DOWNLOADS) LocalMusicSearchResults.none(query) else searchLocalMusic(library, query),
            downloads = if (source == LocalMusicSource.DEVICE) emptyList() else matchingDownloads(downloads, query),
        )
}

/** One finished search for one source: the device's grouped results and the downloads matched. */
@Immutable
data class LocalSourceResults(
    val source: LocalMusicSource,
    /** The device library's grouped matches; none when the source lists no device songs. */
    val device: LocalMusicSearchResults,
    /** The Flow downloads matched, in the list's own order, each keyed by its original video id. */
    val downloads: List<LocalMusicEntry>,
) {
    val isEmpty: Boolean get() = device.isEmpty && downloads.isEmpty()
}

/** The latest finished music search: the query it answered and its results; null results while none has finished. */
@Immutable
data class LocalSourceSearch(
    val query: String = "",
    val results: LocalSourceResults? = null,
) {
    /**
     * The state to show while the viewer has [typed] a query on [source]. Results for an older
     * query stay up while a newer one runs, so typing never flashes a spinner over rows already
     * showing; results for another source never do, so a source switch shows only its own rows.
     * A failed device read is an error wherever device songs are listed and nothing else matched.
     */
    fun phase(
        typed: String,
        source: LocalMusicSource,
        libraryFailed: Boolean,
    ): LocalSearchPhase {
        val shown = results
        val deviceFailed = libraryFailed && source != LocalMusicSource.DOWNLOADS
        return when {
            typed.isBlank() -> LocalSearchPhase.IDLE
            deviceFailed && source == LocalMusicSource.DEVICE -> LocalSearchPhase.ERROR
            shown == null || shown.source != source -> LocalSearchPhase.LOADING
            query != typed.trim() && shown.isEmpty -> LocalSearchPhase.LOADING
            shown.isEmpty -> if (deviceFailed) LocalSearchPhase.ERROR else LocalSearchPhase.EMPTY
            else -> LocalSearchPhase.POPULATED
        }
    }
}

/** The downloads whose text holds every word of [query], as the list's own filter matches them. */
internal fun matchingDownloads(
    downloads: List<LocalMusicEntry>,
    query: String,
): List<LocalMusicEntry> {
    val words = query.searchWords()
    if (words.isEmpty()) return emptyList()
    return downloads.filter { entry -> words.all { it in entry.searchText } }
}

/** What the search looks through for this state: its source, device library and download rows. */
internal fun LocalMediaUiState.searchCorpus(): LocalSearchCorpus {
    val music = selection.kind == MediaKind.Music
    val listsDownloads = music && selection.musicSource != LocalMusicSource.DEVICE
    return LocalSearchCorpus(
        source = selection.musicSource,
        library = musicLibrary,
        downloads = if (listsDownloads) musicEntries.filter(LocalMusicEntry::isDownload) else emptyList(),
    )
}

/**
 * The music search for the chosen source. The query settles for [debounceMs] (a cleared query
 * settles at once) and repeats are dropped; a new query, or a corpus with another source, device
 * library or download rows, cancels the search still running and searches again, so a source
 * switch mid-query answers for the new source. Collect it with `flowOn(Dispatchers.Default)`.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal fun localSourceSearches(
    corpora: Flow<LocalSearchCorpus>,
    queries: Flow<String>,
    debounceMs: Long,
): Flow<LocalSourceSearch> {
    val settled =
        queries
            .map(String::trim)
            .distinctUntilChanged()
            .debounce { query -> if (query.isEmpty()) 0L else debounceMs }
    return combine(corpora.distinctUntilChanged { old, new -> old.sameAs(new) }, settled, ::Pair)
        .mapLatest { (corpus, query) ->
            if (query.isEmpty()) LocalSourceSearch() else LocalSourceSearch(query, corpus.search(query))
        }
}
