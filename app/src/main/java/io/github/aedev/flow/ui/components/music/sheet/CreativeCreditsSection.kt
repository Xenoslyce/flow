package io.github.aedev.flow.ui.components.music.sheet

import android.util.Log
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.graph.CreativeCreditsRepository
import io.github.aedev.flow.data.recommendation.music.graph.CreativeCreditsResult
import io.github.aedev.flow.data.recommendation.music.graph.CreativeDirection
import io.github.aedev.flow.data.recommendation.music.graph.MusicBrainzClient
import io.github.aedev.flow.data.recommendation.music.graph.MusicBrainzHttpException
import io.github.aedev.flow.data.recommendation.music.graph.RecordingCandidate
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsGroup
import io.github.aedev.flow.ui.components.shared.quickactions.actionRow
import io.github.aedev.flow.utils.formatYouTubeRelativeTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.net.ssl.SSLException

private const val TAG = "CreativeCredits"

internal enum class CreativeCreditsError { NO_MATCHES, SEARCH_FAILED, SEARCH_BUSY, SEARCH_SLOW, SEARCH_OFFLINE, SEARCH_HTTP, INGEST_FAILED }

@Immutable
internal data class CreativeCreditsUiState(
    val searching: Boolean = false,
    val candidates: List<RecordingCandidate> = emptyList(),
    val selectedMbid: String? = null,
    val loadingCredits: Boolean = false,
    val credits: CreativeCreditsResult? = null,
    val error: CreativeCreditsError? = null,
    /** The HTTP code MusicBrainz answered with, for [CreativeCreditsError.SEARCH_HTTP]. */
    val errorCode: Int = 0,
)

/** Fork: what went wrong with a search, so the row can say it rather than a blanket "couldn't reach". */
internal fun searchError(failure: Throwable): CreativeCreditsError =
    when {
        failure is MusicBrainzHttpException && failure.code == MusicBrainzClient.HTTP_BUSY -> {
            CreativeCreditsError.SEARCH_BUSY
        }

        failure is MusicBrainzHttpException -> {
            CreativeCreditsError.SEARCH_HTTP
        }

        failure is SocketTimeoutException || failure is InterruptedIOException -> {
            CreativeCreditsError.SEARCH_SLOW
        }

        failure is UnknownHostException || failure is ConnectException || failure is SSLException -> {
            CreativeCreditsError.SEARCH_OFFLINE
        }

        else -> {
            CreativeCreditsError.SEARCH_FAILED
        }
    }

@HiltViewModel
internal class CreativeCreditsViewModel
    @Inject
    constructor(
        private val repository: CreativeCreditsRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(CreativeCreditsUiState())
        val state: StateFlow<CreativeCreditsUiState> = _state.asStateFlow()
        private var trackKey: String? = null

        fun prepare(videoId: String) {
            if (trackKey == videoId) return
            trackKey = videoId
            _state.value = CreativeCreditsUiState()
        }

        fun search(
            artist: String,
            title: String,
        ) {
            if (_state.value.searching || _state.value.loadingCredits) return
            if (artist.isBlank() || title.isBlank()) {
                _state.update { it.copy(candidates = emptyList(), error = CreativeCreditsError.NO_MATCHES) }
                return
            }
            _state.update {
                it.copy(
                    searching = true,
                    candidates = emptyList(),
                    selectedMbid = null,
                    credits = null,
                    error = null,
                )
            }
            viewModelScope.launch {
                repository
                    .search(artist, title)
                    .onSuccess { candidates ->
                        _state.update {
                            it.copy(
                                searching = false,
                                candidates = candidates,
                                error = if (candidates.isEmpty()) CreativeCreditsError.NO_MATCHES else null,
                            )
                        }
                    }.onFailure { failure ->
                        Log.w(TAG, "MusicBrainz search failed", failure)
                        val code = (failure as? MusicBrainzHttpException)?.code ?: 0
                        _state.update { it.copy(searching = false, error = searchError(failure), errorCode = code) }
                    }
            }
        }

        fun select(candidate: RecordingCandidate) {
            if (_state.value.loadingCredits) return
            _state.update {
                it.copy(
                    selectedMbid = candidate.mbid,
                    loadingCredits = true,
                    credits = null,
                    error = null,
                )
            }
            viewModelScope.launch {
                repository
                    .ingestAndLoad(candidate.mbid)
                    .onSuccess { credits ->
                        _state.update { it.copy(loadingCredits = false, credits = credits) }
                    }.onFailure {
                        _state.update { it.copy(loadingCredits = false, error = CreativeCreditsError.INGEST_FAILED) }
                    }
            }
        }
    }

