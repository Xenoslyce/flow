package io.github.aedev.flow.ui.screens.podcasts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import io.github.aedev.flow.ui.screens.music.MusicPlayerViewModel
import io.github.aedev.flow.ui.screens.music.sharedMusicPlayerViewModel

/** A dedicated player screen for podcast episodes.
 *
 * Shows artwork, title, playback controls, progress and a comment section.
 * Uses the shared [MusicPlayerViewModel] for playback state and controls,
 * so the same player instance drives music, podcasts and downloads interchangeably.
 */
@Composable
fun PodcastPlayerScreen(
    onBackClick: () -> Unit,
    viewModel: MusicPlayerViewModel = sharedMusicPlayerViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val positionMs by viewModel.currentPositionMs.collectAsStateWithLifecycle()
    val track: MusicTrack? = uiState.currentTrack

    var showControls by remember { mutableStateOf(true) }
    var commentText by remember { mutableStateOf("") }

    Scaffold(
        modifier =
            Modifier
                .fillMaxSize()
                .clickable { showControls = !showControls },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (showControls) {
                FlowTopBar(
                    title = track?.title ?: stringResource(R.string.podcast_episodes),
                    onBack = onBackClick,
                    actions = {
                        IconButton(onClick = { viewModel.toggleLike() }) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                            )
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Artwork
            track?.thumbnailUrl?.let { thumbnailUrl ->
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    modifier =
                        Modifier
                            .size(320.dp)
                            .clipToBounds()
                            .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Fit,
                )
            }

            // Title
            Text(
                text = track?.title ?: "",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 24.dp, horizontal = 32.dp),
            )

            // Artist / "Podcast"
            Text(
                text = track?.artist ?: stringResource(R.string.podcasts_title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.size(32.dp))

            // Progress
            if (track != null && track.duration > 0) {
                val progress = if (track.duration > 0) positionMs / (track.duration.toLong() * 1000) else 0f
                LinearProgressIndicator(
                    progress = progress.coerceIn(0f, 1f),
                    modifier =
                        Modifier
                            .fillMaxWidth(0.7f)
                            .padding(horizontal = 32.dp),
                )
            }

            Spacer(modifier = Modifier.size(24.dp))

            // Playback controls
            Row(
                modifier = Modifier.padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { viewModel.togglePlayPause() },
                    enabled = track != null,
                ) {
                    Icon(
                        imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription =
                            stringResource(
                                if (uiState.isPlaying) R.string.cd_pause else R.string.cd_play,
                            ),
                    )
                }
            }

            Spacer(modifier = Modifier.size(40.dp))

            // Comment section
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.comments),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Spacer(modifier = Modifier.size(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = commentText,
                        onValueChange = { commentText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = false,
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Send),
                        keyboardActions =
                            KeyboardActions(onSend = {
                                if (commentText.isNotBlank()) {
                                    commentText = ""
                                }
                            }),
                        label = { Text(stringResource(R.string.add_comment_placeholder)) },
                    )
                    IconButton(
                        onClick = {
                            if (commentText.isNotBlank()) {
                                commentText = ""
                            }
                        },
                        enabled = commentText.isNotBlank(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Send,
                            contentDescription = stringResource(R.string.action_send),
                        )
                    }
                }

                Spacer(modifier = Modifier.size(16.dp))

                Text(
                    text = stringResource(R.string.no_comments_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
