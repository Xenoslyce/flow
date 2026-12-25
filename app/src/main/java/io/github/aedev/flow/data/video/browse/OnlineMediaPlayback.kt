/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.utils.foldForSearch

/** Where a missing playback capability was observed. */
enum class OnlinePlaybackGapSource {
    ONLINE_PROVIDER_PAGE,
    NATIVE_CATALOG,
}

/** Exact reason a provider cannot play the selected online movie or episode. */
enum class OnlinePlaybackGapReason {
    NO_NATIVE_PLAYBACK_ADAPTER,
    EPISODE_SELECTION_REQUIRED,
    EPISODE_TEMPLATE_MISSING,
    EPISODE_NOT_CONFIRMED,
    EPISODE_PAGE_MISSING,
    EPISODE_LOOKUP_FAILED,
    CONTENT_KIND_UNSUPPORTED,
    LIVE_ONLY,
    RIGHTS_REVIEW_REQUIRED,
    CATALOG_UNAVAILABLE,
    TITLE_NOT_MATCHED,
    TITLE_NOT_PLAYABLE,
    CLIP_NOT_FULL_TITLE,
    EPISODE_IDENTITY_MISSING,
    EPISODE_NOT_MATCHED,
    NATIVE_PLAYBACK_UNAVAILABLE,
}

/** Known limits of provider catalog metadata that playback matching cannot verify. */
enum class OnlinePlaybackLimitation {
    RELEASE_YEAR_NOT_IN_PROVIDER_CATALOG,
}

/** One provider capability gap for the selected online title or episode. */
data class OnlineProviderCapabilityGap(
    val providerName: String,
    val reason: OnlinePlaybackGapReason,
    val source: OnlinePlaybackGapSource,
    val providerId: String? = null,
)

/**
 * A native Flow playback adapter that can play the exact selected online movie or episode. The
 * request keeps a typed provider target and verified content id; stream URLs are still resolved
 * only by the existing native live recipe path.
 */
data class OnlinePlaybackCandidate(
    val provider: NativeVideoProvider,
    val record: ProviderCatalogRecord,
    val request: VideoRecipePlaybackRequest,
    val category: VideoBrowseCategory,
)

/** Verified native playback candidates plus every provider capability that is missing. */
data class OnlinePlaybackAssessment(
    val candidates: List<OnlinePlaybackCandidate> = emptyList(),
    val capabilityGaps: List<OnlineProviderCapabilityGap> = emptyList(),
    val limitations: Set<OnlinePlaybackLimitation> = emptySet(),
    val episodePlan: EpisodePlaybackPlan? = null,
    val episodeRequest: VideoRecipePlaybackRequest? = null,
) {
    val hasVerifiedPlayback: Boolean get() = candidates.isNotEmpty() || episodePlan?.isPlayable == true
}

internal data class OnlineNativePlaybackResult(
    val candidates: List<OnlinePlaybackCandidate> = emptyList(),
    val gaps: List<OnlineProviderCapabilityGap> = emptyList(),
    val limitations: Set<OnlinePlaybackLimitation> = emptySet(),
)

internal data class NativePagePlaybackMatch(
    val candidates: List<OnlinePlaybackCandidate>,
    val reason: OnlinePlaybackGapReason? = null,
)

/**
 * Matches a selected online movie or episode against the cached/loaded native provider catalogs.
 * Only exact normalized identity and currently playable records produce candidates; provider
 * catalogs have no release-year field, so year matching is reported as a limitation instead of
 * being guessed.
 */
