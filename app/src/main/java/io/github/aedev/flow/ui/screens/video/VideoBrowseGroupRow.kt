/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogGroup
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.ui.components.shared.MediaThumbnail
import io.github.aedev.flow.ui.components.shared.MediaThumbnailDefaults
import io.github.aedev.flow.ui.components.shared.VideoStatusBadge

@Composable
internal fun VideoBrowseGroupRow(
    group: VideoCatalogGroup,
    onVideoClick: (Video) -> Unit,
    onPlaylistClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)? = null,
) {
    var selectedKey by rememberSaveable(group.key) { mutableStateOf(group.primary.key) }
    val selected = group.selectionFor(selectedKey)
    val allowRecipePlayback = onRecipePlay != null
    val action = selected.browsePlaybackAction(allowRecipePlayback)
    val availability = selected.visibleAvailability(allowRecipePlayback)
    val onClick: (() -> Unit)? =
        when (action) {
            is VideoBrowsePlaybackAction.OpenVideo -> {
                { onVideoClick(action.video) }
            }

            is VideoBrowsePlaybackAction.OpenPlaylist -> {
                { onPlaylistClick(action.playlistId) }
            }

            is VideoBrowsePlaybackAction.PlayRecipe -> {
                val callback = onRecipePlay
                if (callback == null) {
                    null
                } else {
                    val play: () -> Unit = {
                        callback(VideoRecipePlaybackRequest(action.recipeId, action.input))
                    }
                    play
                }
            }

            null -> {
                null
            }
        }
    val showUnavailableCue =
        !allowRecipePlayback &&
            selected.playback is VideoCatalogPlayback.AnantPlayRecipeStream &&
            selected.availability != VideoEntryAvailability.UNAVAILABLE &&
            selected.availability != VideoEntryAvailability.UPCOMING
    Column(modifier = modifier.fillMaxWidth()) {
        MediaRow(
            title = selected.title,
            subtitle = selected.channelName.takeIf(String::isNotBlank),
            supporting =
                videoGroupSupportingText(
                    entry = selected,
                    identity = group.identity,
                    availability = selected.availability,
                ),
            // Fork: details stay quiet; the chevron already says a row plays.
            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = onClick,
            actions =
                if (showUnavailableCue) {
                    {
                        Text(
                            text = stringResource(R.string.video_browse_availability_unavailable),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    null
                },
            trailing =
                if (onClick != null) {
                    {
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                        )
                    }
                } else {
                    null
                },
            thumbnail = {
                VideoEntryThumbnail(
                    entry = selected,
                    availability = availability,
                )
            },
        )
        if (group.hasMultipleSelections) {
            VideoSourceSelector(
                group = group,
                selected = selected,
                allowRecipePlayback = allowRecipePlayback,
                onSelect = { entry -> selectedKey = entry.key },
            )
        }
    }
}

@Composable
private fun VideoSourceSelector(
    group: VideoCatalogGroup,
    selected: VideoCatalogEntry,
    allowRecipePlayback: Boolean,
    onSelect: (VideoCatalogEntry) -> Unit,
) {
    LazyRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(group.selections, key = VideoCatalogEntry::key) { entry ->
            FlowFilterChip(
                label = videoSelectionLabel(entry, allowRecipePlayback),
                selected = entry.key == selected.key,
                onClick = { onSelect(entry) },
            )
        }
    }
}

@Composable
private fun VideoEntryThumbnail(
    entry: VideoCatalogEntry,
    availability: VideoEntryAvailability,
) {
    val playback = entry.playback
    val showStatus =
        availability == VideoEntryAvailability.LIVE || availability == VideoEntryAvailability.UPCOMING
    val isYouTube =
        playback is VideoCatalogPlayback.YouTubeVideo ||
            playback is VideoCatalogPlayback.YouTubePlaylist
    // An open source's own artwork, when its catalog sent one. Its id is not a YouTube id, so it
    // gets no YouTube fallback image.
    val artwork = entry.thumbnailUrl.takeIf { !isYouTube && it.isNotBlank() }
    MediaThumbnail(
        videoId = if (isYouTube) entry.thumbnailId else "",
        thumbnailUrl = if (isYouTube) entry.thumbnailUrl else artwork,
        durationSeconds = entry.durationSeconds.takeIf { it > 0 && !showStatus },
        placeholder =
            when (playback) {
                is VideoCatalogPlayback.YouTubePlaylist -> {
                    Icons.AutoMirrored.Outlined.PlaylistPlay
                }

                is VideoCatalogPlayback.YouTubeVideo -> {
                    null
                }

                else -> {
                    Icons.Outlined.VideoLibrary
                }
            },
        showImage = isYouTube || artwork != null,
    ) {
        if (showStatus) {
            VideoStatusBadge(
                isLive = availability == VideoEntryAvailability.LIVE,
                isUpcoming = availability == VideoEntryAvailability.UPCOMING,
                durationSeconds = 0,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(MediaThumbnailDefaults.BadgePadding),
            )
        }
    }
}
