/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class ProviderProbeOutcome(
    val providers: List<OnlineProviderMatch>,
    val failures: List<OnlineSearchFailure>,
)

/**
 * Probes every configured provider for one title. Unique URLs are fetched once with at most
 * [maxConcurrency] requests in flight; provider order is preserved and cancellation cancels the
 * in-flight HTTP calls.
 */
internal class OnlineProviderProber(
    private val http: OnlineHttpClient,
    private val directory: OnlineProviderDirectory,
    maxConcurrency: Int,
) {
    private val maxConcurrency = maxConcurrency.coerceAtLeast(1)

    suspend fun discover(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
    ): ProviderProbeOutcome {
        val failures = ArrayList<OnlineSearchFailure>()
        val plans = ArrayList<ProviderPlan>()
        for (provider in directory.forKind(title.kind)) {
            val titleUrl =
                OnlineProviderUrls.pageUrl(provider, title.kind, title)
                    ?: run {
                        failures +=
                            OnlineSearchFailure(
                                operation = "provider:${provider.id}",
                                message = "Provider URL template could not be resolved for ${title.imdbId}",
                            )
                        null
                    }
            if (titleUrl == null) continue
            var episodeUrl: String? = null
            var episodeProblem: String? = null
            if (title.kind == OnlineMediaKind.SERIES && episode != null) {
                if (provider.episodePath == null) {
                    episodeProblem = null
                } else {
                    episodeUrl = OnlineProviderUrls.episodeUrl(provider, title, episode)
                    if (episodeUrl == null) {
                        episodeProblem = "Episode template needs identifiers the catalog title does not have"
                    }
                }
            }
            plans += ProviderPlan(provider, titleUrl, episodeUrl, episodeProblem)
        }
        if (plans.isEmpty()) return ProviderProbeOutcome(emptyList(), failures)

        val urls =
            plans
                .flatMap { plan -> listOfNotNull(plan.titleUrl, plan.episodeUrl) }
                .distinct()
        val outcomes = fetchAll(urls)
        val matches =
            plans.map { plan ->
                val titleOutcome = outcomes.getValue(plan.titleUrl)
                val titleResult = classifyTitle(title, titleOutcome)
                val episodeMatch =
                    if (title.kind == OnlineMediaKind.SERIES && episode != null) {
                        episodeMatch(plan, title, episode, outcomes)
                    } else {
                        null
                    }
                OnlineProviderMatch(
                    providerId = plan.provider.id,
                    providerName = plan.provider.name,
                    host = plan.provider.host,
                    url = plan.titleUrl,
                    status = titleResult.status.toProviderStatus(),
                    httpStatus = titleOutcome.httpStatusOrNull(),
                    evidence = titleResult.evidence,
                    episode = episodeMatch,
                    playback = OnlinePlaybackState.NOT_RESOLVED,
                    detail = titleResult.detail,
                )
            }
        return ProviderProbeOutcome(matches, failures)
    }

    private fun classifyTitle(
        title: OnlineTitle,
        outcome: FetchOutcome,
    ): PageProbeResult =
        when (outcome) {
            is FetchOutcome.Response -> {
                OnlineProviderPageClassifier.classifyTitlePage(outcome.response, title.title, title.kind)
            }

            is FetchOutcome.Failure -> {
                PageProbeResult(PageProbeStatus.ERROR, detail = outcome.message)
            }
        }

    private fun episodeMatch(
        plan: ProviderPlan,
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
        outcomes: Map<String, FetchOutcome>,
    ): OnlineEpisodeMatch {
        if (plan.provider.episodePath == null) {
            return OnlineEpisodeMatch(
                request = episode,
                url = null,
                status = EpisodeMatchStatus.UNSUPPORTED,
                detail = "Provider has no episode URL template",
            )
        }
        if (plan.episodeProblem != null || plan.episodeUrl == null) {
            return OnlineEpisodeMatch(
                request = episode,
                url = plan.episodeUrl,
                status = EpisodeMatchStatus.ERROR,
                detail = plan.episodeProblem ?: "Episode URL could not be built",
            )
        }
        val outcome = outcomes.getValue(plan.episodeUrl)
        return when (outcome) {
            is FetchOutcome.Response -> {
                val result =
                    OnlineProviderPageClassifier.classifyEpisodePage(
                        response = outcome.response,
                        title = title.title,
                        request = episode,
                    )
                OnlineEpisodeMatch(
                    request = episode,
                    url = plan.episodeUrl,
                    status = result.status.toEpisodeStatus(),
                    httpStatus = outcome.response.statusCode,
                    evidence = result.evidence,
                    detail = result.detail,
                )
            }

            is FetchOutcome.Failure -> {
                OnlineEpisodeMatch(
                    request = episode,
                    url = plan.episodeUrl,
                    status = EpisodeMatchStatus.ERROR,
                    detail = outcome.message,
                )
            }
        }
    }

    private suspend fun fetchAll(urls: List<String>): Map<String, FetchOutcome> =
        coroutineScope {
            val semaphore = Semaphore(maxConcurrency)
            val pending =
                urls.associateWith { url ->
                    async {
                        semaphore.withPermit {
                            try {
                                FetchOutcome.Response(http.get(url))
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (error: Exception) {
                                FetchOutcome.Failure(error.message ?: error.javaClass.simpleName)
                            }
                        }
                    }
                }
            val outcomes = LinkedHashMap<String, FetchOutcome>(pending.size)
            for ((url, deferred) in pending) {
                outcomes[url] = deferred.await()
            }
            outcomes
        }

    private fun PageProbeStatus.toProviderStatus(): ProviderMatchStatus =
        when (this) {
            PageProbeStatus.CONFIRMED -> ProviderMatchStatus.CONFIRMED
            PageProbeStatus.UNVERIFIED_TEMPLATE -> ProviderMatchStatus.UNVERIFIED_TEMPLATE
            PageProbeStatus.NOT_FOUND -> ProviderMatchStatus.NOT_FOUND
            PageProbeStatus.ERROR -> ProviderMatchStatus.ERROR
        }

    private fun PageProbeStatus.toEpisodeStatus(): EpisodeMatchStatus =
        when (this) {
            PageProbeStatus.CONFIRMED -> EpisodeMatchStatus.CONFIRMED
            PageProbeStatus.UNVERIFIED_TEMPLATE -> EpisodeMatchStatus.UNVERIFIED_TEMPLATE
            PageProbeStatus.NOT_FOUND -> EpisodeMatchStatus.NOT_FOUND
            PageProbeStatus.ERROR -> EpisodeMatchStatus.ERROR
        }

    private fun FetchOutcome.httpStatusOrNull(): Int? = (this as? FetchOutcome.Response)?.response?.statusCode

    private data class ProviderPlan(
        val provider: OnlineProviderDefinition,
        val titleUrl: String,
        val episodeUrl: String?,
        val episodeProblem: String?,
    )

    private sealed interface FetchOutcome {
        data class Response(
            val response: OnlineHttpResponse,
        ) : FetchOutcome

        data class Failure(
            val message: String,
        ) : FetchOutcome
    }
}
