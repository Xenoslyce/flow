package io.github.aedev.flow.ui.components.music.sheet

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.music.record.TrackRecords
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.TagWriteOutcome
import io.github.aedev.flow.data.video.downloader.work.DownloadTagWriteDetails
import io.github.aedev.flow.data.video.downloader.work.DownloadTagWriteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the "Write tags to file" page shows. [picked] are the tags a write would set. */
data class SongTagWriteUiState(
    val loading: Boolean = true,
    val details: DownloadTagWriteDetails? = null,
    val picked: Set<DownloadTagField> = emptySet(),
    val writing: Boolean = false,
    val outcome: TagWriteOutcome? = null,
)

/**
 * Loads one downloaded song's file beside its details, again whenever the song's record learns
 * something, and writes the tags the viewer picked. The viewer's picks survive a reload.
 */
@HiltViewModel
class SongTagWriteViewModel
    @Inject
    constructor(
        private val store: DownloadTagWriteStore,
    ) : ViewModel() {
        private val _state = MutableStateFlow(SongTagWriteUiState())
        val state: StateFlow<SongTagWriteUiState> = _state.asStateFlow()
        private var videoId: String? = null
        private var watch: Job? = null

        fun bind(videoId: String) {
            if (this.videoId == videoId) return
            this.videoId = videoId
            _state.value = SongTagWriteUiState()
            watch?.cancel()
            watch = viewModelScope.launch { TrackRecords.observe(videoId).collect { reload(videoId) } }
        }

        fun toggle(field: DownloadTagField) {
            _state.update { state ->
                val picked = if (field in state.picked) state.picked - field else state.picked + field
                state.copy(picked = picked, outcome = null)
            }
        }

        fun write() {
            val current = _state.value
            val details = current.details ?: return
            if (current.writing || current.picked.isEmpty()) return
            _state.update { it.copy(writing = true, outcome = null) }
            viewModelScope.launch {
                val outcome =
                    try {
                        store.write(details, current.picked)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Writing tags for ${details.videoId} failed", e)
                        TagWriteOutcome.FAILED
                    }
                val reloaded = load(details.videoId) ?: details
                _state.update { it.copy(writing = false, outcome = outcome, details = reloaded, picked = reloaded.preselected) }
            }
        }

        private suspend fun reload(videoId: String) {
            if (_state.value.writing) return
            val details = load(videoId)
            _state.update { state ->
                val differing =
                    details
                        ?.fields
                        .orEmpty()
                        .filter { it.differs }
                        .map { it.field }
                        .toSet()
                val picked = if (state.details == null) details?.preselected.orEmpty() else state.picked
                state.copy(loading = false, details = details, picked = picked intersect differing)
            }
        }

        private suspend fun load(videoId: String): DownloadTagWriteDetails? =
            try {
                store.load(videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Reading $videoId for a tag write failed", e)
                null
            }

        private companion object {
            const val TAG = "SongTagWriteViewModel"
        }
    }
