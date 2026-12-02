package io.github.aedev.flow.ui.screens.replay

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.stats.RecapPeriod
import io.github.aedev.flow.data.stats.replay.MusicReplayAggregator
import io.github.aedev.flow.data.stats.replay.ReplayInput
import io.github.aedev.flow.data.stats.replay.ReplayReport
import io.github.aedev.flow.data.stats.replay.ReplaySourceReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth
import javax.inject.Inject

@Immutable
data class ReplayUiState(
    val loading: Boolean = true,
    val months: List<YearMonth> = emptyList(),
    val years: List<Int> = emptyList(),
    val period: RecapPeriod = RecapPeriod.Month(YearMonth.now()),
    val report: ReplayReport? = null,
)

/** One on-demand source snapshot is folded again for every period the viewer picks. */
@HiltViewModel
class ReplayViewModel
    @Inject
    constructor(
        private val sourceReader: ReplaySourceReader,
    ) : ViewModel() {
        private val _state = MutableStateFlow(ReplayUiState())
        val state: StateFlow<ReplayUiState> = _state.asStateFlow()

        private var input: ReplayInput? = null
        private var requested: RecapPeriod? = null
        private var loadJob: Job? = null
        private var foldJob: Job? = null

        init {
            load()
        }

        private fun load() {
            loadJob?.cancel()
            foldJob?.cancel()
            loadJob =
                viewModelScope.launch {
                    _state.update { it.copy(loading = true) }
                    val snapshot =
                        withContext(Dispatchers.Default) {
                            runCatching { sourceReader.snapshot() }.getOrDefault(ReplayInput())
                        }
                    input = snapshot
                    val months = MusicReplayAggregator.availableMonths(snapshot)
                    val period =
                        requested
                            ?: months.firstOrNull()?.let(RecapPeriod::Month)
                            ?: _state.value.period
                    _state.update {
                        it.copy(
                            months = months,
                            years = months.map { it.year }.distinct(),
                            period = period,
                        )
                    }
                    show(period)
                }
        }

        fun selectPeriod(period: RecapPeriod) {
            requested = period
            if (_state.value.period == period) return
            _state.update { it.copy(period = period) }
            show(period)
        }

        private fun show(period: RecapPeriod) {
            val snapshot = input ?: return
            foldJob?.cancel()
            foldJob =
                viewModelScope.launch {
                    val report =
                        withContext(Dispatchers.Default) {
                            MusicReplayAggregator.aggregate(period, snapshot)
                        }
                    _state.update { it.copy(loading = false, report = report) }
                }
        }
    }
