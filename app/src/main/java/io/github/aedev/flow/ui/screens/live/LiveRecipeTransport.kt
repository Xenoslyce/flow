/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.MediaSeekBar
import io.github.aedev.flow.ui.theme.PlayerScrimContent
import io.github.aedev.flow.ui.theme.PlayerScrimEdgeGradient
import io.github.aedev.flow.utils.formatDurationMillis
import kotlinx.coroutines.delay

/** Back and forward ten seconds, for a recipe that is a film or a replay rather than live. */
@Composable
internal fun RecipeSkipButton(
    forward: Boolean,
    onSkip: (Long) -> Unit,
) {
    IconButton(onClick = { onSkip(if (forward) LivePlaybackPolicy.SKIP_MS else -LivePlaybackPolicy.SKIP_MS) }) {
        Icon(
            imageVector = if (forward) Icons.Rounded.Forward10 else Icons.Rounded.Replay10,
            contentDescription =
                stringResource(
                    if (forward) R.string.live_recipe_skip_forward else R.string.live_recipe_skip_back,
                ),
            tint = PlayerScrimContent,
        )
    }
}

/** Enter or leave the landscape, bars-hidden picture. */
@Composable
internal fun RecipeFullscreenButton(
    fullscreen: Boolean,
    onToggle: () -> Unit,
) {
    IconButton(onClick = onToggle) {
        Icon(
            imageVector = if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
            contentDescription =
                stringResource(
                    if (fullscreen) R.string.live_recipe_exit_fullscreen else R.string.live_recipe_fullscreen,
                ),
            tint = PlayerScrimContent,
        )
    }
}

/**
 * Elapsed time, a scrubbable bar and the length, along the bottom of a film. The position is read
 * from the player only while this row is shown and the film plays; a drag holds the shown time
 * still and seeks once, on release. [onScrubbing] keeps the controls up while a finger is down.
 */
@Composable
internal fun RecipeSeekRow(
    player: ExoPlayer,
    playing: Boolean,
    onSeekTo: (Long) -> Unit,
    onScrubbing: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var positionMs by remember(player) { mutableLongStateOf(player.currentPosition) }
    var durationMs by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var bufferedMs by remember(player) { mutableLongStateOf(player.bufferedPosition) }
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) {
                    // Seeks, a new duration and pauses land here; the ticker below covers playback.
                    positionMs = player.currentPosition
                    durationMs = player.duration.coerceAtLeast(0L)
                    bufferedMs = player.bufferedPosition
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player, playing, scrubFraction == null) {
        while (playing && scrubFraction == null) {
            positionMs = player.currentPosition
            bufferedMs = player.bufferedPosition
            delay(POSITION_TICK_MS)
        }
    }
    if (durationMs <= 0L) return
    val shownMs = scrubFraction?.let { (it * durationMs).toLong() } ?: positionMs
    Row(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, PlayerScrimEdgeGradient)))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            formatDurationMillis(shownMs),
            style = MaterialTheme.typography.labelMedium,
            color = PlayerScrimContent,
        )
        MediaSeekBar(
            value = { scrubFraction ?: fractionOf(positionMs, durationMs) },
            onValueChange = { fraction ->
                if (scrubFraction == null) onScrubbing(true)
                scrubFraction = fraction.coerceIn(0f, 1f)
            },
            onValueChangeFinished = {
                scrubFraction?.let { onSeekTo((it * durationMs).toLong()) }
                scrubFraction = null
                onScrubbing(false)
            },
            duration = durationMs,
            bufferedValue = fractionOf(bufferedMs, durationMs),
            modifier = Modifier.weight(1f),
        )
        Text(
            formatDurationMillis(durationMs),
            style = MaterialTheme.typography.labelMedium,
            color = PlayerScrimContent,
        )
    }
}

/**
 * While [lockLandscape] holds, turns the phone sideways; while [hideBars] holds, hides the status
 * and navigation bars (a swipe shows them for a moment). Both come back when the flag drops or the
 * screen goes. The orientation returns to unspecified, which is what MainActivity restores too.
 */
@Composable
internal fun RecipeFullscreenEffect(
    lockLandscape: Boolean,
    hideBars: Boolean,
) {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity, lockLandscape) {
        if (lockLandscape) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            if (lockLandscape) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(activity, hideBars) {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (hideBars) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (hideBars) controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private fun fractionOf(
    valueMs: Long,
    durationMs: Long,
): Float = if (durationMs > 0L) (valueMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

private const val POSITION_TICK_MS = 500L
