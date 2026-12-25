/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.utils.foldForSearch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal const val DEFAULT_METADATA_BASE_URL = "https://v3-cinemeta.strem.io"

internal sealed interface MetadataResponse<out T> {
    data class Success<T>(
        val value: T,
    ) : MetadataResponse<T>

    data class Failure(
        val failure: OnlineSearchFailure,
    ) : MetadataResponse<Nothing>
}

/**
 * Keyless Cinemeta catalog search and detail lookup. Search results are catalog metadata candidates;
 * detail responses add external ids (TMDB/TVDB) and episodes used for provider lookup.
 */
internal class CinemetaMetadataClient(
    private val http: OnlineHttpClient,
    baseUrl: String = DEFAULT_METADATA_BASE_URL,
) {
    private val baseUrl = baseUrl.trimEnd('/')
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

    fun searchUrl(
        kind: OnlineMediaKind,
        query: String,
    ): String = "$baseUrl/catalog/${kind.catalogType}/top/search=${encode(query)}.json"

    fun detailUrl(
        kind: OnlineMediaKind,
        imdbId: String,
    ): String = "$baseUrl/meta/${kind.catalogType}/${encode(imdbId)}.json"

    suspend fun search(
        kind: OnlineMediaKind,
        query: String,
        limit: Int,
    ): MetadataResponse<List<OnlineTitle>> {
        val url = searchUrl(kind, query)
        return fetch("search:${kind.catalogType}", url) { body -> parseSearch(body, kind, query, limit) }
    }

    suspend fun detail(
        kind: OnlineMediaKind,
        imdbId: String,
    ): MetadataResponse<OnlineTitle> {
        val url = detailUrl(kind, imdbId)
        return fetch("detail:${kind.catalogType}", url) { body -> parseDetail(body, kind, imdbId) }
    }

    private suspend fun <T> fetch(
        operation: String,
        url: String,
        parse: (String) -> T?,
    ): MetadataResponse<T> {
        val response =
            try {
                http.get(url)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                return MetadataResponse.Failure(
                    OnlineSearchFailure(operation, url, error.message ?: error.javaClass.simpleName),
                )
            }
        if (response.statusCode !in HTTP_SUCCESS_RANGE) {
            return MetadataResponse.Failure(
                OnlineSearchFailure(operation, url, "HTTP ${response.statusCode}"),
            )
        }
        val parsed =
            try {
                parse(response.body)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                null
            }
        return if (parsed == null) {
            MetadataResponse.Failure(OnlineSearchFailure(operation, url, "Unreadable metadata response"))
        } else {
            MetadataResponse.Success(parsed)
        }
    }

    private fun parseSearch(
        body: String,
        kind: OnlineMediaKind,
        query: String,
        limit: Int,
    ): List<OnlineTitle>? {
        val decoded =
            try {
                json.decodeFromString<CatalogResponse>(body)
            } catch (_: Exception) {
                return null
            }
        val foldedQuery = query.foldForSearch().trim()
        if (foldedQuery.isEmpty()) return emptyList()
        val ranked =
            decoded.metas.mapIndexedNotNull { index, meta ->
                if (meta.type != null && meta.type != kind.catalogType) return@mapIndexedNotNull null
                val imdbId = meta.imdbId?.takeIf { it.startsWith("tt") } ?: meta.id.takeIf { it.startsWith("tt") }
                val name = meta.name?.trim().orEmpty()
                if (imdbId.isNullOrEmpty() || name.isEmpty()) return@mapIndexedNotNull null
                if (!isPlausible(foldedQuery, name)) return@mapIndexedNotNull null
                RankedTitle(
                    title =
                        OnlineTitle(
                            imdbId = imdbId,
                            kind = kind,
                            title = name,
                            year = parseYear(meta.releaseInfo ?: meta.year),
                            tmdbId = meta.moviedbId,
                            posterUrl = httpsUrl(meta.poster),
                            backdropUrl = httpsUrl(meta.background),
                            overview = meta.description?.trim()?.takeIf { it.isNotEmpty() },
                            genres = meta.genres.filter { it.isNotBlank() },
                        ),
                    rank = matchRank(foldedQuery, name),
                    index = index,
                )
            }
        return ranked
            .sortedWith(compareBy<RankedTitle> { it.rank }.thenBy { it.index })
            .distinctBy { it.title.imdbId }
            .take(limit.coerceAtLeast(1))
            .map { it.title }
    }

    private fun parseDetail(
        body: String,
        kind: OnlineMediaKind,
        imdbId: String,
    ): OnlineTitle? {
        val decoded =
            try {
                json.decodeFromString<MetaEnvelope>(body)
            } catch (_: Exception) {
                return null
            }
        val meta = decoded.meta ?: return null
        if (meta.type != null && !meta.type.equals(kind.catalogType, ignoreCase = true)) return null
        val name = meta.name.trim()
        if (name.isEmpty()) return null
        val resolvedImdb = meta.imdbId?.takeIf { it.startsWith("tt") } ?: meta.id.takeIf { it.startsWith("tt") } ?: imdbId
        val episodes =
            if (kind == OnlineMediaKind.SERIES) {
                meta.videos
                    .mapNotNull { video ->
                        val season = video.season ?: return@mapNotNull null
                        val episode = video.episode ?: video.number ?: return@mapNotNull null
                        if (season < 0 || episode < 1) return@mapNotNull null
                        OnlineEpisode(
                            season = season,
                            episode = episode,
                            title = video.name?.trim()?.takeIf { it.isNotEmpty() } ?: "Episode $episode",
                            released = video.released?.trim()?.takeIf { it.isNotEmpty() },
                            overview = video.overview?.trim()?.takeIf { it.isNotEmpty() },
                            thumbnailUrl = httpsUrl(video.thumbnail),
                        )
                    }.distinctBy { it.season to it.episode }
                    .sortedWith(compareBy<OnlineEpisode> { it.season }.thenBy { it.episode })
            } else {
                emptyList()
            }
        return OnlineTitle(
            imdbId = resolvedImdb,
            kind = kind,
            title = name,
            year = parseYear(meta.year),
            tmdbId = meta.moviedbId,
            tvdbId = meta.tvdbId,
            posterUrl = httpsUrl(meta.poster),
            backdropUrl = httpsUrl(meta.background),
            overview = meta.description?.trim()?.takeIf { it.isNotEmpty() },
            genres = meta.genres.filter { it.isNotBlank() },
            runtime = meta.runtime?.trim()?.takeIf { it.isNotEmpty() },
            status = meta.status?.trim()?.takeIf { it.isNotEmpty() },
            episodes = episodes,
        )
    }

    private data class RankedTitle(
        val title: OnlineTitle,
        val rank: Int,
        val index: Int,
    )

    private fun isPlausible(
        foldedQuery: String,
        title: String,
    ): Boolean {
        val foldedTitle = title.foldForSearch()
        if (foldedQuery in foldedTitle) return true
        val words = meaningfulWords(foldedQuery)
        if (words.isEmpty()) return true
        return words.any { it in foldedTitle }
    }

    private fun matchRank(
        foldedQuery: String,
        title: String,
    ): Int {
        val foldedTitle = title.foldForSearch().trim()
        return when {
            foldedTitle == foldedQuery -> {
                0
            }

            foldedTitle.startsWith(foldedQuery) -> {
                1
            }

            foldedQuery in foldedTitle -> {
                2
            }

            else -> {
                val words = meaningfulWords(foldedQuery)
                val titleWords = foldedTitle.split(WordSeparator).filter { it.isNotEmpty() }
                if (words.isNotEmpty() && words.all { it in titleWords }) 3 else 4
            }
        }
    }

    private fun meaningfulWords(foldedQuery: String): List<String> =
        foldedQuery
            .split(WordSeparator)
            .filter { it.length >= MIN_WORD_LENGTH && it !in STOP_WORDS }

    @Serializable
    private data class CatalogResponse(
        val metas: List<CatalogMeta> = emptyList(),
    )

    @Serializable
    private data class CatalogMeta(
        val id: String = "",
        @SerialName("imdb_id") val imdbId: String? = null,
        @SerialName("moviedb_id") val moviedbId: Int? = null,
        val type: String? = null,
        val name: String? = null,
        val releaseInfo: String? = null,
        val year: String? = null,
        val poster: String? = null,
        val background: String? = null,
        val description: String? = null,
        val genres: List<String> = emptyList(),
    )

    @Serializable
    private data class MetaEnvelope(
        val meta: MetaDetail? = null,
    )

    @Serializable
    private data class MetaDetail(
        val id: String = "",
        @SerialName("imdb_id") val imdbId: String? = null,
        @SerialName("moviedb_id") val moviedbId: Int? = null,
        @SerialName("tvdb_id") val tvdbId: Int? = null,
        val name: String = "",
        val year: String? = null,
        val type: String? = null,
        val poster: String? = null,
        val background: String? = null,
        val description: String? = null,
        val genres: List<String> = emptyList(),
        val runtime: String? = null,
        val status: String? = null,
        val videos: List<MetaVideo> = emptyList(),
    )

    @Serializable
    private data class MetaVideo(
        val id: String = "",
        val season: Int? = null,
        val episode: Int? = null,
        val number: Int? = null,
        val name: String? = null,
        val released: String? = null,
        val overview: String? = null,
        val thumbnail: String? = null,
    )

    private companion object {
        const val MIN_WORD_LENGTH = 2
        val HTTP_SUCCESS_RANGE = 200..299
        val YearRegex = Regex("""(?:19|20)\d{2}""")
        val WordSeparator = Regex("""\s+""")
        val STOP_WORDS = setOf("the", "a", "an", "of", "and", "in", "on", "to")

        fun encode(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8.name()).replace("+", "%20")

        fun parseYear(raw: String?): Int? = raw?.let { YearRegex.find(it)?.value?.toIntOrNull() }

        fun httpsUrl(raw: String?): String? = raw?.trim()?.takeIf { it.startsWith("https://") }
    }
}
