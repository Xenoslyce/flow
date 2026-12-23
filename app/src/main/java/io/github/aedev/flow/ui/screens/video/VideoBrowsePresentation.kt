/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogGroup
import io.github.aedev.flow.data.video.browse.VideoCatalogGrouping
import io.github.aedev.flow.data.video.browse.VideoCatalogIdentity
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoRecipeInput

internal sealed interface VideoBrowsePlaybackAction {
    data class OpenVideo(
        val video: Video,
    ) : VideoBrowsePlaybackAction

    data class OpenPlaylist(
        val playlistId: String,
    ) : VideoBrowsePlaybackAction

    data class PlayRecipe(
        val recipeId: String,
        val input: VideoRecipeInput,
    ) : VideoBrowsePlaybackAction
}

internal fun groupVideoBrowseEntries(
    entries: List<VideoCatalogEntry>,
    verifiedIdentities: Map<String, VideoCatalogIdentity> = emptyMap(),
): List<VideoCatalogGroup> = VideoCatalogGrouping.group(entries, verifiedIdentities)

internal fun VideoCatalogEntry.browsePlaybackAction(allowRecipePlayback: Boolean = false): VideoBrowsePlaybackAction? {
    if (
        availability == VideoEntryAvailability.UNAVAILABLE ||
        availability == VideoEntryAvailability.UPCOMING
    ) {
        return null
    }
    return when (val target = playback) {
        is VideoCatalogPlayback.YouTubeVideo -> {
            VideoBrowsePlaybackAction.OpenVideo(target.video)
        }

        is VideoCatalogPlayback.YouTubePlaylist -> {
            VideoBrowsePlaybackAction.OpenPlaylist(target.playlistId)
        }

        is VideoCatalogPlayback.AnantPlayRecipeStream -> {
            if (allowRecipePlayback) {
                VideoBrowsePlaybackAction.PlayRecipe(target.recipeId, target.input)
            } else {
                null
            }
        }

        VideoCatalogPlayback.Unavailable -> {
            null
        }
    }
}

internal fun VideoCatalogEntry.visibleAvailability(allowRecipePlayback: Boolean = false): VideoEntryAvailability =
    when {
        availability == VideoEntryAvailability.UPCOMING -> VideoEntryAvailability.UPCOMING
        availability == VideoEntryAvailability.UNAVAILABLE -> VideoEntryAvailability.UNAVAILABLE
        browsePlaybackAction(allowRecipePlayback) != null -> availability
        else -> VideoEntryAvailability.UNAVAILABLE
    }

internal fun VideoCatalogGroup.selectionFor(selectionKey: String?): VideoCatalogEntry =
    selections.firstOrNull { it.key == selectionKey } ?: primary

internal fun VideoCatalogGroup.stableListKey(index: Int): String = key.ifBlank { "unkeyed:$index:${primary.key}" }

@Composable
internal fun videoSelectionLabel(
    entry: VideoCatalogEntry,
    allowRecipePlayback: Boolean = false,
): String {
    val channel = entry.channelName.takeIf(String::isNotBlank)
    val origin = optionalEntryText(entry.origin.labelRes())
    val availability = optionalEntryText(entry.visibleAvailability(allowRecipePlayback).labelRes())
    val format = optionalEntryText(entry.format.labelRes())
    return listOfNotNull(channel, origin, availability, format)
        .joinToString(" · ")
        .ifBlank { entry.title }
}

@Composable
internal fun videoGroupSupportingText(
    entry: VideoCatalogEntry,
    identity: VideoCatalogIdentity?,
    availability: VideoEntryAvailability = entry.visibleAvailability(),
): String {
    val availabilityText = stringResource(availability.labelRes())
    val format = optionalEntryText(entry.format.labelRes())
    val episode = optionalEpisodeText(identity)
    val origin = optionalEntryText(entry.origin.labelRes())
    val note = optionalEntryText(entry.note?.labelRes())
    return listOfNotNull(availabilityText, format, episode, origin, note).joinToString(" · ")
}

@Composable
private fun optionalEpisodeText(identity: VideoCatalogIdentity?): String? =
    when {
        identity == null -> {
            null
        }

        identity.seasonNumber != null && identity.episodeNumber != null -> {
            stringResource(
                R.string.video_browse_episode_season,
                identity.seasonNumber,
                identity.episodeNumber,
            )
        }

        identity.episodeNumber != null -> {
            stringResource(R.string.video_browse_episode_number, identity.episodeNumber)
        }

        identity.absoluteNumber != null -> {
            stringResource(R.string.video_browse_episode_number, identity.absoluteNumber)
        }

        else -> {
            null
        }
    }

@Composable
private fun optionalEntryText(
    @StringRes res: Int?,
): String? = if (res == null) null else stringResource(res)