@Composable
internal fun CreativeCreditsSection(
    track: MusicTrack,
    viewModel: CreativeCreditsViewModel = hiltViewModel(key = "creative_credits_${track.videoId}"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(track.videoId) { viewModel.prepare(track.videoId) }
    val rows =
        buildList {
            add(
                actionRow(
                    key = "creative_credits_lookup",
                    icon = Icons.Outlined.Search,
                    title =
                        stringResource(
                            if (state.searching) R.string.creative_credits_searching else R.string.creative_credits_lookup,
                        ),
                    supporting = stringResource(R.string.creative_credits_lookup_desc),
                ) {
                    viewModel.search(track.artist, track.title)
                },
            )
            state.error?.let { error ->
                val text =
                    when (error) {
                        CreativeCreditsError.NO_MATCHES -> R.string.creative_credits_no_matches
                        CreativeCreditsError.SEARCH_FAILED -> R.string.creative_credits_search_failed
                        CreativeCreditsError.SEARCH_BUSY -> R.string.creative_credits_search_busy
                        CreativeCreditsError.SEARCH_SLOW -> R.string.creative_credits_search_timeout
                        CreativeCreditsError.SEARCH_OFFLINE -> R.string.creative_credits_search_offline
                        CreativeCreditsError.SEARCH_HTTP -> R.string.creative_credits_search_http
                        CreativeCreditsError.INGEST_FAILED -> R.string.creative_credits_ingest_failed
                    }
                // Fork: tapping the error tries the failed step again.
                add(
                    actionRow("creative_credits_error", Icons.Outlined.Link, stringResource(text, state.errorCode)) {
                        val chosen = state.candidates.firstOrNull { it.mbid == state.selectedMbid }
                        if (error == CreativeCreditsError.INGEST_FAILED && chosen != null) {
                            viewModel.select(chosen)
                        } else {
                            viewModel.search(track.artist, track.title)
                        }
                    },
                )
            }
            if (state.candidates.isNotEmpty()) {
                add(actionRow("creative_credits_choose", Icons.Outlined.Search, stringResource(R.string.creative_credits_choose)) {})
                state.candidates.forEach { candidate ->
                    val selected = candidate.mbid == state.selectedMbid
                    add(
                        QuickActionRow("candidate_${candidate.mbid}") { shape ->
                            FlowNavRow(
                                title = candidate.title,
                                supportingText =
                                    listOf(candidate.artist, candidate.detail)
                                        .filter(String::isNotBlank)
                                        .joinToString(" · ")
                                        .ifBlank { candidate.mbid },
                                selected = selected,
                                showChevron = !selected,
                                onClick = { viewModel.select(candidate) },
                                shape = shape,
                            )
                        },
                    )
                }
            }
            if (state.loadingCredits) {
                add(actionRow("creative_credits_loading", Icons.Outlined.Link, stringResource(R.string.creative_credits_loading)) {})
            }
            state.credits?.let { credits ->
                if (credits.claims.isEmpty()) {
                    add(actionRow("creative_credits_none", Icons.Outlined.Link, stringResource(R.string.creative_credits_none)) {})
                }
                credits.claims.forEach { claim ->
                    val labelRes =
                        if (claim.direction == CreativeDirection.SAMPLES) {
                            R.string.creative_credits_samples
                        } else {
                            R.string.creative_credits_sampled_by
                        }
                    val label = stringResource(labelRes, claim.otherLabel)
                    val supporting =
                        buildList {
                            add(stringResource(R.string.creative_credits_supporters, claim.supporters))
                            if (claim.disputed) add(stringResource(R.string.creative_credits_disputed))
                        }.joinToString(" · ")
                    add(
                        QuickActionRow("claim_${claim.edgeId}_${claim.direction}") { shape ->
                            FlowNavRow(
                                title = label,
                                supportingText = supporting,
                                leadingIcon = Icons.Outlined.Link,
                                showChevron = false,
                                onClick = {},
                                shape = shape,
                            )
                        },
                    )
                    claim.assertions.forEach { assertion ->
                        val stanceRes =
                            if (assertion.stance == "CHALLENGE") {
                                R.string.creative_credits_challenge
                            } else {
                                R.string.creative_credits_support
                            }
                        val stance = stringResource(stanceRes)
                        val provider = assertion.provider.ifBlank { assertion.originId }
                        val date = formatYouTubeRelativeTime(assertion.observedAtMs)
                        val assertionText =
                            stringResource(R.string.creative_credits_assertion, stance, provider, date)
                        val citationLabel = assertion.label ?: assertion.url
                        val url = assertion.url
                        add(
                            QuickActionRow("assertion_${assertion.assertionId}_${assertion.citationKey.orEmpty()}") { shape ->
                                FlowNavRow(
                                    title = citationLabel ?: stringResource(R.string.creative_credits_open_citation),
                                    supportingText = assertionText,
                                    leadingIcon = Icons.Outlined.Link,
                                    showChevron = url != null,
                                    onClick = {
                                        if (url != null) runCatching { uriHandler.openUri(url) }
                                    },
                                    shape = shape,
                                )
                            },
                        )
                    }
                }
                if (credits.truncated) {
                    add(
                        actionRow(
                            "creative_credits_truncated",
                            Icons.Outlined.Link,
                            stringResource(R.string.creative_credits_truncated),
                        ) {},
                    )
                }
            }
        }
    QuickActionsGroup(title = stringResource(R.string.creative_credits_title), rows = rows)
}
