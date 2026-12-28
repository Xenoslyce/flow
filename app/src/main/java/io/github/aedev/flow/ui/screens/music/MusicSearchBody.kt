package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.innertube.models.AlbumItem
import io.github.aedev.flow.innertube.models.ArtistItem
import io.github.aedev.flow.innertube.models.PlaylistItem
import io.github.aedev.flow.innertube.models.SongItem
import io.github.aedev.flow.innertube.models.YTItem
import io.github.aedev.flow.innertube.pages.MoodAndGenres
import io.github.aedev.flow.innertube.pages.SearchSummaryKind
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.components.music.card.TopResultCard
import io.github.aedev.flow.ui.components.music.header.MusicSectionHeader
import io.github.aedev.flow.ui.components.music.item.MusicCollectionRow
import io.github.aedev.flow.ui.components.music.search.SearchFilterChips
import io.github.aedev.flow.ui.components.music.search.SearchSuggestionRow
import io.github.aedev.flow.ui.components.music.search.musicSearchFilters
import io.github.aedev.flow.ui.components.music.search.searchSummaryTitle
import io.github.aedev.flow.ui.components.music.section.MusicMoodsShelf
import io.github.aedev.flow.ui.components.music.sheet.LocalMusicMenus
import io.github.aedev.flow.ui.components.music.sheet.toCollectionActionItem
import io.github.aedev.flow.ui.components.search.searchHistoryItems
import io.github.aedev.flow.ui.components.search.shownHistory
import io.github.aedev.flow.ui.components.search.withoutShownHistory
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowErrorState
import io.github.aedev.flow.ui.components.shared.FlowFeedProgress
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator

private const val RECOMMENDED_SOURCE = "Recommended"

/**
 * What the music search shows under its bar: history, suggestions and moods while typing, then the
 * filters and results. [dismissSearchInput] hides the keyboard once a result opens; [onSuggestionPicked]
 * runs when a suggestion starts a search. Shared by the phone's music search and TV search.
 */
