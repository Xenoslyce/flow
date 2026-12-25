/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException

/**
 * The Reelix episode route (host-side evaluation record d4c2f0a9): Reelix server-renders its
 * exact-episode watch pages, and the watch node's own `data-*` attributes carry
 * machine-checkable identity for the requested title, season and episode, plus the embed
 * server options addressed to that exact episode.
 *
 * Resolution validates identity before anything else: the page must be an episode page for
 * the requested TMDB id and the exact requested season and episode, and its episode title
 * must carry the catalog episode name or the episode's own marker. The route's observed
 * season-one fallback (a wrong season and episode answers the S1E1 page) is therefore
 * reported as a missing episode, never as a confirmed one. Embed options that do not address
 * the exact requested episode are excluded.
 *
 * As of the 2026-12-25 evaluation every Reelix embed server is client-rendered: no plain-HTTP
 * body of any server carried a static media URL. The adapter therefore never claims playable
 * media; it reports the confirmed identity with the exact-episode embed candidates rejected
 * so the episode facade can fall back, and a later verified direct media route slots in
 * ahead of that final verdict without changing any identity gate.
 */
internal class ReelixEpisodeAdapter(
    private val fetcher: EpisodeRouteFetcher,
) : ProviderNativeEpisodeAdapter {
    private val policy = EpisodeRoutePolicy.Reelix

    override suspend fun resolveEpisodePlayback(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
    ): ProviderNativeResolution {
        val tmdbId = title.tmdbId ?: return ProviderNativeResolution.Failed("no TMDB id for ${title.imdbId}")
        if (episode.season < 1) return ProviderNativeResolution.Missing("route has no season ${episode.season} form")
        val episodeName = title.episodes.firstOrNull { it.season == episode.season && it.episode == episode.episode }?.title
        val page =
            try {
                val response = fetcher.fetch(pageRequest(tmdbId, episode.season, episode.episode))
                ReelixWatchPage.parse(response.bodyText)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: EpisodeRouteNotFoundException) {
                return ProviderNativeResolution.Missing("provider answered 404 for S${episode.season} E${episode.episode}")
            } catch (error: EpisodeRouteRefusedException) {
                return ProviderNativeResolution.Failed("route refused the documented page contract")
            } catch (error: EpisodeRouteBlockedException) {
                return ProviderNativeResolution.Failed("route returned an HTTP ${error.message ?: "error"}")
            } catch (error: Exception) {
                return ProviderNativeResolution.Failed(error.message ?: error.javaClass.simpleName)
            } ?: return ProviderNativeResolution.Failed("watch node not found in page markup")

        if (!page.tvPage) {
            return ProviderNativeResolution.Missing("provider answered a non-episode page for S${episode.season} E${episode.episode}")
        }
        if (page.titleId != tmdbId.toString()) {
            return ProviderNativeResolution.Missing("provider page identifies title ${page.titleId}, not the requested $tmdbId")
        }
        if (page.season != episode.season || page.episode != episode.episode) {
            return ProviderNativeResolution.Missing(
                "provider answered S${page.season ?: "?"}E${page.episode ?: "?"} for the requested " +
                    "S${episode.season}E${episode.episode}; silent fallback rejected",
            )
        }
        val pageTitle = page.episodeTitle.orEmpty()
        if (OfficialEpisodeMarkers.conflictingMarkerPresent(pageTitle, episode.season, episode.episode)) {
            return ProviderNativeResolution.Rejected("page episode title names a different episode: $pageTitle")
        }
        val namedEpisode = episodeName != null && OfficialEpisodeMarkers.episodeTitleWordsPresent(episodeName, pageTitle)
        val markerEpisode = OfficialEpisodeMarkers.markerMatches(pageTitle, episode.season, episode.episode)
        if (!namedEpisode && !markerEpisode) {
            return ProviderNativeResolution.Rejected(
                "page episode title carries neither the catalog episode name nor its marker: $pageTitle",
            )
        }
        val exactOptions = page.embedOptions.filter { option -> option.addresses(tmdbId, episode.season, episode.episode) }
        if (exactOptions.isEmpty()) {
            return if (page.embedOptions.isEmpty()) {
                ProviderNativeResolution.Failed("page carries no embed server options")
            } else {
                ProviderNativeResolution.Failed("page embed options address a different episode than the watch node claims")
            }
        }
        return ProviderNativeResolution.Rejected(
            "identity confirmed with ${exactOptions.size} exact-episode embed options " +
                "(${exactOptions.joinToString(limit = 4) { it.serverId ?: "unnamed" }}), but every Reelix embed " +
                "server is client-rendered and no plain-HTTP media route is implemented; candidates rejected, no playback claim",
        )
    }

    private fun pageRequest(
        tmdbId: Int,
        season: Int,
        episode: Int,
    ): EpisodeRouteRequest =
        EpisodeRouteRequest(
            url = "https://${ReelixEpisodeRoute.PAGE_HOST}/watch/tv/$tmdbId?season=$season&episode=$episode",
        )
}

/**
 * One embed server option from the watch page. [url] is the page's own declared embed URL and
 * [addresses] checks it against the exact requested episode when the URL form makes that
 * checkable: a `/tv/{tmdb}/{season}/{episode}` path or the multiembed
 * `video_id`/`s`/`e` query form. An uncheckable URL never counts as exact.
 */
