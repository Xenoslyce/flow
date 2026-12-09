package io.github.aedev.flow.ui.screens.settings.localmedia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.LocalArtistSource
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalNameChoice
import io.github.aedev.flow.data.localmedia.hiddenReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the artist names page shows: how each song's artist was found, and the artists spelled more than one way. */
data class ArtistNamesUiState(
    val loading: Boolean = true,
    val songs: Int = 0,
    val sourceCounts: Map<LocalArtistSource?, Int> = emptyMap(),
    val multiCreditSongs: Int = 0,
    val joinedAlbumSongs: Int = 0,
    val conflicts: List<LocalNameChoice> = emptyList(),
    /** How many songs each listed artist is credited on, so accepting a name says what it touches. */
    val songCounts: Map<String, Int> = emptyMap(),
)

/**
 * Reads the visible device library the way the Local media page builds it and lists the artists
 * whose rows spell them differently or came from different sources. It only ever pins one artist's
 * spelling or sets one artist aside: nothing is renamed across the library and no file is written.
 */
@HiltViewModel
class ArtistNamesViewModel
    @Inject
    constructor(
        repository: LocalMediaRepository,
        private val preferences: LocalMediaPreferences,
    ) : ViewModel() {
        val state: StateFlow<ArtistNamesUiState> =
            combine(repository.library, preferences.settings) { library, settings ->
                val music =
                    LocalMusicLibrary.fromItems(
                        library.music.filter { it.hiddenReason(settings) == null },
                        settings.pinnedArtistNames,
                    )
                val conflicts = music.names.conflicts.filter { it.key !in settings.reviewedArtists }
                val keys = conflicts.mapTo(HashSet(), LocalNameChoice::key)
                val songCounts = HashMap<String, Int>()
                music.songs.forEach { song -> song.artistKeys.filter(keys::contains).forEach { songCounts.merge(it, 1, Int::plus) } }
                ArtistNamesUiState(
                    loading = false,
                    songs = music.songs.size,
                    sourceCounts = music.artistSourceCounts,
                    multiCreditSongs = music.multiCreditSongs,
                    joinedAlbumSongs = music.joinedAlbumSongs,
                    conflicts = conflicts,
                    songCounts = songCounts,
                )
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), ArtistNamesUiState())

        /** Every row of [choice]'s artist shows its proposed spelling from now on. */
        fun accept(choice: LocalNameChoice) {
            viewModelScope.launch { preferences.pinArtistName(choice.key, choice.name) }
        }

        /** [choice]'s artist stays as it is and leaves the list. */
        fun leave(choice: LocalNameChoice) {
            viewModelScope.launch { preferences.leaveArtistName(choice.key) }
        }

        private companion object {
            const val SHARING_TIMEOUT_MS = 5_000L
        }
    }
