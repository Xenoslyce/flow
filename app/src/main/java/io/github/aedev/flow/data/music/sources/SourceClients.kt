package io.github.aedev.flow.data.music.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** A request the site refused because of who asked: SoundCloud's answer to a stale client id. */
internal class SourceRefusedException(
    message: String,
) : IOException(message)

/** One plain GET or POST as a browser would send it, the body on success; nothing personal goes out. */
internal fun OkHttpClient.fetch(
    url: String,
    postJson: String? = null,
): String {
    val request =
        Request
            .Builder()
            .url(url)
            .header("User-Agent", BROWSER_AGENT)
            .apply { if (postJson != null) post(postJson.toRequestBody(JSON_TYPE)) }
            .build()
    newCall(request).execute().use { response ->
        if (response.code == 401 || response.code == 403) throw SourceRefusedException("${response.code} from ${request.url.host}")
        if (!response.isSuccessful) throw IOException("${response.code} from ${request.url.host}")
        return response.body.string()
    }
}

private const val BROWSER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
private val JSON_TYPE = "application/json".toMediaType()

/**
 * Flow's own SoundCloud client: search, a shared link, and a song's stream, through the web API
 * the site uses. The site's public client id is read from its scripts once per run and read again
 * when SoundCloud stops taking it.
 */
@Singleton
class SoundCloudClient
    @Inject
    constructor(
        private val http: OkHttpClient,
    ) {
        private val idLock = Mutex()

        @Volatile
        private var clientId: String? = null

        suspend fun search(
            query: String,
            limit: Int = SEARCH_LIMIT,
        ): List<SourceSong> =
            withClientId { id ->
                val url =
                    "$API/search/tracks"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("q", query)
                        .addQueryParameter("limit", limit.toString())
                        .addQueryParameter("client_id", id)
                        .build()
                SoundCloudJson.songs(http.fetch(url.toString()))
            }

        /** The song a soundcloud.com link names; null when it is not one playable track. */
        suspend fun resolve(link: String): SourceSong? =
            withClientId { id ->
                val url =
                    "$API/resolve"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("url", link)
                        .addQueryParameter("client_id", id)
                        .build()
                SoundCloudJson.songs(http.fetch(url.toString())).singleOrNull()
            }

        /** SoundCloud's own "related tracks" for [trackId], the list its player keeps going with. */
        suspend fun related(
            trackId: Long,
            limit: Int = RELATED_LIMIT,
        ): List<SourceSong> =
            withClientId { id ->
                val url =
                    "$API/tracks/$trackId/related"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("limit", limit.toString())
                        .addQueryParameter("client_id", id)
                        .build()
                SoundCloudJson.songs(http.fetch(url.toString()))
            }

        /** Where [trackId] streams from right now: SoundCloud signs each address for a short while. */
        suspend fun stream(trackId: Long): SourceStream =
            withClientId { id ->
                val pick =
                    SoundCloudJson.pick(http.fetch("$API/tracks/$trackId?client_id=$id"))
                        ?: throw IOException("SoundCloud track $trackId has no full stream")
                val url =
                    pick.transcodingUrl
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("client_id", id)
                        .apply { pick.trackAuthorization?.let { addQueryParameter("track_authorization", it) } }
                        .build()
                val stream =
                    SoundCloudJson.streamUrl(http.fetch(url.toString())) ?: throw IOException("SoundCloud gave no stream for $trackId")
                SourceStream(stream, pick.isHls)
            }

        private suspend fun <T> withClientId(block: (String) -> T): T =
            withContext(Dispatchers.IO) {
                val id = clientId ?: freshClientId(stale = null)
                try {
                    block(id)
                } catch (_: SourceRefusedException) {
                    block(freshClientId(stale = id))
                }
            }

        private suspend fun freshClientId(stale: String?): String =
            idLock.withLock {
                clientId?.takeIf { it != stale }?.let { return it }
                val scripts = SoundCloudJson.scriptUrls(http.fetch(SITE)).take(MAX_SCRIPTS)
                val found = scripts.firstNotNullOfOrNull { runCatching { SoundCloudJson.clientIdIn(http.fetch(it)) }.getOrNull() }
                found?.also { clientId = it } ?: throw IOException("SoundCloud's client id was not in its scripts")
            }

        private companion object {
            const val SITE = "https://soundcloud.com/"
            const val API = "https://api-v2.soundcloud.com"
            const val SEARCH_LIMIT = 30
            const val RELATED_LIMIT = 20
            const val MAX_SCRIPTS = 8
        }
    }

/** Flow's own Bandcamp client: search, a shared link, and a song's MP3. */
@Singleton
class BandcampClient
    @Inject
    constructor(
        private val http: OkHttpClient,
    ) {
        suspend fun search(query: String): List<SourceSong> =
            withContext(Dispatchers.IO) {
                BandcampJson.searchSongs(http.fetch(SEARCH, postJson = BandcampJson.searchRequest(query)))
            }

        /** The song a Bandcamp track page shows; null for an album or any other page. */
        suspend fun resolve(link: String): SourceSong? =
            withContext(Dispatchers.IO) {
                BandcampJson.pageSong(http.fetch(link), link)
            }

        /**
         * Bandcamp's "you may also like" for the release at [pageUrl]: each recommended release's
         * featured track, or its first track Bandcamp lets anyone hear.
         */
        suspend fun recommended(
            pageUrl: String,
            limit: Int = RECOMMENDED_LIMIT,
        ): List<SourceSong> =
            withContext(Dispatchers.IO) {
                val links = BandcampJson.recommendedLinks(http.fetch(pageUrl), pageUrl).take(limit)
                coroutineScope {
                    links
                        .map { link -> async { runCatching { BandcampJson.featuredSong(http.fetch(link), link) }.getOrNull() } }
                        .awaitAll()
                        .filterNotNull()
                }
            }

        suspend fun stream(
            bandId: Long,
            trackId: Long,
        ): SourceStream =
            withContext(Dispatchers.IO) {
                val url =
                    BandcampJson.detailsStream(http.fetch(BandcampJson.detailsUrl(bandId, trackId)))
                        ?: throw IOException("Bandcamp track $trackId is not free to stream")
                SourceStream(url, isHls = false)
            }

        private companion object {
            const val SEARCH = "https://bandcamp.com/api/bcsearch_public_api/1/autocomplete_elastic"
            const val RECOMMENDED_LIMIT = 6
        }
    }
