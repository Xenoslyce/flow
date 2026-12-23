package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.localmedia.localMatchRank
import io.github.aedev.flow.data.localmedia.normalizeLocalQuery
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.innertube.MusicRadioRequest
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.models.RadioBuilder
import io.github.aedev.flow.innertube.models.RadioChipGroup
import io.github.aedev.flow.innertube.models.RadioSeed
import io.github.aedev.flow.innertube.models.RadioSeedKind
import io.github.aedev.flow.innertube.pages.RadioBuilderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@HiltViewModel
class MusicRadioBuilderViewModel
    @Inject
    constructor() : ViewModel() {
        data class UiState(
            val loading: Boolean = true,
            val error: Boolean = false,
            val builder: RadioBuilder? = null,
        )

        private val _uiState = MutableStateFlow(UiState())
        val uiState: StateFlow<UiState> = _uiState.asStateFlow()

        private val _selectedSeeds = MutableStateFlow<List<String>>(emptyList())
        val selectedSeeds: StateFlow<List<String>> = _selectedSeeds.asStateFlow()

        private val _selectedChips = MutableStateFlow<Map<Int, String>>(emptyMap())
        val selectedChips: StateFlow<Map<Int, String>> = _selectedChips.asStateFlow()

        private val _seedKind = MutableStateFlow<RadioSeedKind?>(null)
        val seedKind: StateFlow<RadioSeedKind?> = _seedKind.asStateFlow()

        // Fork: Done loads the station before the builder closes, so one that won't load keeps the picks here.
        private val _starting = MutableStateFlow(false)
        val starting: StateFlow<Boolean> = _starting.asStateFlow()
        private val _startFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val startFailed: SharedFlow<Unit> = _startFailed.asSharedFlow()

        private val _seedQuery = MutableStateFlow("")
        val seedQuery: StateFlow<String> = _seedQuery.asStateFlow()

        /** The tiles the grid shows: one kind at a time, filtered in place here rather than in composition. */
        val visibleSeeds: StateFlow<List<RadioSeed>> =
            combine(_uiState, _seedKind, _seedQuery) { state, kind, query ->
                visibleRadioSeeds(state.builder?.seeds.orEmpty(), kind, query)
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        init {
            load()
        }

        fun load() {
            _uiState.value = UiState(loading = true)
            viewModelScope.launch {
                YouTube.radioBuilder().fold(
                    onSuccess = { builder ->
                        _selectedSeeds.value = emptyList()
                        _seedKind.value = null
                        _seedQuery.value = ""
                        _selectedChips.value =
                            builder
                                .groups()
                                .mapIndexedNotNull { index, group -> group.initialChipId?.let { index to it } }
                                .toMap()
                        _uiState.value = UiState(loading = false, builder = builder)
                    },
                    onFailure = {
                        _uiState.value = UiState(loading = false, error = true)
                    },
                )
            }
        }

        fun toggleSeed(token: String) {
            _selectedSeeds.update { selected -> selected.toggledSeed(token) }
        }

        fun clearSeeds() {
            _selectedSeeds.value = emptyList()
        }

        fun showKind(kind: RadioSeedKind) {
            _seedKind.value = kind
        }

        fun searchSeeds(query: String) {
            _seedQuery.value = query
        }

        fun pickChip(
            groupIndex: Int,
            chipId: String,
            required: Boolean,
        ) {
            _selectedChips.update { current ->
                if (current[groupIndex] == chipId && !required) {
                    current - groupIndex
                } else {
                    current + (groupIndex to chipId)
                }
            }
        }

        /** Loads the station the picks make and hands it to [onReady]; a failure leaves the builder open. */
        fun startStation(onReady: (String, List<MusicTrack>) -> Unit) {
            val id = radioId() ?: return
            if (_starting.value) return
            _starting.value = true
            viewModelScope.launch {
                val tracks =
                    try {
                        withTimeoutOrNull(STATION_TIMEOUT_MS) {
                            InnertubeMusicService.fetchWatchPlaylist(id, MusicRadioRequest.playlist(id).params)
                        }.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                _starting.value = false
                if (tracks.isEmpty()) _startFailed.tryEmit(Unit) else onReady(id, tracks)
            }
        }

        fun radioId(): String? {
            val builder = _uiState.value.builder ?: return null
            val chips = _selectedChips.value
            return RadioBuilderPage.radioId(
                seedTokens = _selectedSeeds.value,
                selectedChipIds = builder.groups().indices.mapNotNull { chips[it] },
            )
        }
    }

/** Every tuning group in page order; its index is the id the radio id builder expects. */
private fun RadioBuilder.groups(): List<RadioChipGroup> = sections.flatMap { it.groups }

/**
 * The most seeds a station takes: YouTube Music's own builder stops at 30 artists (9to5Google, Feb
 * 2023). Past it a tap on another tile does nothing, and the count line says why (OMEGA 7.14).
 */
internal const val MAX_RADIO_SEEDS = 30

/** [token] picked or unpicked; a new pick past [cap] leaves the selection as it was. */
internal fun List<String>.toggledSeed(
    token: String,
    cap: Int = MAX_RADIO_SEEDS,
): List<String> =
    when {
        token in this -> this - token
        size >= cap -> this
        else -> this + token
    }

/** The kinds the builder sent, in a fixed order, so the pill never reshuffles. */
internal fun radioSeedKinds(seeds: List<RadioSeed>): List<RadioSeedKind> =
    RadioSeedKind.entries.filter { kind ->
        seeds.any {
            it.kind ==
                kind
        }
    }

/**
 * The seeds of one [kind] (the first one sent when none is chosen) whose title or subtitle holds
 * [query], folded for accents and case by the local search path. Page order is kept: the grid
 * filters in place rather than reranking.
 */
internal fun visibleRadioSeeds(
    seeds: List<RadioSeed>,
    kind: RadioSeedKind?,
    query: String,
): List<RadioSeed> {
    val shown = kind ?: radioSeedKinds(seeds).firstOrNull() ?: return emptyList()
    val ofKind = seeds.filter { it.kind == shown }
    if (normalizeLocalQuery(query).isEmpty()) return ofKind
    return ofKind.filter { seed -> localMatchRank(query, listOfNotNull(seed.title, seed.subtitle)) != null }
}

private const val STATION_TIMEOUT_MS = 10_000L
