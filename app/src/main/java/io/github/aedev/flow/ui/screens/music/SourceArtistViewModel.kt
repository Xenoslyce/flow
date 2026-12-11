package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.music.pages.SourceArtistPage
import io.github.aedev.flow.data.music.pages.SourcePage
import io.github.aedev.flow.data.music.pages.SourcePageRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val SHARING_TIMEOUT_MS = 5_000L

/** Where an artist page from the device, SoundCloud or Bandcamp stands. */
sealed interface SourceArtistState {
    data object Loading : SourceArtistState

    data object Failed : SourceArtistState

    data class Shown(
        val page: SourceArtistPage,
    ) : SourceArtistState
}

/** One artist page that is not YouTube Music's; a device artist follows the library as it changes. */
@HiltViewModel
class SourceArtistViewModel
    @Inject
    constructor(
        private val pages: SourcePageRepository,
    ) : ViewModel() {
        /** The page asked for, and how many times Retry was pressed on it, so Retry reads it again. */
        private val asked = MutableStateFlow<Pair<SourcePage, Int>?>(null)

        @OptIn(ExperimentalCoroutinesApi::class)
        val state: StateFlow<SourceArtistState> =
            asked
                .filterNotNull()
                .flatMapLatest { (page, _) ->
                    pages
                        .artist(page)
                        .map { found -> found?.let(SourceArtistState::Shown) ?: SourceArtistState.Failed }
                        .onStart { emit(SourceArtistState.Loading) }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SHARING_TIMEOUT_MS), SourceArtistState.Loading)

        fun show(page: SourcePage) {
            if (asked.value?.first != page) asked.value = page to 0
        }

        fun retry() {
            asked.value = asked.value?.let { (page, tries) -> page to tries + 1 }
        }
    }
