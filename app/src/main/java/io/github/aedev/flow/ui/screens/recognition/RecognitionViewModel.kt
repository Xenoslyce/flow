package io.github.aedev.flow.ui.screens.recognition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.local.entity.RecognitionHistoryEntity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recognition.MusicRecognitionRepository
import io.github.aedev.flow.data.recognition.RecognitionHistoryRepository
import io.github.aedev.flow.data.recognition.RecognitionResult
import io.github.aedev.flow.data.recognition.RecognitionSettings
import io.github.aedev.flow.data.recognition.RecognitionStatus
import io.github.aedev.flow.data.recognition.audio.RecognitionAudioSource
import io.github.aedev.flow.data.recognition.odesli.OdesliClient
import io.github.aedev.flow.data.recognition.odesli.ServiceLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class RecognitionViewModel
    @Inject
    constructor(
        private val recognitionRepository: MusicRecognitionRepository,
        private val historyRepository: RecognitionHistoryRepository,
        private val recognitionSettings: RecognitionSettings,
        private val odesliClient: OdesliClient,
    ) : ViewModel() {
        val status: StateFlow<RecognitionStatus> = recognitionRepository.status

        private val _links = MutableStateFlow<List<ServiceLink>>(emptyList())
        val links: StateFlow<List<ServiceLink>> = _links
        val continuous: StateFlow<Boolean> = recognitionSettings.continuous

        private val searchQuery = MutableStateFlow("")
        val query: StateFlow<String> = searchQuery

        val history: StateFlow<List<RecognitionHistoryEntity>> =
            searchQuery
                .flatMapLatest { historyRepository.search(it) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        private var recognitionJob: Job? = null
        private var savedResult: RecognitionResult? = null

        // Fork: the link lookup for the match on screen; a new run or Cancel drops it, so it can't bring back an
        // older match or its links.
        private var linksJob: Job? = null
        private var entered = false

        fun hasRecordPermission(): Boolean = recognitionRepository.hasRecordPermission()

        fun startRecognition(source: RecognitionAudioSource = RecognitionAudioSource.Microphone) {
            if (recognitionJob?.isActive == true) return
            linksJob?.cancel()
            _links.value = emptyList()
            recognitionJob = viewModelScope.launch { recognitionRepository.recognize(source) }
        }

        fun cancel() {
            recognitionJob?.cancel()
            recognitionJob = null
            linksJob?.cancel()
            _links.value = emptyList()
            recognitionRepository.reset()
        }

        /**
         * Fork: true only the first time the screen shows for this visit, so a rotation or a return from Search or
         * History keeps the match on screen.
         */
        fun firstEntry(): Boolean = !entered.also { entered = true }

        /** On screen entry, clear a previous result but never interrupt a running recognition. */
        fun clearResultOnEnter() {
            when (status.value) {
                is RecognitionStatus.Success,
                is RecognitionStatus.NoMatch,
                is RecognitionStatus.Error,
                -> {
                    _links.value = emptyList()
                    recognitionRepository.reset()
                }

                else -> {
                    Unit
                }
            }
        }

        /** Persist a successful match once; repeat Success emissions for the same result are ignored. */
        fun saveToHistory(result: RecognitionResult) {
            if (savedResult === result) return
            savedResult = result
            linksJob?.cancel()
            linksJob =
                viewModelScope.launch(Dispatchers.IO) {
                    val id = historyRepository.save(result)
                    if (!recognitionSettings.linksEnabled()) return@launch
                    val enriched = odesliClient.links(result) ?: return@launch
                    if (savedResult !== result) return@launch
                    _links.value = enriched.links
                    val videoId = result.youtubeVideoId ?: enriched.youtubeVideoId
                    if (!videoId.isNullOrBlank() && videoId != result.youtubeVideoId) {
                        val updated = result.copy(youtubeVideoId = videoId)
                        historyRepository.updateYoutubeVideoId(id, videoId)
                        if (savedResult !== result || (status.value as? RecognitionStatus.Success)?.result != result) return@launch
                        savedResult = updated
                        recognitionRepository.publishSuccess(updated)
                    }
                }
        }

        fun setContinuousEnabled(enabled: Boolean) {
            viewModelScope.launch(Dispatchers.IO) { recognitionSettings.setContinuousEnabled(enabled) }
        }

        fun onQueryChange(value: String) {
            searchQuery.value = value
        }

        fun delete(id: Long) = viewModelScope.launch { historyRepository.delete(id) }

        fun clearHistory() = viewModelScope.launch { historyRepository.clearAll() }

        companion object {
            fun searchQueryFor(
                title: String,
                artist: String,
            ): String = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")

            /** Build a playable track from a recognized result that carries a YouTube id. */
            fun toMusicTrack(result: RecognitionResult): MusicTrack? {
                val videoId = result.youtubeVideoId?.takeIf { it.isNotBlank() } ?: return null
                return MusicTrack(
                    videoId = videoId,
                    title = result.title,
                    artist = result.artist,
                    thumbnailUrl = result.coverArtHqUrl ?: result.coverArtUrl ?: "",
                    duration = 0,
                    album = result.album.orEmpty(),
                )
            }
        }
    }