@Composable
internal fun MusicSearchBody(
    viewModel: MusicSearchViewModel,
    onTrackClick: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onChannelClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onMoodClick: (MoodAndGenres.Item) -> Unit,
    onMoodsSeeAll: () -> Unit,
    dismissSearchInput: () -> Unit,
    onSuggestionPicked: () -> Unit,
    sourcesViewModel: MusicSourcesSearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sources by sourcesViewModel.results.collectAsStateWithLifecycle()
    // Fork: each submitted search also asks the device, SoundCloud and Bandcamp; leaving the results clears them.
    LaunchedEffect(uiState.isSearching, uiState.searchId) {
        if (!uiState.isSearching) {
            sourcesViewModel.search("")
        } else {
            sourcesViewModel.search(uiState.submittedQuery.ifBlank { query }, uiState.searchId)
        }
    }
    val history by viewModel.matchingHistory.collectAsStateWithLifecycle()
    var showAllHistory by rememberSaveable { mutableStateOf(false) }
    val moods by viewModel.moods.collectAsStateWithLifecycle()
    val musicMenus = LocalMusicMenus.current

    fun menuActionFor(item: YTItem): (() -> Unit)? =
        when (item) {
            is SongItem -> ({ musicMenus.openSong(convertSongToMusicTrack(item)) })
            is AlbumItem, is PlaylistItem -> ({ item.toCollectionActionItem()?.let(musicMenus::openCollection) })
            else -> null
        }

    fun isDownloaded(item: YTItem): Boolean = (item as? SongItem)?.let { uiState.downloadedTrackIds.contains(it.id) } ?: false

    // A song from search plays alone, as YouTube Music does: the service seeds its radio from it,
    // so Up Next fills with related songs instead of the other results for the same title.
    fun openItem(
        item: YTItem,
        source: String,
    ) {
        dismissSearchInput()
        when (item) {
            is SongItem -> {
                val track = convertSongToMusicTrack(item)
                onTrackClick(track, listOf(track), source)
            }

            is ArtistItem -> {
                if (item.isProfile) onChannelClick(item.id) else onArtistClick(item.id)
            }

            is AlbumItem -> {
                onAlbumClick(item.id)
            }

            is PlaylistItem -> {
                onPlaylistClick(item.id)
            }
        }
    }

    fun playSourceSong(
        track: MusicTrack,
        queue: List<MusicTrack>,
        source: String?,
    ) {
        dismissSearchInput()
        onTrackClick(track, queue, source)
    }

    fun playArtistTracks(
        artist: ArtistItem,
        shuffle: Boolean,
        source: String,
    ) {
        viewModel.getArtistTracks(artist.id) { tracks ->
            val musicTracks = tracks.filterIsInstance<SongItem>().map(::convertSongToMusicTrack)
            if (musicTracks.isNotEmpty()) {
                val queue = if (shuffle) musicTracks.shuffled() else musicTracks
                dismissSearchInput()
                onTrackClick(queue.first(), queue, source)
            }
        }
    }

    if (!uiState.isSearching) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = flowBottomContentPadding()),
        ) {
            searchHistoryItems(
                query = query,
                history = history,
                showAll = showAllHistory,
                onShowAll = { showAllHistory = true },
                onSelect = { item ->
                    viewModel.performSearch(item.query)
                    dismissSearchInput()
                },
                onDeleteHistoryItem = viewModel::deleteHistoryItem,
                onClearHistory = viewModel::clearHistory,
            )
            items(uiState.recommendedItems, key = { it.stableLazyKey("recommended") }) { item ->
                MusicCollectionRow(
                    item = item,
                    onClick = { openItem(item, RECOMMENDED_SOURCE) },
                    onMenuClick = menuActionFor(item),
                    onLongClick = menuActionFor(item),
                    isDownloaded = isDownloaded(item),
                )
            }
            items(uiState.suggestions.withoutShownHistory(history.shownHistory(showAllHistory)) { it }, key = { it }) { suggestion ->
                SearchSuggestionRow(
                    suggestion = suggestion,
                    onClick = {
                        viewModel.performSearch(suggestion)
                        onSuggestionPicked()
                    },
                )
            }
            if (query.isBlank()) {
                item(key = "moods") {
                    MusicMoodsShelf(
                        moods = moods,
                        onMoodClick = { mood ->
                            dismissSearchInput()
                            onMoodClick(mood)
                        },
                        onSeeAll = {
                            dismissSearchInput()
                            onMoodsSeeAll()
                        },
                    )
                }
            }
        }
    } else {
        val filterParams = uiState.searchSummary?.filterParams.orEmpty()
        SearchFilterChips(
            filters = remember(filterParams) { musicSearchFilters(filterParams) },
            activeFilter = uiState.activeFilter,
            onFilterClick = viewModel::applyFilter,
        )

        val shownQuery = uiState.submittedQuery.ifBlank { query }
        val searchSource = stringResource(R.string.search_source_template).format(shownQuery)
        val artistSourceTemplate = stringResource(R.string.artist_source_template)

        val summaries = uiState.searchSummary?.summaries
        val hasResults =
            if (uiState.activeFilter == null) {
                summaries?.any { it.items.isNotEmpty() } == true
            } else {
                uiState.filteredResults.isNotEmpty()
            }

        val error = uiState.error
        val sourcesShown = uiState.activeFilter == null && (sources.shows || (error == null && sources.failed))
        if (uiState.isLoading) {
            FlowLoadingIndicator()
        } else if (!hasResults && !sourcesShown && error != null) {
            FlowErrorState(
                error = error,
                onRetry = {
                    val filter = uiState.activeFilter
                    if (filter == null) viewModel.performSearch(shownQuery) else viewModel.applyFilter(filter)
                },
            )
        } else if (!hasResults && !sourcesShown) {
            // Fork: the AI filter can empty a whole page; read the next one before saying "no results".
            val next = uiState.continuation
            if (next != null) LaunchedEffect(next) { viewModel.loadMore() }
            if (next != null && uiState.isMoreLoading) {
                FlowLoadingIndicator()
            } else {
                FlowEmptyState(
                    title = stringResource(R.string.music_search_no_results, shownQuery),
                    icon = Icons.Rounded.SearchOff,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = flowBottomContentPadding()),
            ) {
                if (uiState.activeFilter == null) {
                    item(key = "files_access") { MusicSearchFilesAccess(onGranted = sourcesViewModel::refreshDevice) }
                    sourcesLeadResults(sources, ::playSourceSong, musicMenus::openSong)
                }
                if (uiState.activeFilter == null && (summaries == null || !hasResults)) {
                    sourcesWebResults(sources, ::playSourceSong, musicMenus::openSong)
                } else if (uiState.activeFilter == null && summaries != null) {
                    summaries.forEachIndexed { index, summary ->
                        item(key = "summary_header_$index") {
                            MusicSectionHeader(title = searchSummaryTitle(summary))
                        }

                        val isTopResult = summary.kind == SearchSummaryKind.TOP_RESULT
                        if (isTopResult) {
                            val topItem = summary.items.first()
                            item(key = "top_result") {
                                TopResultCard(
                                    item = topItem,
                                    onClick = { openItem(topItem, searchSource) },
                                    onShuffleClick = {
                                        if (topItem is ArtistItem) {
                                            playArtistTracks(topItem, shuffle = true, artistSourceTemplate.format(topItem.title))
                                        }
                                    },
                                    onRadioClick = {
                                        if (topItem is ArtistItem) {
                                            playArtistTracks(topItem, shuffle = false, artistSourceTemplate.format(topItem.title))
                                        }
                                    },
                                    onLongClick = menuActionFor(topItem),
                                    onMenuClick = menuActionFor(topItem),
                                )
                            }
                        }

                        items(
                            items = if (isTopResult) summary.items.drop(1) else summary.items,
                            key = { it.stableLazyKey("summary_${summary.kind}_${summary.title}") },
                        ) { item ->
                            MusicCollectionRow(
                                showPlayCount = true,
                                item = item,
                                onClick = { openItem(item, searchSource) },
                                onMenuClick = menuActionFor(item),
                                onLongClick = menuActionFor(item),
                                isDownloaded = isDownloaded(item),
                            )
                        }
                        if (index == 0) sourcesWebResults(sources, ::playSourceSong, musicMenus::openSong)
                    }
                } else {
                    items(uiState.filteredResults, key = { it.stableLazyKey("filtered") }) { item ->
                        MusicCollectionRow(
                            showPlayCount = true,
                            item = item,
                            onClick = { openItem(item, searchSource) },
                            onMenuClick = menuActionFor(item),
                            onLongClick = menuActionFor(item),
                            isDownloaded = isDownloaded(item),
                        )
                    }
                }

                if (uiState.continuation != null) {
                    item(key = "continuation") {
                        // Fork: once per next-page token, so a page that adds nothing new still asks for the one after.
                        LaunchedEffect(uiState.continuation) {
                            viewModel.loadMore()
                        }
                        if (uiState.isMoreLoading) {
                            FlowFeedProgress()
                        }
                    }
                }
            }
        }
    }
}