internal class OnlineNativePlaybackResolver(
    private val discovery: NativeProviderCatalogDiscovery?,
) {
    suspend fun resolve(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
    ): OnlineNativePlaybackResult {
        val category =
            when (title.kind) {
                OnlineMediaKind.MOVIE -> VideoBrowseCategory.MOVIES
                OnlineMediaKind.SERIES -> VideoBrowseCategory.TV_SERIES
            }
        val limitations =
            if (title.year != null) {
                setOf(OnlinePlaybackLimitation.RELEASE_YEAR_NOT_IN_PROVIDER_CATALOG)
            } else {
                emptySet()
            }
        val gaps = ArrayList<OnlineProviderCapabilityGap>()
        val providers = NativeVideoProvider.allProviders
        val relevant = ArrayList<NativeVideoProvider>()
        for (provider in providers) {
            if (category !in provider.categories) {
                gaps +=
                    nativeGap(
                        provider = provider,
                        reason =
                            if (provider.liveOnly) {
                                OnlinePlaybackGapReason.LIVE_ONLY
                            } else {
                                OnlinePlaybackGapReason.CONTENT_KIND_UNSUPPORTED
                            },
                    )
            } else if (!provider.liveOnly) {
                relevant += provider
            }
        }
        if (discovery == null) {
            gaps +=
                OnlineProviderCapabilityGap(
                    providerName = "",
                    reason = OnlinePlaybackGapReason.NATIVE_PLAYBACK_UNAVAILABLE,
                    source = OnlinePlaybackGapSource.NATIVE_CATALOG,
                )
            return OnlineNativePlaybackResult(gaps = gaps, limitations = limitations)
        }
        val loadable = ArrayList<NativeVideoProvider>()
        for (provider in relevant) {
            when {
                provider.rightsReviewRequired -> {
                    gaps += nativeGap(provider, OnlinePlaybackGapReason.RIGHTS_REVIEW_REQUIRED)
                }

                title.kind == OnlineMediaKind.SERIES && episode == null -> {
                    gaps += nativeGap(provider, OnlinePlaybackGapReason.EPISODE_SELECTION_REQUIRED)
                }

                else -> {
                    loadable += provider
                }
            }
        }
        if (loadable.isEmpty()) {
            return OnlineNativePlaybackResult(gaps = gaps, limitations = limitations)
        }
        val results = discovery.discoverAll(loadable)
        val candidates = ArrayList<OnlinePlaybackCandidate>()
        for (provider in loadable) {
            val page = (results[provider] as? NativeCatalogResult.Loaded)?.page
            if (page == null) {
                gaps += nativeGap(provider, OnlinePlaybackGapReason.CATALOG_UNAVAILABLE)
                continue
            }
            val matched = matchNativePlaybackPage(title, episode, provider, page)
            candidates += matched.candidates
            if (matched.candidates.isEmpty()) {
                gaps += nativeGap(provider, matched.reason ?: OnlinePlaybackGapReason.TITLE_NOT_MATCHED)
            }
        }
        return OnlineNativePlaybackResult(
            candidates = candidates,
            gaps = gaps,
            limitations = limitations,
        )
    }

    private fun nativeGap(
        provider: NativeVideoProvider,
        reason: OnlinePlaybackGapReason,
    ): OnlineProviderCapabilityGap =
        OnlineProviderCapabilityGap(
            providerName = provider.displayName,
            reason = reason,
            source = OnlinePlaybackGapSource.NATIVE_CATALOG,
            providerId = provider.recipeId,
        )
}

internal fun matchNativePlaybackPage(
    title: OnlineTitle,
    episode: OnlineEpisodeRequest?,
    provider: NativeVideoProvider,
    page: NativeCatalogPage,
): NativePagePlaybackMatch {
    val category =
        when (title.kind) {
            OnlineMediaKind.MOVIE -> VideoBrowseCategory.MOVIES
            OnlineMediaKind.SERIES -> VideoBrowseCategory.TV_SERIES
        }
    if (provider.liveOnly) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.LIVE_ONLY)
    }
    if (provider.rightsReviewRequired) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.RIGHTS_REVIEW_REQUIRED)
    }
    if (page.provider != provider || category !in provider.categories) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.CONTENT_KIND_UNSUPPORTED)
    }
    return when (title.kind) {
        OnlineMediaKind.MOVIE -> matchMovie(title, provider, category, page)
        OnlineMediaKind.SERIES -> matchEpisode(title, episode, provider, category, page)
    }
}

