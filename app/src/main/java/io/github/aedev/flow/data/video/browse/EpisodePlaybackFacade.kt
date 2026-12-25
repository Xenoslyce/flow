/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException

/**
 * Plans episode playback for one selected show, season and episode, without a WebView.
 *
 * Two adapters report separately, each with its own real implementation state:
 *
 * 1. Provider-native tier: every provider that matched the selected episode is looked up in
 *    the [ProviderNativeAdapterRegistry]. The implemented adapter runs first and its result
 *    stands on its own; a provider with no adapter is reported as an implementation gap, not
 *    as a playback claim. The ArrowTV adapter (recipe b40c00b8) is attributed to ArrowTV;
 *    7Movies has no adapter and is never mislabeled.
 *
 * 2. Official fallback: only when no provider adapter resolved, the [OfficialEpisodeResolver]
 *    verifies an official channel upload of the exact episode and attributes it as
 *    [EpisodePlaybackSourceKind.OFFICIAL_FALLBACK]. A missing episode, a rejected candidate
 *    and a failed lookup are distinct verdicts; clips, previews, compilations, lookalike
 *    uploads and any different episode are rejected with recorded reasons. The fallback never
 *    runs before the provider tier, so no YouTube source is offered while a native one holds.
 *
 * When nothing is playable the plan states exactly which tier failed and how, so a missing
 * episode surfaces as missing rather than as a quiet substitution.
 */
class EpisodePlaybackFacade(
    private val http: OnlineHttpClient,
    private val directory: OfficialEpisodeDirectory = OfficialEpisodeDirectory.Default,
    private val nativeAdapters: ProviderNativeAdapterRegistry = ProviderNativeAdapterRegistry.Empty,
) {
    private val officialResolver: OfficialEpisodeResolver = OfficialEpisodeResolver(http, directory)

    /** The provider ids that have an implemented native episode adapter. */
    val adaptedProviderIds: Set<String> get() = nativeAdapters.adaptedProviderIds

    /**
     * Plans playback for one series episode. [matchedProviders] are the providers that matched
     * the episode, as Flow's online provider discovery reports them; only those providers are
     * considered by the provider-native tier.
     */
    suspend fun planEpisodePlayback(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
        matchedProviders: List<OnlineProviderMatch> = emptyList(),
    ): EpisodePlaybackPlan {
        require(title.kind == OnlineMediaKind.SERIES) { "episode playback needs a series title" }
        val providerStates =
            matchedProviders.map { match ->
                val adapter = nativeAdapters.adapterFor(match.providerId)
                val resolution =
                    adapter?.let {
                        try {
                            it.resolveEpisodePlayback(title, episode)
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (error: Exception) {
                            null
                        }
                    }
                ProviderNativeAdapterState(
                    providerId = match.providerId,
                    providerName = match.providerName,
                    adapterName = nativeAdapters.adapterNameFor(match.providerId),
                    resolution = resolution,
                )
            }
        val providerNative = ProviderNativeTierResult(providerStates)
        val providerEpisode = providerNative.resolvedEpisode
        val episodeTitle = title.episodes.firstOrNull { it.season == episode.season && it.episode == episode.episode }?.title

        if (providerEpisode != null) {
            val providerName =
                providerStates.firstOrNull { it.providerId == providerEpisode.providerId }?.providerName
                    ?: providerEpisode.providerId
            return EpisodePlaybackPlan(
                seriesTitle = title.title,
                request = episode,
                episodeTitle = episodeTitle,
                providerNative = providerNative,
                officialFallback = null,
                playable =
                    ResolvedEpisodePlayback(
                        source = EpisodePlaybackSourceKind.PROVIDER_NATIVE,
                        playbackKind = EpisodePlaybackKind.HLS_MASTER,
                        playbackUrl = providerEpisode.playbackUrl,
                        title = providerEpisode.episodeTitle ?: episodeTitle ?: title.title,
                        attribution = providerName,
                        attributionId = providerEpisode.providerId,
                        durationSeconds = providerEpisode.durationSeconds,
                        evidence = providerEpisode.identityEvidence,
                    ),
                unresolvedReason = null,
            )
        }

        val fallback = officialResolver.resolve(title, episode)
        val official = fallback.resolved
        val unresolved =
            if (official != null) {
                null
            } else {
                unresolvedReason(matchedProviders, providerNative, fallback, episode)
            }
        return EpisodePlaybackPlan(
            seriesTitle = title.title,
            request = episode,
            episodeTitle = episodeTitle,
            providerNative = providerNative,
            officialFallback = fallback,
            playable =
                official?.let {
                    ResolvedEpisodePlayback(
                        source = EpisodePlaybackSourceKind.OFFICIAL_FALLBACK,
                        playbackKind = EpisodePlaybackKind.YOUTUBE_WATCH,
                        playbackUrl = it.watchUrl,
                        videoId = it.videoId,
                        title = it.title,
                        attribution = it.channelName,
                        attributionId = it.channelId,
                        durationSeconds = it.durationSeconds,
                        evidence = it.evidence,
                    )
                },
            unresolvedReason = unresolved,
        )
    }

    private fun unresolvedReason(
        matchedProviders: List<OnlineProviderMatch>,
        providerNative: ProviderNativeTierResult,
        fallback: OfficialEpisodeResult,
        episode: OnlineEpisodeRequest,
    ): String {
        val providerPart =
            when {
                matchedProviders.isEmpty() -> {
                    "provider-native tier: no matched providers supplied"
                }

                else -> {
                    val runs =
                        providerNative.adapters
                            .joinToString { state ->
                                "${state.providerName}: " +
                                    (
                                        state.resolution?.let { resolution ->
                                            when (resolution) {
                                                is ProviderNativeResolution.Missing -> "missing episode (${resolution.detail})"
                                                is ProviderNativeResolution.Rejected -> "candidate rejected (${resolution.detail})"
                                                is ProviderNativeResolution.Failed -> "lookup failed (${resolution.detail})"
                                                is ProviderNativeResolution.Resolved -> "resolved"
                                            }
                                        } ?: "no implemented adapter"
                                    )
                            }
                    "provider-native tier [$runs]"
                }
            }
        val fallbackPart =
            when (fallback.status) {
                OfficialEpisodeStatus.MISSING_EPISODE -> {
                    "official fallback: no official candidate for S${episode.season} E${episode.episode}"
                }

                OfficialEpisodeStatus.PROVIDER_REJECTED -> {
                    val reasons =
                        fallback.rejections.map {
                            it.reason.name
                                .lowercase()
                                .replace('_', ' ')
                        }
                    "official fallback: every candidate rejected for S${episode.season} E${episode.episode} " +
                        "(${reasons.distinct().joinToString()})"
                }

                OfficialEpisodeStatus.UNSUPPORTED_SERIES -> {
                    "official fallback: no official channel configuration for the title"
                }

                OfficialEpisodeStatus.ERROR -> {
                    "official fallback: lookup failed (${fallback.failures.firstOrNull()?.message ?: "unreadable response"})"
                }

                OfficialEpisodeStatus.RESOLVED -> {
                    "official fallback: resolved"
                }
            }
        return "$providerPart; $fallbackPart"
    }
}
