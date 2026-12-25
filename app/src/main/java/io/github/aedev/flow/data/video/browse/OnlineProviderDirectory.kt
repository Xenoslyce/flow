/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * One public provider page pattern. Paths are data-only URL templates keyed by catalog ids; they
 * carry no credentials, scripts or headers. A template is never evidence that a title is present.
 */
data class OnlineProviderDefinition(
    val id: String,
    val name: String,
    val host: String,
    val moviePath: String? = null,
    val seriesPath: String? = null,
    val episodePath: String? = null,
) {
    fun supports(kind: OnlineMediaKind): Boolean =
        when (kind) {
            OnlineMediaKind.MOVIE -> moviePath != null
            OnlineMediaKind.SERIES -> seriesPath != null
        }

    fun pathFor(kind: OnlineMediaKind): String? =
        when (kind) {
            OnlineMediaKind.MOVIE -> moviePath
            OnlineMediaKind.SERIES -> seriesPath
        }
}

/**
 * Provider definitions used for lookups. The default set is curated to mainstream movie and TV
 * page patterns that can be checked from their public HTML without a WebView or any access bypass.
 */
class OnlineProviderDirectory(
    val definitions: List<OnlineProviderDefinition>,
) {
    init {
        require(definitions.map { it.id }.distinct().size == definitions.size) {
            "provider ids must be unique"
        }
        require(
            definitions.all {
                it.id.isNotBlank() && it.name.isNotBlank() && it.host.isNotBlank() && !it.host.contains("://")
            },
        ) {
            "provider definitions need a plain id, name and host"
        }
    }

    fun forKind(kind: OnlineMediaKind): List<OnlineProviderDefinition> = definitions.filter { it.supports(kind) }

    /** The display name of the provider with [providerId], or null when no such provider exists. */
    fun providerNameFor(providerId: String): String? = definitions.firstOrNull { it.id == providerId }?.name

    companion object {
        private val MAINSTREAM_PROVIDERS =
            listOf(
                OnlineProviderDefinition(
                    id = "arrowtv",
                    name = "ArrowTV",
                    host = "arrowtv.net",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/watch/tv/{tmdb}?season={season}&episode={episode}",
                ),
                OnlineProviderDefinition(
                    id = "cno",
                    name = "Cno",
                    host = "cno.to",
                    moviePath = "/watch/{tmdb}",
                    seriesPath = "/show/{tmdb}",
                    episodePath = "/watch/show/{tmdb}/{season}/{episode}",
                ),
                OnlineProviderDefinition(
                    id = "movy",
                    name = "Movy",
                    host = "movy.sx",
                    moviePath = "/movie/{tmdb}?play=true",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/tv/{tmdb}/{season}/{episode}?play=true",
                ),
                OnlineProviderDefinition(
                    id = "chillflix",
                    name = "Chillflix",
                    host = "chillflix.lol",
                    moviePath = "/movie/{tmdb}?play=true",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/tv/{tmdb}?play=true&s={season}&e={episode}",
                ),
                OnlineProviderDefinition(
                    id = "cinejoy",
                    name = "Cinejoy",
                    host = "cinejoy.pk",
                    moviePath = "/watch/movie/{tmdb}",
                    seriesPath = "/series/{tmdb}",
                    episodePath = "/watch/tv/{tmdb}/{season}/{episode}",
                ),
                OnlineProviderDefinition(
                    id = "lightflix",
                    name = "Lightflix",
                    host = "lightflix.app",
                    moviePath = "/watch/movie/{tmdb}",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/watch/tv/{tmdb}-{season}-{episode}",
                ),
                OnlineProviderDefinition(
                    id = "taroflix",
                    name = "TaroFlix",
                    host = "taroflix.net",
                    moviePath = "/watch/{tmdb}?media_type=movie",
                    seriesPath = "/watch/{tmdb}?media_type=tv",
                    episodePath = "/watch/{tmdb}?media_type=tv&se={season}&ep={episode}",
                ),
                OnlineProviderDefinition(
                    id = "reelix",
                    name = "Reelix",
                    host = "reelix.ac",
                    moviePath = "/watch/movie/{tmdb}",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/watch/tv/{tmdb}?season={season}&episode={episode}",
                ),
                OnlineProviderDefinition(
                    id = "7movies",
                    name = "7Movies",
                    host = "7movies.mn",
                    moviePath = "/movie/{tmdb}/watch",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/tv/{tmdb}/watch?season={season}&episode={episode}",
                ),
                OnlineProviderDefinition(
                    id = "kaizoku",
                    name = "Kaizoku",
                    host = "kaizoku.site",
                    moviePath = "/watch/movie/{tmdb}",
                    seriesPath = "/show/{tmdb}",
                    episodePath = "/watch/show/{tmdb}?s={season}&ep={episode}",
                ),
                OnlineProviderDefinition(
                    id = "stellar",
                    name = "Stellar",
                    host = "stellar.rip",
                    moviePath = "/watch/movie/{tmdb}",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/watch/tv/{tmdb}-{season}-{episode}",
                ),
                OnlineProviderDefinition(
                    id = "shuttletv",
                    name = "ShuttleTV",
                    host = "shuttletv.pk",
                    moviePath = "/watch/{tmdb}",
                    seriesPath = "/watch/{tmdb}?s=1&e=1",
                    episodePath = "/watch/{tmdb}?s={season}&e={episode}",
                ),
                OnlineProviderDefinition(
                    id = "mapple",
                    name = "Mapple",
                    host = "mapple.fun",
                    moviePath = "/watch/movie/{tmdb}",
                    seriesPath = "/tv/{tmdb}",
                    episodePath = "/watch/tv/{tmdb}-{season}-{episode}",
                ),
            )

        val Default: OnlineProviderDirectory = OnlineProviderDirectory(MAINSTREAM_PROVIDERS)
    }
}

/** Expands provider path templates from catalog ids and episode numbers. */
internal object OnlineProviderUrls {
    private val Placeholder = Regex("""\{([a-zA-Z]+)\}""")

    fun pageUrl(
        provider: OnlineProviderDefinition,
        kind: OnlineMediaKind,
        title: OnlineTitle,
    ): String? {
        val template = provider.pathFor(kind) ?: return null
        return expand(provider.host, template, title, episode = null)
    }

    fun episodeUrl(
        provider: OnlineProviderDefinition,
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
    ): String? {
        val template = provider.episodePath ?: return null
        return expand(provider.host, template, title, episode)
    }

    private fun expand(
        host: String,
        template: String,
        title: OnlineTitle,
        episode: OnlineEpisodeRequest?,
    ): String? {
        var missing = false
        val path =
            Placeholder.replace(template) { match ->
                val value =
                    when (match.groupValues[1]) {
                        "tmdb" -> title.tmdbId?.toString()
                        "imdb" -> title.imdbId.takeIf { it.startsWith("tt") }
                        "season" -> episode?.season?.toString()
                        "episode" -> episode?.episode?.toString()
                        else -> null
                    }
                if (value == null) {
                    missing = true
                    ""
                } else {
                    value
                }
            }
        if (missing) return null
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        return "https://${host.lowercase()}$normalizedPath"
    }
}
