package io.github.aedev.flow.ui.screens.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.models.RadioBuilder
import io.github.aedev.flow.innertube.models.RadioChipGroup
import io.github.aedev.flow.innertube.pages.RadioBuilderPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

        init {
            load()
        }

        fun load() {
            _uiState.value = UiState(loading = true)
            viewModelScope.launch {
                YouTube.radioBuilder().fold(
                    onSuccess = { builder ->
                        _selectedSeeds.value = emptyList()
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
            _selectedSeeds.update { selected -> if (token in selected) selected - token else selected + token }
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
