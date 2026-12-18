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
import java.util.concurrent.ConcurrentHashMap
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
    agent: String = BROWSER_AGENT,
): String {
    val request =
        Request
            .Builder()
            .url(url)
            .header("User-Agent", agent)
            .apply { if (postJson != null) post(postJson.toRequestBody(JSON_TYPE)) }
            .build()
    newCall(request).execute().use { response ->
        if (response.code == 401 || response.code == 403) throw SourceRefusedException("${response.code} from ${request.url.host}")
        if (!response.isSuccessful) throw IOException("${response.code} from ${request.url.host}")
        return response.body.string()
    }
}

/**
 * Where [url] sends a request without following it: the Location of a redirect, else [url] itself
 * when it answers with the file. Bandcamp's stream redirect is read this way, as Bandcamp Player
 * reads it, so the player opens the file server directly.
 */
internal fun OkHttpClient.redirectTarget(
    url: String,
    agent: String = BROWSER_AGENT,
): String {
    val client = newBuilder().followRedirects(false).followSslRedirects(false).build()
    val request =
        Request
            .Builder()
            .url(url)
            .header("User-Agent", agent)
            .build()
    client.newCall(request).execute().use { response ->
        if (response.isRedirect) {
            val location = response.header("Location") ?: throw IOException("${response.code} from ${request.url.host} named no file")
            return request.url.resolve(location)?.toString() ?: throw IOException("Bad file address from ${request.url.host}")
        }
        if (response.code == 401 || response.code == 403) throw SourceRefusedException("${response.code} from ${request.url.host}")
        if (!response.isSuccessful) throw IOException("${response.code} from ${request.url.host}")
        // Fork: a check page is no song, and the player would only fail to read it.
        if (response.body.contentType()?.subtype == "html") throw IOException("${request.url.host} sent a web page, not the song")
        return url
    }
}

/** A phone browser's agent, for requests the sites answer the same whoever asks. */
internal const val BROWSER_AGENT =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0 Mobile Safari/537.36"

/**
 * A desktop browser's agent. soundcloud.com sends a phone to its phone site, whose page has none
 * of the scripts the client id sits in, so the full site is asked for as a desktop would.
 */
internal const val DESKTOP_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0"
private val JSON_TYPE = "application/json".toMediaType()

/**
 * Flow's own SoundCloud client: search, a shared link, and a song's stream, through the web API
 * the site uses. The site's public client id is read once per run and read again when SoundCloud
 * stops taking it: from the desktop page or its scripts, as NewPipe and cobalt do, else from the
 * phone site's own page data, as Grayjay does.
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

        /**
         * SoundCloud's own charts, all genres: [kind] "trending" is the site's New & hot list and
         * "top" its Top 50. The endpoint and its row shape are the ones NewPipe's charts page reads.
         */
        suspend fun charts(
            kind: String = CHART_TRENDING,
            limit: Int = CHART_LIMIT,
        ): List<SourceSong> =
            withClientId { id ->
                val url =
                    "$API/charts"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("genre", CHART_ALL_GENRES)
                        .addQueryParameter("kind", kind)
                        .addQueryParameter("limit", limit.toString())
                        .addQueryParameter("client_id", id)
                        .build()
                SoundCloudJson.chartSongs(http.fetch(url.toString()))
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

        /** One api-v2 answer at [path] with [query], for the artist and set pages. */
        internal suspend fun read(
            path: String,
            query: Map<String, String> = emptyMap(),
        ): String =
            withClientId { id ->
                val url = "$API/$path".toHttpUrl().newBuilder()
                query.forEach { (key, value) -> url.addQueryParameter(key, value) }
                http.fetch(url.addQueryParameter("client_id", id).build().toString())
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
                // The phone site names the id in its own page data, one fetch; the desktop scripts are the fallback.
                val found =
                    runCatching { SoundCloudJson.clientIdInPage(http.fetch(PHONE_SITE)) }.getOrNull()
                        ?: runCatching { fromDesktopSite() }.getOrNull()
                found?.also { clientId = it } ?: throw IOException("SoundCloud's client id was not on its pages or in its scripts")
            }

        private fun fromDesktopSite(): String? {
            val html = http.fetch(SITE, agent = DESKTOP_AGENT)
            SoundCloudJson.clientIdInPage(html)?.let { return it }
            return SoundCloudJson.scriptUrls(html).take(MAX_SCRIPTS).firstNotNullOfOrNull { script ->
                runCatching { SoundCloudJson.clientIdIn(http.fetch(script, agent = DESKTOP_AGENT)) }.getOrNull()
            }
        }

        companion object {
            const val CHART_TRENDING = "trending"
            const val CHART_TOP = "top"
            private const val CHART_ALL_GENRES = "soundcloud:genres:all-music"
            private const val CHART_LIMIT = 30
            private const val SITE = "https://soundcloud.com/"
            private const val PHONE_SITE = "https://m.soundcloud.com/"
            private const val API = "https://api-v2.soundcloud.com"
            private const val SEARCH_LIMIT = 30
            private const val RELATED_LIMIT = 20
            private const val MAX_SCRIPTS = 8
        }
    }

