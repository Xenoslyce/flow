/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import io.github.aedev.flow.R
import io.github.aedev.flow.data.live.LiveChannel
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest

/**
 * A browse pick playing in the live owner. Upright, the picture sits over its title and source;
 * turned sideways, or after the fullscreen button, the picture takes the whole screen with the
 * system bars hidden. Back leaves fullscreen before it leaves the screen. [fullscreen] lives with the
 * screen, so a playback hiccup's error view and Retry land back in fullscreen.
 */
@Composable
internal fun LiveRecipeContent(
    player: ExoPlayer,
    info: LiveRecipeInfo,
    qualities: List<LiveQuality>,
    quality: LiveQuality?,
    viewModel: LiveStreamViewModel,
    onBack: () -> Unit,
    fullscreenState: MutableState<Boolean>,
    onOpenVideo: (Video) -> Unit = {},
    onOpenRecipe: (VideoRecipePlaybackRequest) -> Unit = {},
    onOpenLive: (LiveChannel) -> Unit = {},
) {
    var fullscreen by fullscreenState
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    RecipeFullscreenEffect(lockLandscape = fullscreen, hideBars = landscape)
    BackHandler(enabled = fullscreen) { fullscreen = false }
    // Fork: a live channel's badge just says live; the source is named under the picture.
    val badgeLabel =
        info.format
            .liveRecipeLabelRes()
            ?.takeUnless { info.isLive }
            ?.let { stringResource(it) }
            ?: stringResource(R.string.player_live_label)
    val currentQualities by rememberUpdatedState(qualities)
    val currentQuality by rememberUpdatedState(quality)
    val currentLabel by rememberUpdatedState(badgeLabel)
    val currentInfo by rememberUpdatedState(info)
    val currentBack by rememberUpdatedState(onBack)
    // Fork: one picture moved between the upright and sideways layouts, so turning the phone or going
    // fullscreen keeps the video's surface and controls instead of building a new player view (D1 V-D).
    val video =
        remember(player, viewModel) {
            movableContentOf { modifier: Modifier ->
                LiveStreamVideo(
                    player = player,
                    qualities = currentQualities,
                    quality = currentQuality,
                    onQuality = viewModel::selectQuality,
                    onPause = viewModel::pauseByUser,
                    onPlay = viewModel::playByUser,
                    onBack = { if (fullscreen) fullscreen = false else currentBack() },
                    modifier = modifier,
                    label = currentLabel,
                    isLive = currentInfo.isLive,
                    onSkip = viewModel::skipBy,
                    onSeekTo = viewModel::seekTo,
                    fullscreen = fullscreen,
                    onToggleFullscreen = { fullscreen = !fullscreen },
                )
            }
        }
    if (landscape) {
        video(Modifier.fillMaxSize())
    } else {
        Column(Modifier.fillMaxSize()) {
            video(Modifier.fillMaxWidth().aspectRatio(VIDEO_ASPECT))
            RecipeHeader(info)
            if (info.isLive) {
                LiveChannelList(info, onOpenVideo, onOpenRecipe, Modifier.fillMaxWidth().weight(1f), onOpenLive = onOpenLive)
            }
        }
    }
}

@Composable
private fun RecipeHeader(info: LiveRecipeInfo) {
    val formatLabel = info.format.liveRecipeLabelRes()?.let { stringResource(it) }
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                info.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (info.channelName.isNotBlank()) {
                Text(
                    info.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val details =
                listOfNotNull(
                    formatLabel,
                    stringResource(R.string.video_origin_original_provider),
                ).joinToString(" · ")
            Text(
                details,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val VIDEO_ASPECT = 16f / 9f
