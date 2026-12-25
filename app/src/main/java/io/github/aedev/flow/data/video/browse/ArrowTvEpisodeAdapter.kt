/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException

/**
 * The ArrowTV episode route (recovery recipe b40c00b8): the player family ArrowTV's watch
 * pages hand playback to. The route is episode-addressed: one JSON grant per season and
 * episode, answering the episode's own title, duration and stream URLs behind its documented
 * public embed referer.
 *
 * Resolution validates the whole chain before claiming playable media: the grant must name
 * the exact requested episode (its catalog name or its own S/E marker), the media playlist
 * must be a completed VOD list whose summed segment durations match the grant's duration,
 * and the first segment's bytes must be MPEG-TS or fMP4 box media. The route serves valid
 * fMP4 media with an image content type, so content types are never trusted here. Every URL
 * is resolved live; nothing is cached or hardcoded.
 *
 * A 404 answer is the route's explicit "episode not found": the adapter reports the episode
 * missing and never substitutes a neighboring one.
 */
internal class ArrowTvEpisodeAdapter(
    private val fetcher: EpisodeRouteFetcher,
) : ProviderNativeEpisodeAdapter {
    private val policy = EpisodeRoutePolicy.ArrowTv

    override suspend fun resolveEpisodePlayback(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
    ): ProviderNativeResolution {
        val tmdbId = title.tmdbId ?: return ProviderNativeResolution.Failed("no TMDB id for ${title.imdbId}")
        if (episode.season < 1) return ProviderNativeResolution.Missing("route has no season ${episode.season} form")
        val episodeName = title.episodes.firstOrNull { it.season == episode.season && it.episode == episode.episode }?.title
        val grant =
            try {
                val response = fetcher.fetch(grantRequest(tmdbId, episode.season, episode.episode))
                EpisodeRouteParsers.parseGrant(response.bodyText)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: EpisodeRouteNotFoundException) {
                return ProviderNativeResolution.Missing("provider answered 404 for S${episode.season} E${episode.episode}")
            } catch (error: EpisodeRouteRefusedException) {
                return ProviderNativeResolution.Failed("route refused the documented referer contract")
            } catch (error: EpisodeRouteBlockedException) {
                return ProviderNativeResolution.Failed("route returned an HTTP ${error.message ?: "error"}")
            } catch (error: Exception) {
                return ProviderNativeResolution.Failed(error.message ?: error.javaClass.simpleName)
            } ?: return ProviderNativeResolution.Failed("unreadable episode grant")

        if (!grant.directPlayable) {
            return ProviderNativeResolution.Rejected("grant is not direct playable")
        }
        val durationSeconds = grant.durationMs?.div(MS_PER_SECOND)
        if (durationSeconds == null || !OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(durationSeconds)) {
            return ProviderNativeResolution.Rejected("grant duration ${grant.durationMs ?: "unknown"} ms is out of band")
        }
        val grantTitle = grant.title.orEmpty()
        if (OfficialEpisodeMarkers.conflictingMarkerPresent(grantTitle, episode.season, episode.episode)) {
            return ProviderNativeResolution.Rejected("grant title names a different episode: $grantTitle")
        }
        val namedEpisode = episodeName != null && OfficialEpisodeMarkers.episodeTitleWordsPresent(episodeName, grantTitle)
        val markerEpisode = OfficialEpisodeMarkers.markerMatches(grantTitle, episode.season, episode.episode)
        if (!namedEpisode && !markerEpisode) {
            return ProviderNativeResolution.Rejected("grant title carries neither the episode name nor its marker: $grantTitle")
        }
        val streamUrl =
            grant.streamUrls.firstOrNull { policy.allowsMediaUrl(it) }
                ?: return ProviderNativeResolution.Rejected("stream host outside the route allowlist")

        val master =
            try {
                fetcher.fetch(EpisodeRouteRequest(streamUrl, referer = ArrowTvEpisodeRoute.EMBED_REFERER)).bodyText
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: EpisodeRouteNotFoundException) {
                return ProviderNativeResolution.Failed("master playlist answered 404")
            } catch (error: Exception) {
                return ProviderNativeResolution.Failed("master lookup failed: ${error.message ?: error.javaClass.simpleName}")
            }
        val variantUri =
            EpisodeRouteParsers.masterVariantUri(master, streamUrl)
                ?: return ProviderNativeResolution.Failed("master playlist carries no variant")
        if (!policy.allowsMediaUrl(variantUri)) {
            return ProviderNativeResolution.Failed("variant host outside the route allowlist")
        }

        val child =
            try {
                fetcher.fetch(EpisodeRouteRequest(variantUri, referer = ArrowTvEpisodeRoute.EMBED_REFERER)).bodyText
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                return ProviderNativeResolution.Failed("media playlist lookup failed: ${error.message ?: error.javaClass.simpleName}")
            }
        val facts =
            EpisodeRouteParsers.childPlaylistFacts(child)
                ?: return ProviderNativeResolution.Failed("unreadable media playlist")
        if (!facts.hasEndList) {
            return ProviderNativeResolution.Rejected("media playlist is not a completed VOD list")
        }
        val summed = facts.sumExtinfSeconds
        if (kotlin.math.abs(summed - durationSeconds) > durationSeconds * DURATION_TOLERANCE) {
            return ProviderNativeResolution.Rejected(
                "media playlist duration ${"%.1f".format(summed)}s does not match grant duration ${durationSeconds}s",
            )
        }
        val firstSegment =
            child.lineSequence().map(String::trim).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return ProviderNativeResolution.Failed("media playlist has no segment lines")
        val segmentUrl =
            runCatching {
                java.net
                    .URI(variantUri)
                    .resolve(firstSegment)
                    .toString()
            }.getOrNull()
                ?: return ProviderNativeResolution.Failed("segment URL could not be resolved")
        if (!policy.allowsMediaUrl(segmentUrl)) {
            return ProviderNativeResolution.Failed("segment host outside the route allowlist")
        }
        val segmentBytes =
            try {
                fetcher
                    .fetch(
                        EpisodeRouteRequest(segmentUrl, referer = ArrowTvEpisodeRoute.EMBED_REFERER, rangeBytes = SEGMENT_PROBE_BYTES),
                    ).body
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                return ProviderNativeResolution.Failed("segment probe failed: ${error.message ?: error.javaClass.simpleName}")
            }
        if (!MediaByteChecks.isSegmentStart(segmentBytes)) {
            return ProviderNativeResolution.Rejected("segment bytes are not MPEG-TS or fMP4 media")
        }

        val identity =
            "grant title '$grantTitle' ${if (namedEpisode) "matches catalog episode name" else "carries the episode marker"}; " +
                "${facts.segmentCount} segments sum ${"%.1f".format(summed)}s of ${durationSeconds}s; " +
                "seg0 validates as ${if (segmentBytes[0] == TS_SYNC_BYTE) "MPEG-TS sync" else "fMP4 box media"}"
        return ProviderNativeResolution.Resolved(
            ResolvedProviderEpisode(
                providerId = ProviderNativeAdapterRegistry.PROVIDER_ARROWTV,
                playbackUrl = streamUrl,
                episodeTitle = grantTitle.takeIf(String::isNotEmpty),
                durationSeconds = durationSeconds,
                identityEvidence = identity,
                expiresInSec = grant.expiresInSec,
            ),
        )
    }

    private fun grantRequest(
        tmdbId: Int,
        season: Int,
        episode: Int,
    ): EpisodeRouteRequest =
        EpisodeRouteRequest(
            url = "https://${ArrowTvEpisodeRoute.API_HOST}/tv/$tmdbId/$season/$episode.json",
            referer = ArrowTvEpisodeRoute.EMBED_REFERER,
        )

    private companion object {
        const val MS_PER_SECOND = 1000
        const val DURATION_TOLERANCE = 0.10
        const val SEGMENT_PROBE_BYTES = 4096
        const val TS_SYNC_BYTE: Byte = 0x47
    }
}

/** The ArrowTV episode route's fixed public contract (recovery recipe b40c00b8). */
internal object ArrowTvEpisodeRoute {
    const val RECIPE_ID = ProviderRouteEvaluationRecords.ARROW_TV_RECIPE_ID

    /** The episode grant API host. */
    const val API_HOST = "punkflix.net"

    /** The HLS media host. */
    const val MEDIA_HOST = "media.punkflix.net"

    /** The documented public embed origin the grant API requires as its referer. */
    const val EMBED_REFERER = "https://player.cinezo.live/"
}
