package io.github.aedev.flow.ui.screens.replay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import io.github.aedev.flow.ui.components.shared.FlowEmptyState
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator
import java.util.Locale

private val ScreenPadding = 16.dp
private val SectionSpacing = 12.dp

@Composable
internal fun ReplayScreen(
    onBack: () -> Unit,
    viewModel: ReplayViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val report = state.report
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { FlowTopBar(title = stringResource(R.string.replay_title), onBack = onBack) },
    ) { padding ->
        when {
            state.loading -> {
                FlowLoadingIndicator(Modifier.padding(padding))
            }

            report == null || report.isEmpty -> {
                // Fork: an empty period keeps its picker, so earlier months with plays can still be reached.
                Column(Modifier.fillMaxSize().padding(padding)) {
                    if (state.months.isNotEmpty() || state.years.isNotEmpty()) {
                        Box(Modifier.padding(ScreenPadding)) {
                            ReplayPeriodPicker(state.months, state.years, state.period, viewModel::selectPeriod, locale)
                        }
                    }
                    FlowEmptyState(
                        title = stringResource(R.string.replay_empty),
                        icon = Icons.Outlined.Insights,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding =
                        PaddingValues(
                            start = ScreenPadding,
                            end = ScreenPadding,
                            top = ScreenPadding,
                            bottom = flowBottomContentPadding(ScreenPadding),
                        ),
                    verticalArrangement = Arrangement.spacedBy(SectionSpacing),
                ) {
                    item(key = "period") {
                        ReplayPeriodPicker(
                            months = state.months,
                            years = state.years,
                            period = state.period,
                            onSelect = viewModel::selectPeriod,
                            locale = locale,
                        )
                    }
                    item(key = "time") { ReplayListeningTimeCard(report.summary, locale) }
                    if (report.topTracks.isNotEmpty()) {
                        item(key = "tracks") {
                            ReplayRankCard(stringResource(R.string.replay_top_tracks), report.topTracks)
                        }
                    }
                    if (report.topArtists.isNotEmpty()) {
                        item(key = "artists") {
                            ReplayRankCard(stringResource(R.string.replay_top_artists), report.topArtists, artistPortraits = true)
                        }
                    }
                    if (report.topGenres.isNotEmpty()) {
                        item(key = "genres") {
                            ReplayRankCard(stringResource(R.string.replay_top_genres), report.topGenres)
                        }
                    }
                    if (report.summary.plays > 0) {
                        item(key = "rhythm") { ReplayRhythmCard(report.rhythm, locale) }
                    }
                    if (report.topRecognitions.isNotEmpty()) {
                        item(key = "recognitions") {
                            ReplayRankCard(stringResource(R.string.replay_top_recognitions), report.topRecognitions)
                        }
                    }
                }
            }
        }
    }
}