internal data class ReelixEmbedOption(
    val serverId: String?,
    val url: String,
) {
    fun addresses(
        tmdbId: Int,
        season: Int,
        episode: Int,
    ): Boolean {
        val parsed = parseEpisodeRouteUrl(url) ?: return false
        val pathMatch = EMBED_PATH_ADDRESS.find(parsed.encodedPath)
        if (pathMatch != null) {
            return pathMatch.groupValues[1].toIntOrNull() == tmdbId &&
                pathMatch.groupValues[2].toIntOrNull() == season &&
                pathMatch.groupValues[3].toIntOrNull() == episode
        }
        return parsed.queryParameter("video_id")?.toIntOrNull() == tmdbId &&
            parsed.queryParameter("tmdb") == "1" &&
            parsed.queryParameter("s")?.toIntOrNull() == season &&
            parsed.queryParameter("e")?.toIntOrNull() == episode
    }

    private companion object {
        val EMBED_PATH_ADDRESS = Regex("""/tv/(\d{1,10})/(\d{1,3})/(\d{1,4})/?$""")
    }
}

/**
 * The server-rendered watch facts of one Reelix episode page, read from the single watch node
 * carrying the `data-episode` and `data-season` attributes. The parser is attribute-anchored,
 * decodes HTML entities and fails closed: any markup it cannot read yields null, which the
 * adapter reports as a failed lookup rather than as an identity claim.
 */
internal class ReelixWatchPage private constructor(
    val tvPage: Boolean,
    val titleId: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val embedOptions: List<ReelixEmbedOption>,
) {
    companion object {
        fun parse(html: String): ReelixWatchPage? {
            if (html.isBlank() || html.length > MAX_NATIVE_PAGE_CHARS) return null
            val watchAttributes =
                firstTag(html) { tag -> tag.contains(WATCH_NODE_HINT) || tag.contains("data-episode-title=") }
                    ?.let(::readAttributes)
                    ?: return null
            val season = watchAttributes["data-season"]?.trim()?.takeIf(String::isNotBlank)?.toIntOrNull()
            val episode = watchAttributes["data-episode"]?.trim()?.takeIf(String::isNotBlank)?.toIntOrNull()
            val embedOptions =
                allTags(html) { tag -> tag.contains("data-embed-url=") }
                    .map(::readAttributes)
                    .mapNotNull { attributes ->
                        val url = attributes["data-embed-url"]?.let(::decodeEntities)?.trim().orEmpty()
                        if (url.isEmpty()) return@mapNotNull null
                        ReelixEmbedOption(
                            serverId = attributes["data-embed-id"]?.let(::decodeEntities)?.trim()?.takeIf(String::isNotBlank),
                            url = url,
                        )
                    }.toList()
            return ReelixWatchPage(
                tvPage = watchAttributes["data-type"]?.trim() == "tv",
                titleId = watchAttributes["data-id"]?.trim()?.takeIf(String::isNotBlank),
                season = season,
                episode = episode,
                episodeTitle = watchAttributes["data-episode-title"]?.let(::decodeEntities)?.trim()?.takeIf(String::isNotBlank),
                embedOptions = embedOptions,
            )
        }

        private fun readAttributes(tag: String): Map<String, String> {
            val attributes = LinkedHashMap<String, String>()
            for (match in ATTRIBUTE.findAll(tag)) {
                attributes.putIfAbsent("data-" + match.groupValues[1], match.groupValues[2])
            }
            return attributes
        }

        private fun firstTag(
            html: String,
            predicate: (String) -> Boolean,
        ): String? = Tag.findAll(html).firstOrNull { predicate(it.value) }?.value

        private fun allTags(
            html: String,
            predicate: (String) -> Boolean,
        ): Sequence<String> = Tag.findAll(html).filter { predicate(it.value) }.map { it.value }

        private fun decodeEntities(raw: String): String {
            if (!raw.contains('&')) return raw
            val numeric = NUMERIC_ENTITY.replace(raw) { match -> decodeNumeric(match.value) }
            val named =
                numeric
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
                    .replace("&apos;", "'")
            // `&amp;` last so an escaped entity text never decodes twice.
            return named.replace("&amp;", "&")
        }

        private fun decodeNumeric(entity: String): String {
            val body = entity.trimStart('&', '#').trimEnd(';')
            val codePoint =
                if (body.startsWith("x", ignoreCase = true)) {
                    body.drop(1).toIntOrNull(16)
                } else {
                    body.toIntOrNull(10)
                } ?: return entity
            if (codePoint <= 0 || codePoint > Char.MAX_VALUE.code) return entity
            return codePoint.toChar().toString()
        }

        private val Tag = Regex("""<[a-zA-Z][^>]*>""")
        private val ATTRIBUTE = Regex("""data-([a-zA-Z-]+)="([^"]*)"""")
        private val WATCH_NODE_HINT = "data-episode="
        private val NUMERIC_ENTITY = Regex("""&#x?[0-9a-fA-F]+;""")
    }
}

/** The Reelix episode route's fixed public contract (host-side evaluation record d4c2f0a9). */
internal object ReelixEpisodeRoute {
    const val RECIPE_ID = ProviderRouteEvaluationRecords.REELIX_ROUTE_ID

    /** The SSR watch-page host. */
    const val PAGE_HOST = "reelix.ac"
}
