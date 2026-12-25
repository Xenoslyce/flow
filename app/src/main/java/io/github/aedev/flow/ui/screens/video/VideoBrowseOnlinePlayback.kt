/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.EpisodePlaybackKind
import io.github.aedev.flow.data.video.browse.EpisodePlaybackPlan
import io.github.aedev.flow.data.video.browse.EpisodePlaybackSourceKind
import io.github.aedev.flow.data.video.browse.OfficialEpisodeStatus
import io.github.aedev.flow.data.video.browse.OnlinePlaybackAssessment
import io.github.aedev.flow.data.video.browse.OnlinePlaybackCandidate
import io.github.aedev.flow.data.video.browse.OnlineProviderCapabilityGap
import io.github.aedev.flow.data.video.browse.ProviderAdapterOutcome
import io.github.aedev.flow.data.video.browse.ResolvedEpisodePlayback
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest

@Composable
internal fun OnlinePlaybackSection(
    playback: OnlinePlaybackAssessment,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onVideoClick: ((Video) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.video_browse_online_playback_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        val episodePlan = playback.episodePlan
        if (playback.candidates.isEmpty() && episodePlan?.isPlayable != true) {
            Text(
                text = stringResource(R.string.video_browse_online_playback_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            playback.candidates.forEach { candidate ->
                OnlinePlaybackCandidateRow(
                    candidate = candidate,
                    onRecipePlay = onRecipePlay,
                )
            }
            episodePlan?.let { plan -> OnlineEpisodePlanSection(playback, plan, onRecipePlay, onVideoClick) }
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

/** The selected episode's plan: the playable outcome, then each tier's own verdicts. */
@Composable
private fun OnlineEpisodePlanSection(
    playback: OnlinePlaybackAssessment,
    plan: EpisodePlaybackPlan,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onVideoClick: ((Video) -> Unit)?,
) {
    val resolved = plan.playable
    if (resolved != null) {
        OnlineEpisodePlayableRow(resolved, playback.episodeRequest, onRecipePlay, onVideoClick)
    }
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
private fun OnlineEpisodePlayableRow(
    resolved: ResolvedEpisodePlayback,
    request: VideoRecipePlaybackRequest?,
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
    onVideoClick: ((Video) -> Unit)?,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = resolved.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text =
                        stringResource(
                            when (resolved.source) {
                                EpisodePlaybackSourceKind.PROVIDER_NATIVE ->
                                    R.string.video_browse_online_episode_source_provider

                                EpisodePlaybackSourceKind.OFFICIAL_FALLBACK ->
                                    R.string.video_browse_online_episode_source_official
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
            when (resolved.playbackKind) {
                EpisodePlaybackKind.HLS_MASTER ->
                    if (request != null && onRecipePlay != null) {
                        TextButton(onClick = { onRecipePlay(request) }) {
                            Text(stringResource(R.string.play))
                        }
                    }

                EpisodePlaybackKind.YOUTUBE_WATCH ->
                    if (resolved.videoId != null && onVideoClick != null) {
                        val videoId = resolved.videoId
                        TextButton(
                            onClick = {
                                onVideoClick(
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
                            },
                        ) {
                            Text(stringResource(R.string.play))
                        }
                    }
            }
        }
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
    onRecipePlay: ((VideoRecipePlaybackRequest) -> Unit)?,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = candidate.record.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = candidate.provider.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                candidate.record.format.labelRes()?.let { formatRes ->
                    Text(
                        text = stringResource(formatRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onRecipePlay != null) {
                TextButton(onClick = { onRecipePlay(candidate.request) }) {
                    Text(stringResource(R.string.play))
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
