/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException

/**
 * Resolves one selected season and episode to a verified official upload, without a WebView.
 *
 * The resolver reads only keyless public pages through the app's [OnlineHttpClient]. A video
 * resolves only when every gate passes: the channel is a configured official channel, the
 * publisher's own title confirms the exact season and episode (a marker, the series' numbered
 * short form, or the catalog episode name plus a full-episode signal), the duration is a
 * plausible single episode, and the watch page reports the video playable, listed and not
 * live. Anything else is a recorded rejection, so a missing episode stays missing and a
 * different episode never stands in for the request.
 */
internal class OfficialEpisodeResolver(
    private val http: OnlineHttpClient,
    private val directory: OfficialEpisodeDirectory = OfficialEpisodeDirectory.Default,
    private val maxCandidatesPerQuery: Int = DEFAULT_MAX_CANDIDATES_PER_QUERY,
) {
    init {
        require(maxCandidatesPerQuery >= 1) { "maxCandidatesPerQuery must be >= 1" }
    }

    suspend fun resolve(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
    ): OfficialEpisodeResult {
        val channels = directory.channelsFor(title.imdbId)
        if (channels.isEmpty()) {
            return OfficialEpisodeResult(
                status = OfficialEpisodeStatus.UNSUPPORTED_SERIES,
                request = episode,
                detail = "No official channel directory entry for ${title.imdbId}",
            )
        }
        val episodeName = title.episodes.firstOrNull { it.season == episode.season && it.episode == episode.episode }?.title
        val seriesEpisodeNames = title.episodes.map { it.title }
        val rejections = ArrayList<OfficialEpisodeRejection>()
        val rejectedIds = HashSet<String>()
        val failures = ArrayList<OnlineSearchFailure>()
        val queries = ArrayList<String>(3)
        val checked = HashSet<String>()
        var pagesRead = 0

        for (query in queryLadder(title, episode, episodeName)) {
            queries += query
            val page =
                try {
                    http.get(YouTubePublicPages.searchUrl(query))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    failures +=
                        OnlineSearchFailure(
                            "official-search",
                            YouTubePublicPages.searchUrl(query),
                            error.message ?: error.javaClass.simpleName,
                        )
                    continue
                }
            if (page.statusCode !in HTTP_SUCCESS_RANGE) {
                failures += OnlineSearchFailure("official-search", YouTubePublicPages.searchUrl(query), "HTTP ${page.statusCode}")
                continue
            }
            pagesRead++
            val candidates = scanCandidates(page.body, title, episode, episodeName, seriesEpisodeNames, channels, rejections, rejectedIds)
            for (candidate in candidates.take(maxCandidatesPerQuery)) {
                if (!checked.add(candidate.videoId)) continue
                val resolved = verifyCandidate(candidate, title, episode, episodeName, channels, rejections, failures)
                if (resolved != null) {
                    return OfficialEpisodeResult(
                        status = OfficialEpisodeStatus.RESOLVED,
                        request = episode,
                        resolved = resolved,
                        rejections = rejections,
                        failures = failures,
                        queries = queries,
                    )
                }
            }
        }
        val detail =
            when {
                rejections.isNotEmpty() -> {
                    "Official channels had no verified full episode for this request; " +
                        "${rejections.size} near-miss candidate(s) rejected"
                }

                else -> {
                    "No official candidate for the requested episode"
                }
            }
        val status =
            when {
                pagesRead == 0 && queries.isNotEmpty() -> OfficialEpisodeStatus.ERROR
                rejections.isNotEmpty() -> OfficialEpisodeStatus.PROVIDER_REJECTED
                else -> OfficialEpisodeStatus.MISSING_EPISODE
            }
        return OfficialEpisodeResult(
            status = status,
            request = episode,
            rejections = rejections,
            failures = failures,
            queries = queries,
            detail = detail,
        )
    }

    /**
     * The generic query ladder: the season/episode form first, then the catalog episode name.
     * Every query is built from catalog metadata only; no series has a hand-written query.
     */
    private fun queryLadder(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
        episodeName: String?,
    ): List<String> {
        val queries = ArrayList<String>(3)
        queries += "${title.title} season ${episode.season} episode ${episode.episode}"
        if (episodeName != null && !isGenericEpisodeName(episodeName)) {
            queries += "${title.title} $episodeName full episode"
            queries += "${title.title} $episodeName"
        }
        return queries
    }

    private fun isGenericEpisodeName(name: String): Boolean = GENERIC_EPISODE_NAME.matches(name.trim())

    /**
     * Filters one results page. Only relevant candidates (the episode name, an episode marker
     * or the series' numbered short form) are considered; relevant-but-rejected candidates are
     * recorded with their reason, everything else is noise and ignored.
     */
    private fun scanCandidates(
        pageBody: String,
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
        episodeName: String?,
        seriesEpisodeNames: List<String>,
        channels: List<OfficialChannel>,
        rejections: MutableList<OfficialEpisodeRejection>,
        rejectedIds: MutableSet<String>,
    ): List<OfficialSearchVideo> {
        val data = YouTubePublicPages.extractAssignedJson(pageBody, "ytInitialData") ?: return emptyList()
        val videos = YouTubePublicPages.parseSearchVideos(data)
        val officialNames = channels.map { ProviderText.normalized(it.name) }.toSet()
        val accepted = ArrayList<OfficialSearchVideo>()
        for (video in videos) {
            val titleText = video.title
            val markerMatched = OfficialEpisodeMarkers.markerMatches(titleText, episode.season, episode.episode)
            val ordinalMatched = OfficialEpisodeMarkers.seriesOrdinalMatches(title.title, titleText, episode.episode)
            val nameMatched = episodeName != null && OfficialEpisodeMarkers.episodeTitleWordsPresent(episodeName, titleText)
            val relevant = markerMatched || ordinalMatched || nameMatched
            if (!relevant) continue
            val gate: OfficialEpisodeRejectionReason? =
                when {
                    ProviderText.normalized(video.channelName) !in officialNames -> OfficialEpisodeRejectionReason.CHANNEL_NOT_OFFICIAL

                    OfficialEpisodeMarkers.previewOrClipSignal(titleText) -> OfficialEpisodeRejectionReason.PREVIEW_OR_CLIP

                    OfficialEpisodeMarkers.compilationSignal(titleText, seriesEpisodeNames) -> OfficialEpisodeRejectionReason.COMPILATION

                    OfficialEpisodeMarkers.conflictingMarkerPresent(
                        titleText,
                        episode.season,
                        episode.episode,
                    ) -> OfficialEpisodeRejectionReason.CONFLICTING_EPISODE_MARKER

                    video.durationSeconds?.let {
                        !OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(it)
                    } == true -> OfficialEpisodeRejectionReason.DURATION_OUT_OF_BAND

                    !markerMatched && !ordinalMatched &&
                        !OfficialEpisodeMarkers.fullEpisodeSignal(
                            titleText,
                        )
                    -> OfficialEpisodeRejectionReason.IDENTITY_UNCONFIRMED

                    else -> null
                }
            if (gate != null) {
                if (rejectedIds.add(video.videoId)) {
                    rejections += OfficialEpisodeRejection(video.videoId, bounded(titleText), video.channelName, gate)
                }
                continue
            }
            accepted += video
        }
        return accepted
    }

    /** Confirms one search candidate against its own public watch page before it may resolve. */
    private suspend fun verifyCandidate(
        candidate: OfficialSearchVideo,
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
        episodeName: String?,
        channels: List<OfficialChannel>,
        rejections: MutableList<OfficialEpisodeRejection>,
        failures: MutableList<OnlineSearchFailure>,
    ): ResolvedOfficialEpisode? {
        val watchUrl = YouTubePublicPages.watchUrl(candidate.videoId)
        val page =
            try {
                http.get(watchUrl)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                failures += OnlineSearchFailure("official-watch", watchUrl, error.message ?: error.javaClass.simpleName)
                return null
            }
        if (page.statusCode !in HTTP_SUCCESS_RANGE) {
            failures += OnlineSearchFailure("official-watch", watchUrl, "HTTP ${page.statusCode}")
            return null
        }
        val playerJson = YouTubePublicPages.extractAssignedJson(page.body, "ytInitialPlayerResponse")
        val details = playerJson?.let(YouTubePublicPages::parseWatchDetails)
        if (details == null) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(candidate.title),
                    candidate.channelName,
                    OfficialEpisodeRejectionReason.WATCH_PAGE_UNREADABLE,
                )
            return null
        }
        if (details.playabilityStatus != PLAYABILITY_OK) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(candidate.title),
                    candidate.channelName,
                    OfficialEpisodeRejectionReason.UNPLAYABLE,
                )
            return null
        }
        if (details.isLiveContent) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(candidate.title),
                    candidate.channelName,
                    OfficialEpisodeRejectionReason.LIVE_STREAM,
                )
            return null
        }
        if (details.isUnlisted == true) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(candidate.title),
                    candidate.channelName,
                    OfficialEpisodeRejectionReason.UNLISTED,
                )
            return null
        }
        val channel = matchChannel(details, channels)
        if (channel == null) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(candidate.title),
                    candidate.channelName,
                    OfficialEpisodeRejectionReason.CHANNEL_ID_MISMATCH,
                )
            return null
        }
        val watchTitle = details.title ?: candidate.title
        if (OfficialEpisodeMarkers.conflictingMarkerPresent(watchTitle, episode.season, episode.episode)) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(watchTitle),
                    channel.name,
                    OfficialEpisodeRejectionReason.CONFLICTING_EPISODE_MARKER,
                )
            return null
        }
        val markerMatched = OfficialEpisodeMarkers.markerMatches(watchTitle, episode.season, episode.episode)
        val ordinalMatched = OfficialEpisodeMarkers.seriesOrdinalMatches(title.title, watchTitle, episode.episode)
        val fullEpisode = OfficialEpisodeMarkers.fullEpisodeSignal(watchTitle)
        if (!markerMatched && !ordinalMatched && !fullEpisode) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(watchTitle),
                    channel.name,
                    OfficialEpisodeRejectionReason.IDENTITY_UNCONFIRMED,
                )
            return null
        }
        if (episodeName != null && !OfficialEpisodeMarkers.episodeTitleWordsPresent(episodeName, watchTitle)) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(watchTitle),
                    channel.name,
                    OfficialEpisodeRejectionReason.IDENTITY_UNCONFIRMED,
                )
            return null
        }
        val duration = details.lengthSeconds
        if (duration == null || !OfficialEpisodeMarkers.isPlausibleFullEpisodeDuration(duration)) {
            rejections +=
                OfficialEpisodeRejection(
                    candidate.videoId,
                    bounded(watchTitle),
                    channel.name,
                    OfficialEpisodeRejectionReason.DURATION_OUT_OF_BAND,
                )
            return null
        }
        return ResolvedOfficialEpisode(
            source = EpisodePlaybackSourceKind.OFFICIAL_FALLBACK,
            videoId = candidate.videoId,
            watchUrl = watchUrl,
            title = bounded(watchTitle),
            channelName = details.ownerChannelName ?: channel.name,
            channelId = details.channelId ?: channel.channelId.orEmpty(),
            durationSeconds = duration,
            uploadDate = details.uploadDate,
            usAvailable = details.usAvailable,
            availableCountryCount = details.availableCountries.size,
            evidence = bounded(watchTitle),
            rejected = rejections.toList(),
        )
    }

    /**
     * The watch page is the authority for channel identity: a directory entry with a channel
     * id must match that id, and a name-only entry must match the page's channel name.
     */
    private fun matchChannel(
        details: OfficialWatchDetails,
        channels: List<OfficialChannel>,
    ): OfficialChannel? {
        for (channel in channels) {
            val id = channel.channelId
            if (id != null) {
                if (details.channelId == id) return channel
            } else if (ProviderText.normalized(details.ownerChannelName ?: details.author.orEmpty()) ==
                ProviderText.normalized(channel.name)
            ) {
                return channel
            }
        }
        return null
    }

    private fun bounded(text: String): String = if (text.length <= MAX_EVIDENCE_CHARS) text else text.take(MAX_EVIDENCE_CHARS - 3) + "..."

    private companion object {
        const val DEFAULT_MAX_CANDIDATES_PER_QUERY = 4
        const val MAX_EVIDENCE_CHARS = 160
        const val PLAYABILITY_OK = "OK"
        val HTTP_SUCCESS_RANGE = 200..299
        val GENERIC_EPISODE_NAME = Regex("""(?i)episode\s+\d+""")
    }
}
