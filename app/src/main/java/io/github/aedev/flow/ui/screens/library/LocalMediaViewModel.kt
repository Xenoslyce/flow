package io.github.aedev.flow.ui.screens.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalArtist
import io.github.aedev.flow.data.localmedia.LocalGenre
import io.github.aedev.flow.data.localmedia.LocalLibrary
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.OffYouTubeLikes
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.ui.components.search.SUGGESTION_DEBOUNCE_MS
import io.github.aedev.flow.ui.components.shared.MediaKind
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

private const val SHARING_TIMEOUT_MS = 5_000L

// Minute precision is all the watch states need, and it lets an unchanged rebuild compare equal so
// stateIn drops it instead of recomposing the grid.
private fun stateClockMs(): Long = Instant.now().truncatedTo(ChronoUnit.MINUTES).toEpochMilli()

/** Whether a music tab lists songs, folders or one of the library's entities. */
enum class LocalView { ALL, FOLDERS, ARTISTS, ALBUMS, GENRES }

/** What the viewer has chosen to look at, as opposed to what the device holds. */
data class LocalMediaSelection(
    val kind: MediaKind = MediaKind.Videos,
    val view: LocalView = LocalView.ALL,
    val openFolderId: String? = null,
    val filters: LocalFilters = LocalFilters(),
    /** Music only: the device's files, Flow's downloads, or both. */
    val musicSource: LocalMusicSource = LocalMusicSource.DEVICE,
    val openArtistKey: String? = null,
    val openAlbumKey: String? = null,
    val openGenreKey: String? = null,
)

/** This selection as the built state needs it: a music query is searched on its own, so it is left out. */
internal fun LocalMediaSelection.withoutMusicQuery(): LocalMediaSelection =
    if (kind == MediaKind.Music && filters.query.isNotEmpty()) copy(filters = filters.copy(query = "")) else this

/**
 * This state with the music query the viewer typed, which [LocalMediaViewModel.uiState] leaves out.
 * A search covers every folder, so the folder list steps aside while one is typed.
 */
internal fun LocalMediaUiState.withMusicQuery(chosen: LocalMediaSelection): LocalMediaUiState {
    val query = chosen.filters.query
    if (selection.kind != MediaKind.Music || chosen.kind != MediaKind.Music || selection.filters.query == query) return this
    return copy(selection = selection.copy(filters = selection.filters.copy(query = query)), listsFolders = listsFolders && query.isBlank())
}

data class LocalMediaUiState(
    val isLoading: Boolean = true,
    val failed: Boolean = false,
    val selection: LocalMediaSelection = LocalMediaSelection(),
    val settings: LocalMediaSettings = LocalMediaSettings(),
    /** The files the current tab shows after search, filters and sort, or the open folder's. */
    val items: List<LocalMediaItem> = emptyList(),
    /** The music tab's rows, already merged and filtered for the chosen source. */
    val musicEntries: List<LocalMusicEntry> = emptyList(),
    /** Every Flow download as a row, unfiltered, for a search on Downloads or Mixed; empty elsewhere. */
    val searchDownloads: List<LocalMusicEntry> = emptyList(),
    /** The liked songs' ids, for a row the filtered list doesn't hold (a search hit, an album page). */
    val likedIds: Set<String> = emptySet(),
    val totalCount: Int = 0,
    val folders: List<LocalFolder> = emptyList(),
    val openFolder: LocalFolder? = null,
    /** Folder rows instead of files: the Folders view with no folder open and nothing searched. */
    val listsFolders: Boolean = false,
    val continueWatching: List<LocalMediaItem> = emptyList(),
    val hiddenCount: Int = 0,
    /** Device songs grouped by artist, album, genre and folder; empty on the video tab. */
    val musicLibrary: LocalMusicLibrary = LocalMusicLibrary.Empty,
    val openArtist: LocalArtist? = null,
    val openAlbum: LocalAlbum? = null,
    val openGenre: LocalGenre? = null,
    val playback: LocalPlayback = LocalPlayback(),
    val nowMs: Long = 0L,
)

