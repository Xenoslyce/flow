/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import io.github.aedev.flow.data.video.browse.EpisodeRouteResolver
import io.github.aedev.flow.data.video.browse.MAX_VERIFIED_PLAYBACK_ATTEMPTS
import io.github.aedev.flow.data.video.browse.NativeCatalogRevalidation
import io.github.aedev.flow.data.video.browse.NativePlaybackFailure
import io.github.aedev.flow.data.video.browse.NativePlaybackResolution
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeRevalidationFailure
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.OnlineProviderDirectory
import io.github.aedev.flow.data.video.browse.ProviderCatalogRevalidation
import io.github.aedev.flow.data.video.browse.ProviderNativeResolution
import io.github.aedev.flow.data.video.browse.ProviderRevalidationFailure
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoRecipeFailure
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.VideoRecipeResolution
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.isApprovedRecipePlaybackUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

internal class LiveRecipeLoader(
    private val recipeResolver: VideoRecipeResolver,
    private val catalogDiscovery: RedBullCatalogDiscovery?,
    private val nativeDiscovery: NativeProviderCatalogDiscovery?,
    private val episodeRouteResolver: EpisodeRouteResolver?,
    private val currentRevision: () -> Int,
    private val publishLoad: (LiveLoad) -> Unit,
    private val publishRecipe: (LiveRecipeInfo) -> Unit,
    private val playRecipe: (recipeId: String, playlistUrl: String, mimeType: String) -> Unit,
) {
    private sealed interface AttemptOutcome {
        data class Ready(
            val info: LiveRecipeInfo,
        ) : AttemptOutcome

        data class Failed(
            val failure: LiveFailure,
        ) : AttemptOutcome

        data object Stale : AttemptOutcome
    }

    /**
     * Runs a Play tap's verified requests in order, stopping at the first playable stream or a
     * failure that is not a resolution failure. Every attempt revalidates its own typed identity.
     */
    suspend fun loadRecipePlan(
        plans: List<LiveRecipeStartPlan>,
        revision: Int,
        startIndex: Int = 0,
        onPlanReady: (Int) -> Unit = {},
    ) {
        val boundedPlans = plans.take(MAX_VERIFIED_PLAYBACK_ATTEMPTS)
        if (startIndex !in boundedPlans.indices) {
            if (revision == currentRevision()) publishLoad(LiveLoad.Failed(LiveFailure.UNAVAILABLE, isRecipe = true))
            return
        }
        var lastFailure = LiveFailure.UNAVAILABLE
        for (index in startIndex until boundedPlans.size) {
            if (revision != currentRevision()) return
            val outcome = runPlan(boundedPlans[index], revision)
            if (revision != currentRevision()) return
            when (outcome) {
                AttemptOutcome.Stale -> {
                    return
                }

                is AttemptOutcome.Ready -> {
                    onPlanReady(index)
                    publishLoad(LiveLoad.ReadyRecipe(outcome.info))
                    return
                }

                is AttemptOutcome.Failed -> {
                    lastFailure = outcome.failure
                    if (!outcome.failure.isRecoverableRecipeFailure()) {
                        publishLoad(LiveLoad.Failed(outcome.failure, isRecipe = true))
                        return
                    }
                }
            }
        }
        if (revision == currentRevision()) publishLoad(LiveLoad.Failed(lastFailure, isRecipe = true))
    }

    private suspend fun runPlan(
        plan: LiveRecipeStartPlan,
        revision: Int,
    ): AttemptOutcome =
        when (plan) {
            is LiveRecipeStartPlan.Failed -> {
                if (revision == currentRevision()) AttemptOutcome.Failed(plan.failure) else AttemptOutcome.Stale
            }

            is LiveRecipeStartPlan.Native -> {
                attemptNativeRecipe(plan.request, plan.provider, revision)
            }

            is LiveRecipeStartPlan.EpisodeRoute -> {
                attemptEpisodeRouteRecipe(plan.request, revision)
            }

            is LiveRecipeStartPlan.Resolved -> {
                attemptResolvedRecipe(plan.request, plan.info, revision, plan.isDiscovered)
            }
        }

    suspend fun loadResolvedRecipe(
        request: VideoRecipePlaybackRequest,
        info: LiveRecipeInfo?,
        revision: Int,
        isDiscovered: Boolean,
    ) {
        publishOutcome(attemptResolvedRecipe(request, info, revision, isDiscovered), revision)
    }

    private suspend fun attemptResolvedRecipe(
        request: VideoRecipePlaybackRequest,
        info: LiveRecipeInfo?,
        revision: Int,
        isDiscovered: Boolean,
    ): AttemptOutcome {
        if (isDiscovered) return attemptDiscoveredRecipe(request, revision)
        if (revision != currentRevision()) return AttemptOutcome.Stale
        val resolution =
            try {
                recipeResolver.resolve(request.recipeId, request.input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                VideoRecipeResolution.Failed(VideoRecipeFailure.NETWORK)
            }
        if (revision != currentRevision()) return AttemptOutcome.Stale
        return when (resolution) {
            is VideoRecipeResolution.Ready -> {
                if (!isApprovedRecipePlaybackUrl(request.recipeId, resolution.playlistUrl)) {
                    return AttemptOutcome.Failed(LiveFailure.INVALID_RESPONSE)
                }
                if (revision != currentRevision()) return AttemptOutcome.Stale
                try {
                    playRecipe(request.recipeId, resolution.playlistUrl, HLS_WIRE_MIME_TYPE)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return AttemptOutcome.Failed(LiveFailure.PLAYBACK)
                }
                if (revision != currentRevision()) {
                    AttemptOutcome.Stale
                } else {
                    AttemptOutcome.Ready(requireNotNull(info))
                }
            }

            is VideoRecipeResolution.Failed -> {
                AttemptOutcome.Failed(recipeFailure(resolution.reason))
            }
        }
    }

    /**
     * An episode-route request (ArrowTV's b40c00b8 today): the route grant is re-resolved live
     * on tap, identity gates re-run against the episode name the request carries, and only a
     * resolution whose stream URL is inside the recipe's playback allowlist may play.
     */
    suspend fun startEpisodeRouteRecipe(
        request: VideoRecipePlaybackRequest,
        revision: Int,
    ) {
        publishOutcome(attemptEpisodeRouteRecipe(request, revision), revision)
    }

    private suspend fun attemptEpisodeRouteRecipe(
        request: VideoRecipePlaybackRequest,
        revision: Int,
    ): AttemptOutcome {
        val resolver = episodeRouteResolver ?: return failureOrStale(LiveFailure.UNAVAILABLE, revision)
        return try {
            withTimeout(EPISODE_ROUTE_START_TIMEOUT_MS) {
                resolveAndPlayEpisodeRoute(request, resolver, revision)
            }
        } catch (error: TimeoutCancellationException) {
            failureOrStale(LiveFailure.NETWORK, revision)
        }
    }

    private suspend fun resolveAndPlayEpisodeRoute(
        request: VideoRecipePlaybackRequest,
        resolver: EpisodeRouteResolver,
        revision: Int,
    ): AttemptOutcome {
        val resolution =
            try {
                resolver.resolveEpisodeRoute(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ProviderNativeResolution.Failed(e.message ?: e.javaClass.simpleName)
            }
        if (revision != currentRevision()) return AttemptOutcome.Stale
        return when (resolution) {
            is ProviderNativeResolution.Resolved -> {
                val episode = resolution.episode
                if (!isApprovedRecipePlaybackUrl(request.recipeId, episode.playbackUrl)) {
                    return AttemptOutcome.Failed(LiveFailure.INVALID_RESPONSE)
                }
                val input = request.input as? VideoRecipeInput.Episode
                val info =
                    LiveRecipeInfo(
                        title = episode.episodeTitle ?: input?.episodeName ?: episode.providerId,
                        channelName = OnlineProviderDirectory.Default.providerNameFor(episode.providerId) ?: episode.providerId,
                        format = VideoEntryFormat.ORIGINAL_VOD,
                        availability = VideoEntryAvailability.PLAYABLE,
                    )
                publishRecipe(info)
                try {
                    playRecipe(request.recipeId, episode.playbackUrl, HLS_WIRE_MIME_TYPE)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return AttemptOutcome.Failed(LiveFailure.PLAYBACK)
                }
                if (revision != currentRevision()) AttemptOutcome.Stale else AttemptOutcome.Ready(info)
            }

            is ProviderNativeResolution.Missing -> {
                AttemptOutcome.Failed(LiveFailure.NOT_FOUND)
            }

            is ProviderNativeResolution.Rejected -> {
                AttemptOutcome.Failed(LiveFailure.INVALID_RESPONSE)
            }

            is ProviderNativeResolution.Failed -> {
                AttemptOutcome.Failed(LiveFailure.NETWORK)
            }
        }
    }

    suspend fun startNativeRecipe(
        request: VideoRecipePlaybackRequest,
        provider: NativeVideoProvider,
        revision: Int,
    ) {
        publishOutcome(attemptNativeRecipe(request, provider, revision), revision)
    }

    private suspend fun attemptNativeRecipe(
        request: VideoRecipePlaybackRequest,
        provider: NativeVideoProvider,
        revision: Int,
    ): AttemptOutcome {
        val discovery = nativeDiscovery
        val expected = request.expectedContentId
        if (
            discovery == null ||
            expected == null ||
            provider.rightsReviewRequired ||
            !NativeVideoProviderRegistry.supports(provider, request.input)
        ) {
            val failure =
                if (provider.rightsReviewRequired) {
                    LiveFailure.RIGHTS_REVIEW_REQUIRED
                } else {
                    LiveFailure.UNAVAILABLE
                }
            return failureOrStale(failure, revision)
        }
        return try {
            withTimeout(nativeStartTimeoutMs(provider)) {
                resolveAndPlayNativeRecipe(request, provider, revision, discovery, expected)
            }
        } catch (error: TimeoutCancellationException) {
            failureOrStale(LiveFailure.NETWORK, revision)
        }
    }

    private suspend fun resolveAndPlayNativeRecipe(
        request: VideoRecipePlaybackRequest,
        provider: NativeVideoProvider,
        revision: Int,
        discovery: NativeProviderCatalogDiscovery,
        expected: String,
    ): AttemptOutcome {
        val revalidation =
            try {
                discovery.revalidate(
                    recipeId = request.recipeId,
                    input = request.input,
                    expectedContentId = expected,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                NativeCatalogRevalidation.Failed(NativeRevalidationFailure.NETWORK)
            }
        if (revision != currentRevision()) return AttemptOutcome.Stale
        return when (revalidation) {
            is NativeCatalogRevalidation.Failed -> {
                AttemptOutcome.Failed(nativeFailure(provider, nativeRevalidationFailure(revalidation.reason)))
            }

            is NativeCatalogRevalidation.Verified -> {
                val record = revalidation.record
                if (
                    record.recipeId != request.recipeId ||
                    record.providerContentId != expected ||
                    !record.isPlayable
                ) {
                    return AttemptOutcome.Failed(LiveFailure.INVALID_RESPONSE)
                }
                val resolution =
                    try {
                        discovery.resolvePlayback(
                            provider = provider,
                            input = request.input,
                            rightsApproved = false,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        NativePlaybackResolution.Failed(NativePlaybackFailure.NETWORK)
                    }
                if (revision != currentRevision()) return AttemptOutcome.Stale
                when (resolution) {
                    is NativePlaybackResolution.Failed -> {
                        AttemptOutcome.Failed(nativeFailure(provider, nativePlaybackFailure(resolution.reason)))
                    }

                    is NativePlaybackResolution.Ready -> {
                        if (
                            resolution.provider != provider ||
                            resolution.input != request.input ||
                            resolution.format !in provider.formats ||
                            !isApprovedRecipePlaybackUrl(request.recipeId, resolution.mediaUrl)
                        ) {
                            return AttemptOutcome.Failed(LiveFailure.INVALID_RESPONSE)
                        }
                        if (revision != currentRevision()) return AttemptOutcome.Stale
                        val info =
                            LiveRecipeInfo(
                                title = record.title,
                                channelName = record.channelName,
                                format = record.format,
                                availability = record.availability,
                            )
                        publishRecipe(info)
                        try {
                            playRecipe(
                                request.recipeId,
                                resolution.mediaUrl,
                                nativePlaybackMimeType(resolution.format),
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            return AttemptOutcome.Failed(LiveFailure.PLAYBACK)
                        }
                        if (revision != currentRevision()) AttemptOutcome.Stale else AttemptOutcome.Ready(info)
                    }
                }
            }
        }
    }

    private suspend fun attemptDiscoveredRecipe(
        request: VideoRecipePlaybackRequest,
        revision: Int,
    ): AttemptOutcome {
        val discovery = catalogDiscovery
        val expected = request.expectedContentId
        val input = request.input as? VideoRecipeInput.Title
        if (discovery == null || expected == null || input == null) {
            return failureOrStale(LiveFailure.UNAVAILABLE, revision)
        }
        val revalidation =
            try {
                discovery.revalidate(
                    recipeId = request.recipeId,
                    category = input.category,
                    stableId = input.titleId,
                    expectedContentId = expected,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NETWORK)
            }
        if (revision != currentRevision()) return AttemptOutcome.Stale
        return when (revalidation) {
            is ProviderCatalogRevalidation.Failed -> {
                AttemptOutcome.Failed(discoveryFailure(revalidation.reason))
            }

            is ProviderCatalogRevalidation.Verified -> {
                val record = revalidation.record
                if (
                    !record.isVerifiedPlayableRedBullRecord() ||
                    record.recipeId != request.recipeId ||
                    record.stableId != input.titleId ||
                    record.providerContentId != expected
                ) {
                    return AttemptOutcome.Failed(LiveFailure.INVALID_RESPONSE)
                }
                if (!isApprovedRecipePlaybackUrl(request.recipeId, revalidation.manifestUrl)) {
                    return AttemptOutcome.Failed(LiveFailure.INVALID_RESPONSE)
                }
                if (revision != currentRevision()) return AttemptOutcome.Stale
                val discoveredInfo =
                    LiveRecipeInfo(
                        title = record.title,
                        channelName = record.channelName,
                        format = record.format,
                        availability = record.availability,
                    )
                publishRecipe(discoveredInfo)
                try {
                    playRecipe(request.recipeId, revalidation.manifestUrl, HLS_WIRE_MIME_TYPE)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return AttemptOutcome.Failed(LiveFailure.PLAYBACK)
                }
                if (revision != currentRevision()) AttemptOutcome.Stale else AttemptOutcome.Ready(discoveredInfo)
            }
        }
    }

    private fun failureOrStale(
        failure: LiveFailure,
        revision: Int,
    ): AttemptOutcome = if (revision == currentRevision()) AttemptOutcome.Failed(failure) else AttemptOutcome.Stale

    private fun publishOutcome(
        outcome: AttemptOutcome,
        revision: Int,
    ) {
        if (revision != currentRevision()) return
        when (outcome) {
            is AttemptOutcome.Ready -> publishLoad(LiveLoad.ReadyRecipe(outcome.info))
            is AttemptOutcome.Failed -> publishLoad(LiveLoad.Failed(outcome.failure, isRecipe = true))
            AttemptOutcome.Stale -> Unit
        }
    }

    private companion object {
        const val NATIVE_RECIPE_START_TIMEOUT_MS = 12_000L
        const val EPISODE_ROUTE_START_TIMEOUT_MS = 12_000L

        /** Fork: time for each extra page a source reads before its stream, so a slow connection still starts it. */
        const val NATIVE_RECIPE_EXTRA_STEP_MS = 8_000L

        fun nativeStartTimeoutMs(provider: NativeVideoProvider): Long {
            val extraSteps =
                when (provider) {
                    NativeVideoProvider.NFAJ -> 2
                    NativeVideoProvider.DVIDS, NativeVideoProvider.TOKYVIDEO, NativeVideoProvider.NFB -> 1
                    else -> 0
                }
            return NATIVE_RECIPE_START_TIMEOUT_MS + extraSteps * NATIVE_RECIPE_EXTRA_STEP_MS
        }
    }
}
