package io.github.aedev.flow.ui.screens.live

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.live.LiveChannel
import io.github.aedev.flow.data.live.LiveStream
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Fork (Jan 2, Milestone 2 B3, relay #72): the Twitch and Kick channels watched since the app started, newest first, so
 * the channel guide can switch back to one. Kept in memory only: following channels for good would be a new store.
 */
internal object WatchedLiveChannels {
    private const val MAX = 12

    private val watched = MutableStateFlow<List<LiveStream>>(emptyList())
    val channels: StateFlow<List<LiveStream>> = watched.asStateFlow()

    fun add(stream: LiveStream) {
        watched.update { list -> (listOf(stream) + list.filterNot { it.channel == stream.channel }).take(MAX) }
    }
}

/**
 * Fork (Jan 2, Milestone 2 B3): a Twitch or Kick stream's chat, with a Channels tab beside it that lists the other live
 * channels ([LiveChannelList]), so one tap changes channel without backing out to Live TV.
 */
@Composable
internal fun LiveGuidePane(
    current: LiveChannel,
    chat: @Composable (Modifier) -> Unit,
    onOpenLive: (LiveChannel) -> Unit,
    onOpenVideo: (Video) -> Unit,
    onOpenRecipe: (VideoRecipePlaybackRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    var channels by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        PrimaryTabRow(selectedTabIndex = if (channels) 1 else 0) {
            Tab(selected = !channels, onClick = { channels = false }, text = { Text(stringResource(R.string.live_guide_chat)) })
            Tab(selected = channels, onClick = { channels = true }, text = { Text(stringResource(R.string.live_guide_channels)) })
        }
        if (channels) {
            LiveChannelList(null, onOpenVideo, onOpenRecipe, Modifier.weight(1f), currentLive = current, onOpenLive = onOpenLive)
        } else {
            chat(Modifier.weight(1f))
        }
    }
}