private fun matchMovie(
    title: OnlineTitle,
    provider: NativeVideoProvider,
    category: VideoBrowseCategory,
    page: NativeCatalogPage,
): NativePagePlaybackMatch {
    val exact =
        page.records.filter { record ->
            record.recipeId == provider.recipeId &&
                identityMatches(record, title.title)
        }
    val films = exact.filter { record -> record.kind == ProviderMediaKind.FILM }
    val candidates =
        films.filter { it.isPlayable }.mapNotNull { record ->
            candidateFor(provider, record, category)
        }
    return when {
        candidates.isNotEmpty() -> {
            NativePagePlaybackMatch(candidates)
        }

        films.isNotEmpty() -> {
            NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.TITLE_NOT_PLAYABLE)
        }

        exact.any { record -> record.kind == ProviderMediaKind.CLIP } -> {
            NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.CLIP_NOT_FULL_TITLE)
        }

        else -> {
            NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.TITLE_NOT_MATCHED)
        }
    }
}

private fun matchEpisode(
    title: OnlineTitle,
    episode: OnlineEpisodeRequest?,
    provider: NativeVideoProvider,
    category: VideoBrowseCategory,
    page: NativeCatalogPage,
): NativePagePlaybackMatch {
    if (episode == null) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.EPISODE_SELECTION_REQUIRED)
    }
    val seriesMatches =
        page.records.filter { record ->
            record.recipeId == provider.recipeId &&
                record.kind == ProviderMediaKind.EPISODE &&
                record.showTitle?.let { identityMatches(recordTitle = it, query = title.title) } == true
        }
    if (seriesMatches.isEmpty()) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.TITLE_NOT_MATCHED)
    }
    val identified =
        seriesMatches.filter { record ->
            record.seasonNumber != null && record.episodeNumber != null
        }
    if (identified.isEmpty()) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.EPISODE_IDENTITY_MISSING)
    }
    val requested =
        identified.filter { record ->
            record.seasonNumber == episode.season && record.episodeNumber == episode.episode
        }
    if (requested.isEmpty()) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.EPISODE_NOT_MATCHED)
    }
    val episodeTitle =
        title.episodes
            .firstOrNull { meta -> meta.season == episode.season && meta.episode == episode.episode }
            ?.title
    val titled =
        if (episodeTitle.isNullOrBlank()) {
            requested
        } else {
            requested.filter { record -> identityMatches(record, episodeTitle) }
        }
    if (titled.isEmpty()) {
        return NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.EPISODE_NOT_MATCHED)
    }
    val candidates =
        titled.filter { it.isPlayable }.mapNotNull { record ->
            candidateFor(provider, record, category)
        }
    return if (candidates.isNotEmpty()) {
        NativePagePlaybackMatch(candidates)
    } else {
        NativePagePlaybackMatch(emptyList(), OnlinePlaybackGapReason.TITLE_NOT_PLAYABLE)
    }
}

private fun candidateFor(
    provider: NativeVideoProvider,
    record: ProviderCatalogRecord,
    category: VideoBrowseCategory,
): OnlinePlaybackCandidate? {
    if (!record.isPlayable || record.recipeId != provider.recipeId) return null
    if (provider.liveOnly || provider.rightsReviewRequired) return null
    if (!isSafeNativeTargetId(record.stableId) || !isSafeNativeExpectedContentId(record.providerContentId)) {
        return null
    }
    val input = VideoRecipeInput.Title(category = category, titleId = record.stableId)
    if (!NativeVideoProviderRegistry.supports(provider, input)) return null
    val request =
        VideoRecipePlaybackRequest(
            recipeId = provider.recipeId,
            input = input,
            expectedContentId = record.providerContentId,
        )
    return OnlinePlaybackCandidate(
        provider = provider,
        record = record,
        request = request,
        category = category,
    )
}

private fun identityMatches(
    record: ProviderCatalogRecord,
    query: String,
): Boolean = identityMatches(recordTitle = record.title, query = query, aliases = record.aliases)

private fun identityMatches(
    recordTitle: String,
    query: String,
    aliases: List<String> = emptyList(),
): Boolean {
    val normalizedQuery = normalizePlaybackIdentity(query)
    if (normalizedQuery.isEmpty()) return false
    return (listOf(recordTitle) + aliases).any { candidate ->
        normalizePlaybackIdentity(candidate) == normalizedQuery
    }
}

