/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.live.LiveChannel
import io.github.aedev.flow.data.live.LivePlatform
import io.github.aedev.flow.data.live.LiveStream
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.layout.LocalFlowBottomInsets
import io.github.aedev.flow.ui.screens.video.VideoBrowseGroupRow
import io.github.aedev.flow.ui.screens.video.groupVideoBrowseEntries

/** The Live TV tab's channels that are live, in the tab's order. */
internal fun liveTvChannels(): List<VideoCatalogEntry> {
    val browse = VideoRecipeInput.Browse(category = VideoBrowseCategory.LIVE_TV, query = "")
    return AnantPlayRecipeCatalog
        .recipeIdsFor(VideoBrowseCategory.LIVE_TV)
        .flatMap { recipeId -> AnantPlayRecipeCatalog.entriesFor(recipeId, browse) }
        .filter { it.availability == VideoEntryAvailability.LIVE }
        .distinctBy(VideoCatalogEntry::key)
}

/**
 * The other live channels under a live channel's picture, so one tap switches channel instead of
 * backing out to Live TV and picking again. The rows are the Live TV tab's own. Fork (Jan 2, Milestone 2
 * B3): the Twitch and Kick channels you watched since the app started come first ([WatchedLiveChannels]),
 * and a Twitch or Kick stream shows the same list beside its chat ([LiveGuidePane]).
 */
@Composable
internal fun LiveChannelList(
    current: LiveRecipeInfo?,
    onOpenVideo: (Video) -> Unit,
    onOpenRecipe: (VideoRecipePlaybackRequest) -> Unit,
    modifier: Modifier = Modifier,
    currentLive: LiveChannel? = null,
    onOpenLive: (LiveChannel) -> Unit = {},
) {
    val groups =
        remember(current?.title, current?.channelName) {
            groupVideoBrowseEntries(
                liveTvChannels().filterNot { current != null && it.title == current.title && it.channelName == current.channelName },
            )
        }
    val watchedAll by WatchedLiveChannels.channels.collectAsStateWithLifecycle()
    val watched = watchedAll.filterNot { it.channel == currentLive }
    if (groups.isEmpty() && watched.isEmpty()) {
        Text(
            text = stringResource(R.string.live_guide_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.padding(16.dp),
        )
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 24.dp + LocalFlowBottomInsets.current.contentBottom),
    ) {
        if (watched.isNotEmpty()) {
            item(key = "watched-heading", contentType = "heading") { ListHeading(stringResource(R.string.live_guide_watched)) }
            items(watched, key = { "watched:${it.channel.platform.key}:${it.channel.login}" }, contentType = { "watched" }) { stream ->
                WatchedChannelRow(stream, onClick = { onOpenLive(stream.channel) })
            }
        }
        if (groups.isNotEmpty()) {
            item(key = "heading", contentType = "heading") { ListHeading(stringResource(R.string.live_more_channels)) }
        }
        items(groups, key = { it.key.ifBlank { it.primary.key } }, contentType = { "channel" }) { group ->
            VideoBrowseGroupRow(
                group = group,
                onVideoClick = onOpenVideo,
                onPlaylistClick = {},
                onRecipePlay = onOpenRecipe,
            )
        }
    }
}

@Composable
private fun ListHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

/** A Twitch or Kick channel you watched: its picture, name and site, last seen with its stream title. */
@Composable
private fun WatchedChannelRow(
    stream: LiveStream,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = stream.avatarUrl,
            contentDescription = null,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stream.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val site =
                stringResource(
                    when (stream.channel.platform) {
                        LivePlatform.TWITCH -> R.string.live_stream_twitch
                        LivePlatform.KICK -> R.string.live_stream_kick
                    },
                )
            Text(
                listOfNotNull(stream.title, site).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
