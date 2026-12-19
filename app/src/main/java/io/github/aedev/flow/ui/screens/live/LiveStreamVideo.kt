package io.github.aedev.flow.ui.screens.live

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.aedev.flow.R
import kotlinx.coroutines.delay

/**
 * The stream's picture with Flow's usual black letterbox. A tap shows back, play or pause, and the
 * quality menu for a few seconds. The screen stays on while it plays.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun LiveStreamVideo(
    player: ExoPlayer,
    qualities: List<LiveQuality>,
    quality: LiveQuality?,
    onQuality: (LiveQuality?) -> Unit,
    onPause: () -> Unit,
    onPlay: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    isLive: Boolean = true,
) {
    val badgeText = label ?: stringResource(R.string.player_live_label)
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    var controls by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(controls, menu, playing) {
        if (controls && !menu && playing) {
            delay(CONTROLS_SHOWN_MS)
            controls = false
        }
    }
    Box(
        modifier
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { controls = !controls },
    ) {
        AndroidView(
            factory = { context ->
                (LayoutInflater.from(context).inflate(R.layout.video_player_view, null) as PlayerView).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    keepScreenOn = true
                    this.player = player
                }
            },
            update = { it.player = player },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = Color.White)
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color =
                            if (isLive) {
                                MaterialTheme.colorScheme.onError
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isLive) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    },
                                ).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Box(Modifier.weight(1f))
                    if (qualities.isNotEmpty()) {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.quality), tint = Color.White)
                            }
                            QualityMenu(menu, qualities, quality, onDismiss = { menu = false }) {
                                menu = false
                                onQuality(it)
                            }
                        }
                    }
                }
                FilledTonalIconButton(
                    onClick = {
                        // Intent goes through the ViewModel so lifecycle foregrounding
                        // cannot undo a manual pause (ULTRA-021).
                        if (playing) onPause() else onPlay()
                    },
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Icon(
                        imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(if (playing) R.string.pause else R.string.play),
                    )
                }
            }
        }
    }
}

@Composable
private fun QualityMenu(
    expanded: Boolean,
    qualities: List<LiveQuality>,
    selected: LiveQuality?,
    onDismiss: () -> Unit,
    onPick: (LiveQuality?) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.quality_auto)) },
            onClick = { onPick(null) },
            trailingIcon = { if (selected == null) Icon(Icons.Filled.Check, contentDescription = null) },
        )
        for (item in qualities) {
            DropdownMenuItem(
                text = { Text(qualityLabel(item)) },
                onClick = { onPick(item) },
                trailingIcon = { if (selected == item) Icon(Icons.Filled.Check, contentDescription = null) },
            )
        }
    }
}

/** 1080p60 for a 60 fps rendition, 720p otherwise, as Twitch's own menu names them. */
@Composable
private fun qualityLabel(item: LiveQuality): String =
    if (item.frameRate >= HIGH_FRAME_RATE) {
        stringResource(R.string.live_stream_quality_fps, item.height, item.frameRate)
    } else {
        stringResource(R.string.quality_badge_height_template, item.height)
    }

private const val CONTROLS_SHOWN_MS = 3_000L
private const val HIGH_FRAME_RATE = 48