/**
 * Folds case/diacritics, drops apostrophes and periods, and collapses any other punctuation or
 * whitespace run into one space. `A.L.F.` and `ALF` compare equal while spaced initials keep their
 * word boundaries and full titles still require every word.
 */
internal fun normalizePlaybackIdentity(raw: String): String {
    val folded = raw.foldForSearch()
    val result = StringBuilder(folded.length)
    for (character in folded) {
        when {
            character == '\'' || character == '\u2019' || character == '.' -> {
                Unit
            }

            character.isLetterOrDigit() -> {
                result.append(character)
            }

            else -> {
                if (result.isNotEmpty() && result[result.length - 1] != ' ') {
                    result.append(' ')
                }
            }
        }
    }
    return result.toString().trim()
}

/**
 * Capability gaps for the probed provider pages. [adaptedProviderIds] are the providers with an
 * implemented native episode adapter (their playback verdict comes from the episode plan's
 * provider tier, so the no-adapter gap never applies to them), and [tierProviderIds] are the
 * providers whose adapter actually ran for this selection (they therefore have an adapter, and
 * the tier outcome supersedes the page-template evidence gaps for them).
 */
internal fun ProviderNativeTierResult.implementedProviderIds(): Set<String> =
    adapters.filter { it.implemented }.map { it.providerId }.toSet()

internal fun onlineProviderCapabilityGaps(
    title: OnlineTitle,
    episode: OnlineEpisodeRequest?,
    result: OnlineProviderDiscoveryResult,
    adaptedProviderIds: Set<String> = emptySet(),
    tierProviderIds: Set<String> = emptySet(),
): List<OnlineProviderCapabilityGap> {
    val gaps = ArrayList<OnlineProviderCapabilityGap>()
    for (match in result.providers) {
        if (match.providerId !in adaptedProviderIds && match.providerId !in tierProviderIds) {
            gaps +=
                OnlineProviderCapabilityGap(
                    providerName = match.providerName,
                    reason = OnlinePlaybackGapReason.NO_NATIVE_PLAYBACK_ADAPTER,
                    source = OnlinePlaybackGapSource.ONLINE_PROVIDER_PAGE,
                    providerId = match.providerId,
                )
        }
        if (title.kind == OnlineMediaKind.SERIES && episode != null && match.providerId !in tierProviderIds) {
            val reason =
                when (match.episode?.status) {
                    EpisodeMatchStatus.UNSUPPORTED -> OnlinePlaybackGapReason.EPISODE_TEMPLATE_MISSING
                    EpisodeMatchStatus.UNVERIFIED_TEMPLATE -> OnlinePlaybackGapReason.EPISODE_NOT_CONFIRMED
                    EpisodeMatchStatus.NOT_FOUND -> OnlinePlaybackGapReason.EPISODE_PAGE_MISSING
                    EpisodeMatchStatus.ERROR -> OnlinePlaybackGapReason.EPISODE_LOOKUP_FAILED
                    EpisodeMatchStatus.CONFIRMED, null -> null
                }
            if (reason != null) {
                gaps +=
                    OnlineProviderCapabilityGap(
                        providerName = match.providerName,
                        reason = reason,
                        source = OnlinePlaybackGapSource.ONLINE_PROVIDER_PAGE,
                        providerId = match.providerId,
                    )
            }
        }
    }
    return gaps
}

internal fun assessOnlinePlayback(
    title: OnlineTitle,
    episode: OnlineEpisodeRequest?,
    providerResult: OnlineProviderDiscoveryResult?,
    native: OnlineNativePlaybackResult,
    adaptedProviderIds: Set<String> = emptySet(),
    tierProviderIds: Set<String> = emptySet(),
): OnlinePlaybackAssessment {
    val gaps = ArrayList<OnlineProviderCapabilityGap>()
    if (providerResult != null) {
        gaps += onlineProviderCapabilityGaps(title, episode, providerResult, adaptedProviderIds, tierProviderIds)
    }
    gaps += native.gaps
    return OnlinePlaybackAssessment(
        candidates = native.candidates,
        capabilityGaps = gaps,
        limitations = native.limitations,
    )
}
