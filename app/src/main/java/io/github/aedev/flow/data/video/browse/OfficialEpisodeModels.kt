/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/** Which adapter produced an episode playback outcome. Attribution is always explicit. */
enum class EpisodePlaybackSourceKind {
    /** A native adapter for the selected matching provider. */
    PROVIDER_NATIVE,

    /** The official-episode adapter, used when the provider tier produced nothing playable. */
    OFFICIAL_FALLBACK,
}

/** How a resolved episode is handed to playback. */
enum class EpisodePlaybackKind {
    /** An HLS master playlist resolved live from the provider route. */
    HLS_MASTER,

    /** A watch URL for the app's existing native platform player path. */
    YOUTUBE_WATCH,
}

/**
 * What a native adapter observed for one selected episode. The four kinds stay distinct so a
 * missing episode, a rejected candidate, a failed lookup and an absent implementation are
 * never confused with each other.
 */
enum class ProviderAdapterOutcome {
    /** The adapter resolved playable media for the exact episode. */
    RESOLVED,

    /** The adapter ran and the provider has no such episode. */
    MISSING_EPISODE,

    /** The adapter ran; the candidate was rejected by identity or media validation gates. */
    PROVIDER_REJECTED,

    /** The adapter ran and its lookup failed before a verdict. */
    PLAYBACK_FAILED,
}

/** What one provider-native adapter resolved for the exact requested episode. */
data class ResolvedProviderEpisode(
    val providerId: String,
    val playbackUrl: String,
    val episodeTitle: String?,
    val durationSeconds: Int,
    val identityEvidence: String,
    val expiresInSec: Int?,
)

/** The full result of one adapter run, outcome included. */
sealed interface ProviderNativeResolution {
    val outcome: ProviderAdapterOutcome

    data class Resolved(
        val episode: ResolvedProviderEpisode,
    ) : ProviderNativeResolution {
        override val outcome: ProviderAdapterOutcome get() = ProviderAdapterOutcome.RESOLVED
    }

    data class Missing(
        val detail: String,
    ) : ProviderNativeResolution {
        override val outcome: ProviderAdapterOutcome get() = ProviderAdapterOutcome.MISSING_EPISODE
    }

    data class Rejected(
        val detail: String,
    ) : ProviderNativeResolution {
        override val outcome: ProviderAdapterOutcome get() = ProviderAdapterOutcome.PROVIDER_REJECTED
    }

    data class Failed(
        val detail: String,
    ) : ProviderNativeResolution {
        override val outcome: ProviderAdapterOutcome get() = ProviderAdapterOutcome.PLAYBACK_FAILED
    }
}

/** One matched provider in the provider-native tier, with its exact implementation state. */
data class ProviderNativeAdapterState(
    val providerId: String,
    val providerName: String,
    val adapterName: String?,
    val resolution: ProviderNativeResolution?,
) {
    val implemented: Boolean get() = adapterName != null
}

/** The provider-native tier outcome: per-provider adapter runs, no blanket labels. */
data class ProviderNativeTierResult(
    val adapters: List<ProviderNativeAdapterState>,
) {
    val resolvedEpisode: ResolvedProviderEpisode?
        get() = adapters.firstNotNullOfOrNull { state -> (state.resolution as? ProviderNativeResolution.Resolved)?.episode }
}

/** Verdict of one official-episode resolution request. */
enum class OfficialEpisodeStatus {
    /** One official channel video verified for the exact season and episode. */
    RESOLVED,

    /** The official channels hold no candidate for the requested episode. */
    MISSING_EPISODE,

    /** Candidates existed and every one was rejected by identity, channel or playability gates. */
    PROVIDER_REJECTED,

    /** The catalog title has no official channel configuration. */
    UNSUPPORTED_SERIES,

    /** The lookup failed before any verdict could be read. */
    ERROR,
}

/** Why one official-channel candidate was rejected. Recorded so no rejection is silent. */
enum class OfficialEpisodeRejectionReason {
    CHANNEL_NOT_OFFICIAL,
    PREVIEW_OR_CLIP,
    COMPILATION,
    CONFLICTING_EPISODE_MARKER,
    IDENTITY_UNCONFIRMED,
    DURATION_OUT_OF_BAND,
    UNPLAYABLE,
    LIVE_STREAM,
    UNLISTED,
    CHANNEL_ID_MISMATCH,
    WATCH_PAGE_UNREADABLE,
}

data class OfficialEpisodeRejection(
    val videoId: String,
    val title: String?,
    val channelName: String?,
    val reason: OfficialEpisodeRejectionReason,
)

/**
 * A verified official episode video. The episode identity (season/episode markers, the series'
 * numbered short form, or the catalog episode name with a full-episode signal), the channel
 * and the playability metadata were all confirmed before this value is produced; a clip, a
 * preview, a lookalike upload or a different episode never resolves.
 */
data class ResolvedOfficialEpisode(
    val source: EpisodePlaybackSourceKind,
    val videoId: String,
    val watchUrl: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val durationSeconds: Int,
    val uploadDate: String?,
    val usAvailable: Boolean?,
    val availableCountryCount: Int?,
    val evidence: String,
    val rejected: List<OfficialEpisodeRejection>,
)

data class OfficialEpisodeResult(
    val status: OfficialEpisodeStatus,
    val request: OnlineEpisodeRequest,
    val resolved: ResolvedOfficialEpisode? = null,
    val rejections: List<OfficialEpisodeRejection> = emptyList(),
    val failures: List<OnlineSearchFailure> = emptyList(),
    val queries: List<String> = emptyList(),
    val detail: String? = null,
)

/** The single playable outcome of a plan, whichever tier produced it. */
data class ResolvedEpisodePlayback(
    val source: EpisodePlaybackSourceKind,
    val playbackKind: EpisodePlaybackKind,
    val playbackUrl: String,
    /** The official platform's video id, when the playable tier is the official fallback. */
    val videoId: String? = null,
    val title: String,
    val attribution: String,
    val attributionId: String,
    val durationSeconds: Int,
    val evidence: String,
)

/**
 * The complete episode playback plan for one selected show, season and episode. The
 * provider-native tier and the official fallback are reported separately, each with its own
 * adapter runs; when the provider tier resolves, the fallback is not consulted at all.
 */
data class EpisodePlaybackPlan(
    val seriesTitle: String,
    val request: OnlineEpisodeRequest,
    val episodeTitle: String?,
    val providerNative: ProviderNativeTierResult,
    val officialFallback: OfficialEpisodeResult?,
    val playable: ResolvedEpisodePlayback?,
    val unresolvedReason: String?,
) {
    val isPlayable: Boolean get() = playable != null
}