@HiltViewModel
class LocalMediaViewModel
    @Inject
    constructor(
        private val repository: LocalMediaRepository,
        private val preferences: LocalMediaPreferences,
        private val downloads: DownloadManager,
        private val likedVideos: LikedVideosRepository,
        private val playlists: PlaylistRepository,
        viewHistory: ViewHistory,
        private val brain: MusicBrainEngine,
        private val stations: StationEngine,
        private val offYouTubeLikes: OffYouTubeLikes,
    ) : ViewModel() {
        private val selection = MutableStateFlow(LocalMediaSelection())

        private val playback =
            viewHistory
                .getLocalHistoryFlow()
                .map { entries ->
                    LocalPlayback(
                        fraction = entries.filter { it.duration > 0 }.associate { it.videoId to (it.position.toFloat() / it.duration) },
                        lastPlayedMs = entries.associate { it.videoId to it.timestamp },
                    )
                }.distinctUntilChanged()

        private val sources =
            combine(
                repository.library,
                downloads.downloadedTracks,
                likedVideos.getAllLikedVideos().map { likes -> likes.mapTo(HashSet()) { it.videoId } }.distinctUntilChanged(),
            ) { library, tracks, liked -> Triple(library, tracks, liked) }

        private val musicLibraries = MusicLibraryMemo()

        /** The selection the state is built from: a music query is searched apart, so typing doesn't rebuild it. */
        private val builtSelection = selection.map(LocalMediaSelection::withoutMusicQuery).distinctUntilChanged()

        val uiState: StateFlow<LocalMediaUiState> =
            combine(sources, preferences.settings, playback, builtSelection) { (library, tracks, liked), settings, played, chosen ->
                buildState(library, settings, played, chosen, stateClockMs(), tracks, liked) { music ->
                    musicLibraries.of(library, tracks, settings) { LocalMusicLibrary.fromItems(music, settings.pinnedArtistNames) }
                }
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), LocalMediaUiState())

        /**
         * Flow downloads the index found no artist in, for the banner that offers the repair page;
         * 0 while it is dismissed for at least that many (OMEGA 9.14).
         */
        val untaggedDownloads: StateFlow<Int> =
            combine(sources, preferences.repairBannerDismissedAt) { (library, tracks, _), dismissed ->
                untaggedDownloadCount(library.music, tracks).takeIf { it > dismissed } ?: 0
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), 0)

        /** Hides the banner until more untagged downloads turn up than it showed. */
        fun dismissRepairBanner() {
            val count = untaggedDownloads.value
            if (count > 0) viewModelScope.launch { preferences.dismissRepairBanner(count) }
        }

        /**
         * The music search over the chosen source's songs (ULTRA-020): settled, cancelled per
         * keystroke or source switch and matched off the main thread.
         */
        val searchState: StateFlow<LocalSourceSearch> =
            localSourceSearches(
                corpora = uiState.map { it.searchCorpus() },
                queries = selection.map { if (it.kind == MediaKind.Music) it.filters.query else "" },
                debounceMs = SUGGESTION_DEBOUNCE_MS,
            ).flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), LocalSourceSearch())

        /**
         * What the viewer has chosen, as typed. The music query is left out of [uiState], which the
         * grouped search answers instead, so typing never rebuilds the whole state; the screen reads
         * the query from here.
         */
        val chosen: StateFlow<LocalMediaSelection> = selection.asStateFlow()

        val isRefreshing: StateFlow<Boolean> = repository.refreshing

        fun refresh() = repository.refresh()

        /**
         * The Music tab opens this page on its own list, not on the videos it would list first; a video folder,
         * page or search left open on the Videos tab doesn't follow into music.
         */
        fun showMusic() =
            selection.update {
                it.copy(
                    kind = MediaKind.Music,
                    musicSource = LocalMusicSource.DEVICE,
                    view = LocalView.ALL,
                    openFolderId = null,
                    openArtistKey = null,
                    openAlbumKey = null,
                    openGenreKey = null,
                    filters = it.filters.copy(query = ""),
                )
            }

        fun selectKind(kind: MediaKind) =
            selection.update {
                it.copy(
                    kind = kind,
                    view = LocalView.ALL,
                    openFolderId = null,
                    openArtistKey = null,
                    openAlbumKey = null,
                    openGenreKey = null,
                )
            }

        fun selectView(view: LocalView) =
            selection.update {
                it.copy(
                    view = view,
                    openFolderId = null,
                    openArtistKey = null,
                    openAlbumKey = null,
                    openGenreKey = null,
                )
            }

        fun openArtist(key: String?) = selection.update { it.copy(openArtistKey = key) }

        fun isArtistOpen(key: String): Boolean = uiState.value.selection.openArtistKey == key

        fun openAlbum(key: String?) = selection.update { it.copy(openAlbumKey = key) }

        fun openGenre(key: String?) = selection.update { it.copy(openGenreKey = key) }

        fun selectMusicSource(source: LocalMusicSource) =
            selection.update {
                it.copy(
                    musicSource = source,
                    view = LocalView.ALL,
                    openFolderId = null,
                    openArtistKey = null,
                    openAlbumKey = null,
                    openGenreKey = null,
                )
            }

        fun openFolder(folderId: String?) = selection.update { it.copy(openFolderId = folderId) }

        fun updateFilters(change: (LocalFilters) -> LocalFilters) = selection.update { it.copy(filters = change(it.filters)) }

        fun hideFolder(folderId: String) {
            viewModelScope.launch { preferences.setFolderHidden(folderId, hidden = true) }
            selection.update { if (it.openFolderId == folderId) it.copy(openFolderId = null) else it }
        }

        fun setVideosAsGrid(grid: Boolean) {
            viewModelScope.launch { preferences.setVideosAsGrid(grid) }
        }

        /** Likes a device file under its local id, or a Flow download under its video id, and unlikes it again. */
        fun toggleLike(entryId: String) {
            // A search hit or an album page's song may be one the open folder or a filter keeps off the list.
            val state = uiState.value
            val entry =
                state.musicEntries.firstOrNull { it.id == entryId }
                    ?: state.searchDownloads.firstOrNull { it.id == entryId }
                    ?: state.musicLibrary.songs
                        .firstOrNull { it.item.mediaId == entryId }
                        ?.let { deviceRow(it.item, it) }
                    ?: return
            viewModelScope.launch(PerformanceDispatcher.diskIO) {
                val nowLiked =
                    try {
                        likedVideos.toggleLike(entry.id) {
                            LikedVideoInfo(
                                videoId = entry.id,
                                title = entry.title,
                                thumbnail = entry.artworkUri.orEmpty(),
                                channelName = entry.artist,
                                isMusic = true,
                                channelId = entry.track.channelId.takeIf(String::isNotBlank),
                                durationSeconds = (entry.durationMs / 1_000L).toInt(),
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("LocalMediaLike", "Like toggle failed", e)
                        return@launch
                    }
                try {
                    if (nowLiked) playlists.addToFavorites(entry.track) else playlists.removeFromFavorites(entryId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("LocalMediaLike", "Favorites sync after like toggle failed", e)
                }
                // Fork: the like reaches the station and the engine as the player's own like does, after the writes.
                try {
                    stations.recordLike(entry.track, nowLiked)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("LocalMediaLike", "Station like record failed", e)
                }
                if (nowLiked) {
                    try {
                        if (MusicIds.isOffYouTube(entry.id)) {
                            offYouTubeLikes.learn(entry.track)
                        } else {
                            brain.onExplicitLike(entry.track)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("LocalMediaLike", "Like learning failed", e)
                    }
                }
            }
        }
    }

/** Everything the screen shows, from what the device holds and what the viewer chose. Pure, for tests. */
internal fun buildState(
    library: LocalLibrary,
    settings: LocalMediaSettings,
    playback: LocalPlayback,
    selection: LocalMediaSelection,
    nowMs: Long,
    downloads: List<io.github.aedev.flow.data.music.DownloadedTrack> = emptyList(),
    likedIds: Set<String> = emptySet(),
    musicLibraryOf: (List<LocalMediaItem>) -> LocalMusicLibrary = { LocalMusicLibrary.fromItems(it, settings.pinnedArtistNames) },
): LocalMediaUiState {
    val all = if (selection.kind == MediaKind.Videos) library.videos else library.music
    val (hidden, shown) = all.partition { it.hiddenReason(settings) != null }
    val deviceMusic = if (selection.kind == MediaKind.Music) visibleDeviceMusic(shown, downloads, settings) else shown
    val folders = deviceMusic.folders()
    val openFolder = selection.openFolderId?.let { id -> folders.firstOrNull { it.id == id } }
    val source = openFolder?.items ?: deviceMusic
    val filters = selection.filters.forFolder(musicFolder = openFolder != null && selection.kind == MediaKind.Music)
    val musicDevice = if (selection.musicSource == LocalMusicSource.DEVICE) source else deviceMusic
    val musicLibrary =
        if (selection.kind == MediaKind.Music) {
            musicLibraryOf(deviceMusic)
        } else {
            LocalMusicLibrary.Empty
        }
    val musicEntries =
        if (selection.kind == MediaKind.Music) {
            buildMusicEntries(
                musicDevice,
                downloads,
                settings,
                selection.musicSource,
                filters,
                playback,
                likedIds,
                nowMs,
                filedById = musicLibrary.songsById,
            ) { item ->
                musicLibrary.artworkOf(item.id)
            }
        } else {
            emptyList()
        }
    val musicTotal = if (selection.kind == MediaKind.Music) musicEntryCount(musicDevice, downloads, settings, selection.musicSource) else 0
    return LocalMediaUiState(
        isLoading = false,
        failed = library.failed,
        selection = selection,
        settings = settings,
        items = source.applyLocalFilters(filters, playback, nowMs),
        musicEntries = musicEntries,
        likedIds = likedIds,
        searchDownloads =
            if (selection.kind == MediaKind.Music && selection.musicSource != LocalMusicSource.DEVICE) {
                searchableDownloads(downloads, likedIds, filters.sort, playback)
            } else {
                emptyList()
            },
        totalCount = if (selection.kind == MediaKind.Music) musicTotal else shown.size,
        folders = folders,
        openFolder = openFolder,
        listsFolders =
            selection.view == LocalView.FOLDERS &&
                selection.musicSource == LocalMusicSource.DEVICE &&
                openFolder == null &&
                selection.filters.query.isBlank(),
        continueWatching = if (selection.kind == MediaKind.Videos) shown.continueWatching(playback, nowMs) else emptyList(),
        hiddenCount = hidden.size,
        musicLibrary = musicLibrary,
        openArtist = selection.openArtistKey?.let(musicLibrary::artist),
        openAlbum = selection.openAlbumKey?.let(musicLibrary::album),
        openGenre = selection.openGenreKey?.let { key -> musicLibrary.genres.firstOrNull { it.key == key } },
        playback = playback,
        nowMs = nowMs,
    )
}

/**
 * The last music library built, kept while the device files, downloads and settings it came from
 * are the same objects. Only a query, sort or page changed, so it is reused and typing never
 * regroups thousands of songs.
 */
private class MusicLibraryMemo {
    private var inputs: Triple<Any, Any, Any>? = null
    private var built: LocalMusicLibrary = LocalMusicLibrary.Empty

    @Synchronized
    fun of(
        library: Any,
        downloads: Any,
        settings: Any,
        build: () -> LocalMusicLibrary,
    ): LocalMusicLibrary {
        val kept = inputs
        if (kept == null || kept.first !== library || kept.second !== downloads || kept.third !== settings) {
            built = build()
            inputs = Triple(library, downloads, settings)
        }
        return built
    }
}
