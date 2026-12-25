/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.EpisodePlaybackKind
import io.github.aedev.flow.data.video.browse.EpisodePlaybackPlan
import io.github.aedev.flow.data.video.browse.EpisodePlaybackSourceKind
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlinePlaybackCandidate
import io.github.aedev.flow.data.video.browse.OnlineProviderCapabilityGap
import io.github.aedev.flow.data.video.browse.ResolvedEpisodePlayback
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.ui.components.shared.FlowActionButton

@Composable
internal fun OnlinePlaybackSection(
    playback: OnlinePlaybackAssessment,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onVideoClick: ((Video) -> Unit)? = null,
    hasProviderEvidence: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val episodePlan = playback.episodePlan
    val resolved = episodePlan?.playable
    val planActionable =
        resolved != null &&
            resolvedPlaybackActionable(
                resolved = resolved,
                request = playback.episodeRequest,
                onRecipePlay = onRecipePlay,
                onVideoClick = onVideoClick,
            )
    val primaryCandidateIndex = if (planActionable) -1 else 0
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.video_browse_online_playback_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!playback.hasVerifiedPlayback && hasProviderEvidence) {
            Text(
                text = stringResource(R.string.video_browse_online_playback_unresolved),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (playback.candidates.isEmpty() && episodePlan?.isPlayable != true) {
            Text(
                text = stringResource(R.string.video_browse_online_playback_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (resolved != null) {
                OnlineEpisodePlayableRow(
                    resolved = resolved,
                    request = playback.episodeRequest,
                    onRecipePlay = onRecipePlay,
                    onVideoClick = onVideoClick,
                )
            }
            playback.candidates.forEachIndexed { index, candidate ->
                OnlinePlaybackCandidateRow(
                    candidate = candidate,
                    primary = index == primaryCandidateIndex,
                    onRecipePlay = onRecipePlay,
                )
            }
            episodePlan?.let { plan -> OnlineEpisodePlanChecks(plan) }
        }
        playback.limitations.forEach { limitation ->
            Text(
                text = stringResource(limitation.labelRes()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (playback.capabilityGaps.isNotEmpty()) {
            Text(
                text = stringResource(R.string.video_browse_online_capabilities_header),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
            playback.capabilityGaps.forEach { gap ->
                OnlineCapabilityGapRow(gap)
            }
        }
    }
}

private fun resolvedPlaybackActionable(
    resolved: ResolvedEpisodePlayback,
    request: VideoRecipePlaybackRequest?,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onVideoClick: ((Video) -> Unit)?,
): Boolean =
    when (resolved.playbackKind) {
        EpisodePlaybackKind.HLS_MASTER -> request != null && onRecipePlay != null
        EpisodePlaybackKind.YOUTUBE_WATCH -> resolved.videoId != null && onVideoClick != null
    }

@Composable
private fun OnlineEpisodePlayableRow(
    resolved: ResolvedEpisodePlayback,
    request: VideoRecipePlaybackRequest?,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onVideoClick: ((Video) -> Unit)?,
) {
    val recipePlay = onRecipePlay
    val videoClick = onVideoClick
    val playAction: (() -> Unit)? =
        when (resolved.playbackKind) {
            EpisodePlaybackKind.HLS_MASTER -> {
                if (request != null && recipePlay != null) {
                    { recipePlay(request) }
                } else {
                    null
                }
            }

            EpisodePlaybackKind.YOUTUBE_WATCH -> {
                val videoId = resolved.videoId
                if (videoId != null && videoClick != null) {
                    {
                        videoClick(
                            Video(
                                id = videoId,
                                title = resolved.title,
                                channelName = resolved.attribution,
                                channelId = resolved.attributionId,
                                thumbnailUrl = "",
                                duration = resolved.durationSeconds,
                                viewCount = 0,
                                uploadDate = "",
                            ),
                        )
                    }
                } else {
                    null
                }
            }
        }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = resolved.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text =
                        stringResource(
                            when (resolved.source) {
                                EpisodePlaybackSourceKind.PROVIDER_NATIVE -> {
                                    R.string.video_browse_online_episode_source_provider
                                }

                                EpisodePlaybackSourceKind.OFFICIAL_FALLBACK -> {
                                    R.string.video_browse_online_episode_source_official
                                }
                            },
                            resolved.attribution,
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.video_browse_online_provider_evidence, resolved.evidence),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (playAction != null) {
                FlowActionButton(
                    text = stringResource(R.string.play),
                    onClick = playAction,
                    leading = Icons.Rounded.PlayArrow,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun OnlineEpisodePlanChecks(plan: EpisodePlaybackPlan) {
    if (plan.providerNative.adapters.isNotEmpty()) {
        Text(
            text = stringResource(R.string.video_browse_online_episode_tier_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 2.dp),
        )
        plan.providerNative.adapters.forEach { state ->
            OnlineEpisodeTierRow(
                providerName = state.providerName,
                label =
                    stringResource(
                        when (val outcome = state.resolution?.outcome) {
                            null -> R.string.video_browse_online_episode_outcome_no_adapter
                            else -> outcome.labelRes()
                        },
                    ),
            )
        }
    }
    plan.officialFallback?.let { fallback ->
        Text(
            text = stringResource(R.string.video_browse_online_episode_fallback_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 2.dp),
        )
        OnlineEpisodeTierRow(
            providerName = stringResource(R.string.video_browse_online_episode_fallback_name),
            label = stringResource(fallback.status.labelRes()),
        )
    }
}

@Composable
private fun OnlineEpisodeTierRow(
    providerName: String,
    label: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = providerName,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OnlinePlaybackCandidateRow(
    candidate: OnlinePlaybackCandidate,
    primary: Boolean,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
) {
    val providerName = candidate.provider.displayName
    val recipePlay = onRecipePlay
    val playAction: (() -> Unit)? =
        if (recipePlay != null) {
            { recipePlay(candidate.request) }
        } else {
            null
        }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = providerName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                candidate.record.format.labelRes()?.let { formatRes ->
                    Text(
                        text = stringResource(formatRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (playAction != null) {
                if (primary) {
                    FlowActionButton(
                        text = stringResource(R.string.play),
                        onClick = playAction,
                        leading = Icons.Rounded.PlayArrow,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    TextButton(onClick = playAction) {
                        Text(stringResource(R.string.video_browse_online_play_from, providerName))
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineCapabilityGapRow(gap: OnlineProviderCapabilityGap) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        if (gap.providerName.isNotBlank()) {
            Text(
                text = gap.providerName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = stringResource(gap.reason.labelRes()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
