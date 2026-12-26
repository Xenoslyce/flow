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
 * Provider definitions used for lookups: public page patterns checked from their HTML without a
 * WebView or any access bypass.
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
        /** The app ships with no provider pages. */
        val Default: OnlineProviderDirectory = OnlineProviderDirectory(emptyList())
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
