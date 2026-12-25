/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * On-tap resolution for a typed episode-route playback request, as the existing live recipe
 * owner invokes it. The resolver rebuilds the minimum catalog identity the request carries
 * (TMDB id, episode position, episode name) and runs the provider's native episode adapter
 * live, so an expiring route is re-resolved fresh at tap time and never cached.
 */
fun interface EpisodeRouteResolver {
    suspend fun resolveEpisodeRoute(request: VideoRecipePlaybackRequest): ProviderNativeResolution
}

/** Resolves ArrowTV episode-route requests through the ArrowTV adapter, live per request. */
internal class ArrowTvEpisodeRouteResolver(
    private val adapter: ProviderNativeEpisodeAdapter,
) : EpisodeRouteResolver {
    override suspend fun resolveEpisodeRoute(request: VideoRecipePlaybackRequest): ProviderNativeResolution {
        val input =
            request.input as? VideoRecipeInput.Episode
                ?: return ProviderNativeResolution.Failed("request is not an episode route input")
        if (request.recipeId != ArrowTvEpisodeRoute.RECIPE_ID || input.category != VideoBrowseCategory.TV_SERIES) {
            return ProviderNativeResolution.Failed("request is not an ArrowTV episode route input")
        }
        val tmdbId = input.titleId.toIntOrNull() ?: return ProviderNativeResolution.Failed("route target is not a TMDB id")
        val position =
            parseArrowTvEpisodePosition(input.episodeId)
                ?: return ProviderNativeResolution.Failed("route target has no season and episode position")
        val episodeName =
            input.episodeName?.takeIf(String::isNotBlank)
                ?: return ProviderNativeResolution.Failed("route target has no catalog episode name")
        if (!isSafeArrowTvEpisodeName(episodeName)) {
            return ProviderNativeResolution.Failed("route target episode name is not acceptable")
        }
        val title =
            OnlineTitle(
                imdbId = "route:${ArrowTvEpisodeRoute.RECIPE_ID}",
                kind = OnlineMediaKind.SERIES,
                title = "",
                tmdbId = tmdbId,
                episodes =
                    listOf(
                        OnlineEpisode(
                            season = position.first,
                            episode = position.second,
                            title = episodeName,
                        ),
                    ),
            )
        return adapter.resolveEpisodePlayback(title, OnlineEpisodeRequest(position.first, position.second))
    }
}

/**
 * Builds the typed ArrowTV episode playback request for one resolved plan selection. The
 * request carries only catalog references: the TMDB id, the `s<season>e<episode>` position and
 * the catalog episode name used to re-confirm identity at tap time. It never carries a URL.
 */
internal fun arrowTvEpisodePlaybackRequest(
    title: OnlineTitle,
    episode: OnlineEpisodeRequest,
): VideoRecipePlaybackRequest? {
    val tmdbId = title.tmdbId ?: return null
    if (title.kind != OnlineMediaKind.SERIES) return null
    if (episode.season < 1) return null
    val episodeName =
        title.episodes
            .firstOrNull { it.season == episode.season && it.episode == episode.episode }
            ?.title
            ?.takeIf(String::isNotBlank)
            ?.let(::safeArrowTvEpisodeName)
            ?: return null
    return VideoRecipePlaybackRequest(
        recipeId = ArrowTvEpisodeRoute.RECIPE_ID,
        input =
            VideoRecipeInput.Episode(
                category = VideoBrowseCategory.TV_SERIES,
                titleId = tmdbId.toString(),
                episodeId = arrowTvEpisodePosition(episode.season, episode.episode),
                episodeName = episodeName,
            ),
        expectedContentId = arrowTvEpisodePosition(episode.season, episode.episode),
    )
}

/** `s<season>e<episode>`, the position id an episode route request carries. */
internal fun arrowTvEpisodePosition(
    season: Int,
    episode: Int,
): String = "s${season}e$episode"

/** Parses an `s<season>e<episode>` position id, or null when it is not one. */
internal fun parseArrowTvEpisodePosition(position: String): Pair<Int, Int>? {
    val match = EpisodePosition.matchEntire(position) ?: return null
    val season = match.groupValues[1].toIntOrNull() ?: return null
    val episode = match.groupValues[2].toIntOrNull() ?: return null
    if (season < 1 || episode < 1) return null
    return season to episode
}

internal fun isSafeArrowTvTmdbId(target: String): Boolean = SafeTmdbId.matchEntire(target) != null

internal fun isArrowTvEpisodePosition(position: String): Boolean = parseArrowTvEpisodePosition(position) != null

internal fun isSafeArrowTvEpisodeName(name: String): Boolean =
    name.isNotBlank() && name.length <= MAX_EPISODE_NAME_CHARS && !name.contains('\n') && !name.contains('\r')

private fun safeArrowTvEpisodeName(name: String): String = name.trim().take(MAX_EPISODE_NAME_CHARS)

private val EpisodePosition = Regex("""s(\d{1,2})e(\d{1,3})""")

private val SafeTmdbId = Regex("""\d{1,8}""")

private const val MAX_EPISODE_NAME_CHARS = 120
