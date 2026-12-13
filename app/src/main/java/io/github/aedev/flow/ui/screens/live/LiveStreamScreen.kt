package io.github.aedev.flow.ui.screens.live

import android.content.Intent
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.live.LiveChannel
import io.github.aedev.flow.data.live.LiveLinks
import io.github.aedev.flow.data.live.LivePlatform
import io.github.aedev.flow.data.live.LiveStream

/**
 * A Twitch or Kick channel opened from a shared or pasted link: the stream on top and its chat below,
 * or side by side when the phone is turned. Nothing here is saved anywhere.
 */
@Composable
fun LiveStreamScreen(
    onBack: () -> Unit,
    viewModel: LiveStreamViewModel = hiltViewModel(),
) {
    val load by viewModel.load.collectAsStateWithLifecycle()
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    val qualities by viewModel.qualities.collectAsStateWithLifecycle()
    val quality by viewModel.quality.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.setInFront(true)
        onStopOrDispose { viewModel.setInFront(false) }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        when (val state = load) {
            LiveLoad.Loading -> {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }

            is LiveLoad.Failed -> {
                LiveFailureView(viewModel.channel, state.reason, onRetry = viewModel::retry, onBack = onBack)
            }

            is LiveLoad.Ready -> {
                val player = viewModel.player ?: return@Box
                val video: @Composable (Modifier) -> Unit = { modifier ->
                    LiveStreamVideo(
                        player,
                        qualities,
                        quality,
                        viewModel::selectQuality,
                        viewModel::pauseByUser,
                        viewModel::playByUser,
                        onBack,
                        modifier,
                    )
                }
                if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    Row(Modifier.fillMaxSize()) {
                        video(Modifier.weight(1f).fillMaxHeight())
                        Column(Modifier.width(SIDE_CHAT_WIDTH.dp).fillMaxHeight()) {
                            ChannelHeader(state.stream)
                            HorizontalDivider()
                            LiveChatPane(chat, Modifier.weight(1f))
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        video(Modifier.fillMaxWidth().aspectRatio(VIDEO_ASPECT))
                        ChannelHeader(state.stream)
                        HorizontalDivider()
                        LiveChatPane(chat, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelHeader(stream: LiveStream) {
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = stream.avatarUrl,
            contentDescription = null,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stream.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            stream.title?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val details =
                listOfNotNull(
                    stream.category,
                    stream.viewerCount?.let { pluralStringResource(R.plurals.live_stream_viewers, it, it) },
                    platformName(stream.channel.platform),
                ).joinToString(" · ")
            Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun LiveFailureView(
    channel: LiveChannel?,
    reason: LiveFailure,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val name = channel?.login.orEmpty()
    val platform = channel?.platform?.let { platformName(it) }.orEmpty()
    val message =
        when (reason) {
            LiveFailure.OFFLINE -> stringResource(R.string.live_stream_offline, name)
            LiveFailure.NOT_FOUND -> stringResource(R.string.live_stream_not_found, name, platform)
            LiveFailure.REFUSED -> stringResource(R.string.live_stream_refused, platform)
            LiveFailure.NETWORK -> stringResource(R.string.live_stream_network)
        }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        if (channel != null) {
            OutlinedButton(onClick = {
                // No browser or app that takes the link is not worth a crash.
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, LiveLinks.webUrl(channel).toUri())) }
            }) { Text(stringResource(R.string.live_stream_open_site, platform)) }
        }
        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
    }
}

@Composable
private fun platformName(platform: LivePlatform): String =
    stringResource(
        when (platform) {
            LivePlatform.TWITCH -> R.string.live_stream_twitch
            LivePlatform.KICK -> R.string.live_stream_kick
        },
    )

private const val VIDEO_ASPECT = 16f / 9f
private const val SIDE_CHAT_WIDTH = 320