/**
 * Flow's own Bandcamp client: search, a shared link, and a song's MP3. Search gives no lengths,
 * so the first rows' details are read beside it; a track's MP3 comes from the details the Bandcamp
 * app reads, else from the track page's own player, as NewPipe reads it.
 */
@Singleton
class BandcampClient
    @Inject
    constructor(
        private val http: OkHttpClient,
    ) {
        /** Track pages seen this run, by full Bandcamp id, for the page a stream falls back to. */
        private val pages = ConcurrentHashMap<String, String>()

        /** Details read this run, by full Bandcamp id: a song's length and cover do not change. */
        private val details = ConcurrentHashMap<String, SourceSong>()

        /** Stream addresses the details gave this run, by full Bandcamp id, with when they were read. */
        private val streams = ConcurrentHashMap<String, Pair<String, Long>>()

        /** Search's track rows; the first [detailed] get their length and album from their details. */
        suspend fun search(
            query: String,
            detailed: Int = DETAILED_ROWS,
        ): List<SourceSong> =
            withContext(Dispatchers.IO) {
                val found = remember(BandcampJson.searchSongs(http.fetch(SEARCH, postJson = BandcampJson.searchRequest(query))))
                found.take(detailed).let { detailed(it) } + found.drop(detailed)
            }

        /** [songs] with the length, cover and album their details give, read side by side. */
        suspend fun detailed(songs: List<SourceSong>): List<SourceSong> =
            withContext(Dispatchers.IO) {
                coroutineScope { songs.map { song -> async { withDetails(song) } }.awaitAll() }
            }

        /** The song a Bandcamp track page shows; null for an album or any other page. */
        suspend fun resolve(link: String): SourceSong? =
            withContext(Dispatchers.IO) {
                BandcampJson.pageSong(http.fetch(link), link)?.also { remember(listOf(it)) }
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
                featuredSongs(BandcampJson.recommendedLinks(http.fetch(pageUrl), pageUrl).take(limit))
            }

        /**
         * Bandcamp's discover list, as songs: each release's featured track, read from its page.
         * [sort] is "top" for best selling, "new" for new arrivals, "rec" for staff picks.
         */
        suspend fun discover(
            sort: String = DISCOVER_TOP,
            limit: Int = DISCOVER_LIMIT,
        ): List<SourceSong> =
            withContext(Dispatchers.IO) {
                featuredSongs(BandcampJson.discoverLinks(http.fetch(BandcampJson.discoverUrl(sort))).take(limit))
            }

        /** Each release page's featured song, read side by side; pages that let nothing play are left out. */
        private suspend fun featuredSongs(links: List<String>): List<SourceSong> {
            val songs =
                coroutineScope {
                    links
                        .map { link -> async { runCatching { BandcampJson.featuredSong(http.fetch(link), link) }.getOrNull() } }
                        .awaitAll()
                        .filterNotNull()
                }
            return remember(songs)
        }

        suspend fun stream(
            bandId: Long,
            trackId: Long,
        ): SourceStream =
            withContext(Dispatchers.IO) {
                val key = ExternalMusicIds.bandcamp(bandId, trackId)
                val known = streams.remove(key)?.takeIf { (_, at) -> System.currentTimeMillis() - at < STREAM_FRESH_MS }?.first
                val url =
                    known
                        ?: readDetails(bandId, trackId) { body -> BandcampJson.detailsStream(body) }
                        ?: pages[key]?.let { page -> runCatching { BandcampJson.pageStream(http.fetch(page)) }.getOrNull() }
                        ?: throw IOException("Bandcamp gave no free stream for track $trackId")
                streams.remove(key)
                // The details name Bandcamp's own redirect; the player is handed the file server it points to.
                SourceStream(if (BandcampJson.isStreamRedirect(url)) http.redirectTarget(url) else url, isHls = false)
            }

        /**
         * The first of a track's details answers that [read] can use: the app API as the Bandcamp
         * app asks it, then posted as Camper asks it, then the older version NewPipe asks. Each
         * answer also keeps the song's facts and stream address, so a row played next asks nothing.
         */
        private fun <T> readDetails(
            bandId: Long,
            trackId: Long,
            read: (String) -> T?,
        ): T? {
            val key = ExternalMusicIds.bandcamp(bandId, trackId)
            val asks =
                listOf(
                    { http.fetch(BandcampJson.detailsUrl(bandId, trackId, BandcampJson.DETAILS_VERSIONS[0])) },
                    { http.fetch(BandcampJson.DETAILS_POST_URL, postJson = BandcampJson.detailsRequest(bandId, trackId)) },
                    { http.fetch(BandcampJson.detailsUrl(bandId, trackId, BandcampJson.DETAILS_VERSIONS[1])) },
                )
            return asks.firstNotNullOfOrNull { ask ->
                runCatching {
                    val body = ask()
                    BandcampJson.detailsSong(body)?.let { details[key] = it }
                    BandcampJson.detailsStream(body)?.let { streams[key] = it to System.currentTimeMillis() }
                    read(body)
                }.getOrNull()
            }
        }

        /** [song] with the credit, length, cover and album its details give; as it was when they cannot be read. */
        private fun withDetails(song: SourceSong): SourceSong {
            val (bandId, trackId) = ExternalMusicIds.bandcampIds(song.id) ?: return song
            val key = ExternalMusicIds.bandcamp(bandId, trackId)
            val read = details[key] ?: readDetails(bandId, trackId) { body -> BandcampJson.detailsSong(body) } ?: return song
            return song.copy(
                // The details name the track's credited artist; search names only the account that posted it.
                artist = read.artist.takeIf { it.isNotBlank() } ?: song.artist,
                durationSeconds = read.durationSeconds.takeIf { it > 0 } ?: song.durationSeconds,
                artworkUrl = song.artworkUrl.ifEmpty { read.artworkUrl },
                album = song.album.ifEmpty { read.album },
                year = song.year ?: read.year,
            )
        }

        /** One app API answer, posted when [body] is given, for the artist and release pages. */
        internal suspend fun api(
            url: String,
            body: String? = null,
        ): String = withContext(Dispatchers.IO) { http.fetch(url, postJson = body) }

        private fun remember(songs: List<SourceSong>): List<SourceSong> {
            songs.forEach { song ->
                val (bandId, trackId) = ExternalMusicIds.bandcampIds(song.id) ?: return@forEach
                if (song.pageUrl.startsWith("https://")) pages[ExternalMusicIds.bandcamp(bandId, trackId)] = song.pageUrl
            }
            return songs
        }

        companion object {
            const val DISCOVER_TOP = "top"
            const val DISCOVER_NEW = "new"
            private const val DISCOVER_LIMIT = 12
            private const val SEARCH = "https://bandcamp.com/api/bcsearch_public_api/1/autocomplete_elastic"
            private const val RECOMMENDED_LIMIT = 6
            private const val DETAILED_ROWS = 10

            /** Less than the minutes a details stream address stays signed for. */
            private const val STREAM_FRESH_MS = 10 * 60_000L
        }
    }
