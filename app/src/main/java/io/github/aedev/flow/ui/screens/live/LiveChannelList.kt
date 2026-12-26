/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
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
 * backing out to Live TV and picking again. The rows are the Live TV tab's own.
 */
@Composable
internal fun LiveChannelList(
    current: LiveRecipeInfo,
    onOpenVideo: (Video) -> Unit,
    onOpenRecipe: (VideoRecipePlaybackRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups =
        remember(current.title, current.channelName) {
            groupVideoBrowseEntries(
                liveTvChannels().filterNot { it.title == current.title && it.channelName == current.channelName },
            )
        }
    if (groups.isEmpty()) return
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 24.dp + LocalFlowBottomInsets.current.contentBottom),
    ) {
        item(key = "heading", contentType = "heading") {
            Text(
                text = stringResource(R.string.live_more_channels),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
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
