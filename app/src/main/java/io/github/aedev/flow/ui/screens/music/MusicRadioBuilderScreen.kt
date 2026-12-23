package io.github.aedev.flow.ui.screens.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.shared.FlowErrorState

/** Official YouTube Music radio builder: pick seeds, tune the station, then play its RDAT id. */
@Composable
fun MusicRadioBuilderScreen(
    onBack: () -> Unit,
    onCreated: (String, List<MusicTrack>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MusicRadioBuilderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val selectedSeeds by viewModel.selectedSeeds.collectAsState()
    val selectedChips by viewModel.selectedChips.collectAsState()
    val visibleSeeds by viewModel.visibleSeeds.collectAsState()
    val seedKind by viewModel.seedKind.collectAsState()
    val seedQuery by viewModel.seedQuery.collectAsState()
    var tuning by rememberSaveable { mutableStateOf(false) }
    val starting by viewModel.starting.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val failedLabel = stringResource(R.string.music_radio_builder_error)
    LaunchedEffect(viewModel) { viewModel.startFailed.collect { snackbar.showSnackbar(failedLabel) } }
    val builder = state.builder
    BackHandler(enabled = tuning) { tuning = false }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = builder?.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.music_radio_builder_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        bottomBar = {
            if (builder != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { tuning = !tuning },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null)
                            Text(
                                text = builder.tuneLabel ?: stringResource(R.string.music_radio_builder_tune),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        Button(
                            onClick = { viewModel.startStation(onCreated) },
                            enabled = selectedSeeds.isNotEmpty() && !starting,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(builder.doneLabel ?: stringResource(R.string.music_radio_builder_done))
                        }
                    }
                }
            }
        },
    ) { padding ->
        when {
            state.loading -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            state.error || builder == null -> {
                FlowErrorState(
                    error = stringResource(R.string.music_radio_builder_error),
                    onRetry = viewModel::load,
                    modifier = Modifier.padding(padding),
                )
            }

            tuning -> {
                TuningContent(
                    builder = builder,
                    selectedChips = selectedChips,
                    onPick = viewModel::pickChip,
                    modifier = Modifier.padding(padding),
                )
            }

            else -> {
                SeedContent(
                    seeds = visibleSeeds,
                    kinds = remember(builder) { radioSeedKinds(builder.seeds) },
                    kind = seedKind,
                    query = seedQuery,
                    selectedSeeds = remember(selectedSeeds) { selectedSeeds.toSet() },
                    onKind = viewModel::showKind,
                    onQueryChange = viewModel::searchSeeds,
                    onToggle = viewModel::toggleSeed,
                    onClear = viewModel::clearSeeds,
                    modifier = Modifier.padding(padding),
                )
            }
        }
    }
}
