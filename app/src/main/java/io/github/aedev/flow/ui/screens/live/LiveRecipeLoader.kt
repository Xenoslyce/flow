/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.MimeTypes
import io.github.aedev.flow.data.video.browse.EpisodeRouteResolver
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
    suspend fun loadResolvedRecipe(
        request: VideoRecipePlaybackRequest,
        info: LiveRecipeInfo?,
        revision: Int,
        isDiscovered: Boolean,
    ) {
        if (isDiscovered) {
            startDiscoveredRecipe(request, revision)
            return
        }
        val resolution =
            try {
                recipeResolver.resolve(request.recipeId, request.input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                VideoRecipeResolution.Failed(VideoRecipeFailure.NETWORK)
            }
        if (revision != currentRevision()) return
        when (resolution) {
            is VideoRecipeResolution.Ready -> {
                if (!isApprovedRecipePlaybackUrl(request.recipeId, resolution.playlistUrl)) {
                    publishLoad(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
                    return
                }
                if (revision != currentRevision()) return
                try {
                    playRecipe(request.recipeId, resolution.playlistUrl, MimeTypes.APPLICATION_M3U8)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    publishLoad(LiveLoad.Failed(LiveFailure.PLAYBACK, isRecipe = true))
                    return
                }
                if (revision == currentRevision()) publishLoad(LiveLoad.ReadyRecipe(requireNotNull(info)))
            }

            is VideoRecipeResolution.Failed -> {
                publishLoad(LiveLoad.Failed(recipeFailure(resolution.reason), isRecipe = true))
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
        val resolver = episodeRouteResolver
        if (resolver == null) {
            if (revision == currentRevision()) {
                publishLoad(LiveLoad.Failed(LiveFailure.UNAVAILABLE, isRecipe = true))
            }
            return
        }
        val completed =
            try {
                withTimeout(EPISODE_ROUTE_START_TIMEOUT_MS) {
                    resolveAndPlayEpisodeRoute(request, resolver, revision)
                }
                true
            } catch (error: TimeoutCancellationException) {
                false
            }
        if (!completed && revision == currentRevision()) {
            publishLoad(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))
        }
    }

    private suspend fun resolveAndPlayEpisodeRoute(
        request: VideoRecipePlaybackRequest,
        resolver: EpisodeRouteResolver,
        revision: Int,
    ) {
        val resolution =
            try {
                resolver.resolveEpisodeRoute(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ProviderNativeResolution.Failed(e.message ?: e.javaClass.simpleName)
            }
        if (revision != currentRevision()) return
        when (resolution) {
            is ProviderNativeResolution.Resolved -> {
                val episode = resolution.episode
                if (!isApprovedRecipePlaybackUrl(request.recipeId, episode.playbackUrl)) {
                    publishLoad(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
                    return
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
                    playRecipe(request.recipeId, episode.playbackUrl, MimeTypes.APPLICATION_M3U8)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    publishLoad(LiveLoad.Failed(LiveFailure.PLAYBACK, isRecipe = true))
                    return
                }
                if (revision == currentRevision()) publishLoad(LiveLoad.ReadyRecipe(info))
            }

            is ProviderNativeResolution.Missing -> {
                publishLoad(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true))
            }

            is ProviderNativeResolution.Rejected -> {
                publishLoad(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
            }

            is ProviderNativeResolution.Failed -> {
                publishLoad(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))
            }
        }
    }

    suspend fun startNativeRecipe(
        request: VideoRecipePlaybackRequest,
        provider: NativeVideoProvider,
        revision: Int,
    ) {
        val discovery = nativeDiscovery
        val expected = request.expectedContentId
        if (
            discovery == null ||
            expected == null ||
            provider.rightsReviewRequired ||
            !NativeVideoProviderRegistry.supports(provider, request.input)
        ) {
            if (revision == currentRevision()) {
                val failure =
                    if (provider.rightsReviewRequired) {
                        LiveFailure.RIGHTS_REVIEW_REQUIRED
                    } else {
                        LiveFailure.UNAVAILABLE
                    }
                publishLoad(LiveLoad.Failed(failure, isRecipe = true))
            }
            return
        }
        val completed =
            try {
                withTimeout(nativeStartTimeoutMs(provider)) {
                    resolveAndPlayNativeRecipe(request, provider, revision, discovery, expected)
                }
                true
            } catch (error: TimeoutCancellationException) {
                false
            }
        if (!completed && revision == currentRevision()) {
            publishLoad(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))
        }
    }

    private suspend fun resolveAndPlayNativeRecipe(
        request: VideoRecipePlaybackRequest,
        provider: NativeVideoProvider,
        revision: Int,
        discovery: NativeProviderCatalogDiscovery,
        expected: String,
    ) {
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
        if (revision != currentRevision()) return
        when (revalidation) {
            is NativeCatalogRevalidation.Failed -> {
                publishLoad(
                    LiveLoad.Failed(
                        nativeFailure(provider, nativeRevalidationFailure(revalidation.reason)),
                        isRecipe = true,
                    ),
                )
            }

            is NativeCatalogRevalidation.Verified -> {
                val record = revalidation.record
                if (
                    record.recipeId != request.recipeId ||
                    record.providerContentId != expected ||
                    !record.isPlayable
                ) {
                    publishLoad(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
                    return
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
                if (revision != currentRevision()) return
                when (resolution) {
                    is NativePlaybackResolution.Failed -> {
                        publishLoad(
                            LiveLoad.Failed(
                                nativeFailure(provider, nativePlaybackFailure(resolution.reason)),
                                isRecipe = true,
                            ),
                        )
                    }

                    is NativePlaybackResolution.Ready -> {
                        if (
                            resolution.provider != provider ||
                            resolution.input != request.input ||
                            resolution.format !in provider.formats ||
                            !isApprovedRecipePlaybackUrl(request.recipeId, resolution.mediaUrl)
                        ) {
                            publishLoad(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
                            return
                        }
                        if (revision != currentRevision()) return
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
                            publishLoad(LiveLoad.Failed(LiveFailure.PLAYBACK, isRecipe = true))
                            return
                        }
                        if (revision == currentRevision()) publishLoad(LiveLoad.ReadyRecipe(info))
                    }
                }
            }
        }
    }

    private suspend fun startDiscoveredRecipe(
        request: VideoRecipePlaybackRequest,
        revision: Int,
    ) {
        val discovery = catalogDiscovery
        val expected = request.expectedContentId
        val input = request.input as? VideoRecipeInput.Title
        if (discovery == null || expected == null || input == null) {
            if (revision == currentRevision()) {
                publishLoad(LiveLoad.Failed(LiveFailure.UNAVAILABLE, isRecipe = true))
            }
            return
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
        if (revision != currentRevision()) return
        when (revalidation) {
            is ProviderCatalogRevalidation.Failed -> {
                publishLoad(LiveLoad.Failed(discoveryFailure(revalidation.reason), isRecipe = true))
            }

            is ProviderCatalogRevalidation.Verified -> {
                val record = revalidation.record
                if (
                    !record.isVerifiedPlayableRedBullRecord() ||
                    record.recipeId != request.recipeId ||
                    record.stableId != input.titleId ||
                    record.providerContentId != expected
                ) {
                    publishLoad(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
                    return
                }
                if (!isApprovedRecipePlaybackUrl(request.recipeId, revalidation.manifestUrl)) {
                    publishLoad(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
                    return
                }
                if (revision != currentRevision()) return
                val discoveredInfo =
                    LiveRecipeInfo(
                        title = record.title,
                        channelName = record.channelName,
                        format = record.format,
                        availability = record.availability,
                    )
                publishRecipe(discoveredInfo)
                try {
                    playRecipe(request.recipeId, revalidation.manifestUrl, MimeTypes.APPLICATION_M3U8)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    publishLoad(LiveLoad.Failed(LiveFailure.PLAYBACK, isRecipe = true))
                    return
                }
                if (revision == currentRevision()) publishLoad(LiveLoad.ReadyRecipe(discoveredInfo))
            }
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
                    NativeVideoProvider.DVIDS, NativeVideoProvider.TOKYVIDEO -> 1
                    else -> 0
                }
            return NATIVE_RECIPE_START_TIMEOUT_MS + extraSteps * NATIVE_RECIPE_EXTRA_STEP_MS
        }
    }
}
