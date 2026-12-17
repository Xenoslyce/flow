package io.github.aedev.flow.data.music.sources

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Test
import java.util.Collections

/**
 * Bandcamp's caches keyed by the full Bandcamp id: two bands can hold tracks that share one
 * track id, so a key of track id alone serves the first band's song, page and stream to the second.
 */
class BandcampCacheKeyTest {
    @Test
    fun `details are cached per band and track, not per track alone`() =
        runTest {
            val fake = FakeBandcamp(withStream = true)
            val client = fake.client()

            val first = client.detailed(listOf(song(111L), song(333L)))
            assertThat(first.map { it.durationSeconds }).containsExactly(245, 100).inOrder()
            assertThat(first.map { it.album }).containsExactly("Album 111", "Album 333").inOrder()
            assertThat(fake.detailsCalls()).isEqualTo(2)

            // The same pairs again are read from the cache, each still its own band's details.
            val second = client.detailed(listOf(song(111L), song(333L)))
            assertThat(second.map { it.durationSeconds }).containsExactly(245, 100).inOrder()
            assertThat(second.map { it.album }).containsExactly("Album 111", "Album 333").inOrder()
            assertThat(fake.detailsCalls()).isEqualTo(2)
        }

    @Test
    fun `a details stream is consumed from the right band's cache entry`() =
        runTest {
            val fake = FakeBandcamp(withStream = true)
            val client = fake.client()

            // Reading the details primes each pair's stream address, as a search followed by a play does.
            client.detailed(listOf(song(111L), song(333L)))
            assertThat(fake.detailsCalls()).isEqualTo(2)

            assertThat(client.stream(111L, TRACK_ID).url).isEqualTo(streamUrl(111L))
            assertThat(client.stream(333L, TRACK_ID).url).isEqualTo(streamUrl(333L))
            assertThat(fake.detailsCalls()).isEqualTo(2)

            // On-use expiry is kept: the consumed address is asked for again on the next play.
            assertThat(client.stream(111L, TRACK_ID).url).isEqualTo(streamUrl(111L))
            assertThat(fake.detailsCalls()).isEqualTo(3)
        }

    @Test
    fun `stream fallback pages are cached per band and track, not per track alone`() =
        runTest {
            val fake = FakeBandcamp(withStream = false)
            val client = fake.client()

            val found = client.search("song")
            assertThat(found.map { it.id })
                .containsExactly(ExternalMusicIds.bandcamp(111L, TRACK_ID), ExternalMusicIds.bandcamp(333L, TRACK_ID))
                .inOrder()
            fake.clear()

            assertThat(client.stream(111L, TRACK_ID).url).isEqualTo(pageStreamUrl(111L))
            assertThat(client.stream(333L, TRACK_ID).url).isEqualTo(pageStreamUrl(333L))
            assertThat(fake.requestedUrls().filter { it.endsWith("/track/song") })
                .containsExactly(pageUrl(111L), pageUrl(333L))
                .inOrder()
        }
}

private const val TRACK_ID = 9001L

private val bandIdInBody = Regex("\"band_id\"\\s*:\\s*(\\d+)")

private const val SEARCH_BODY =
    """
    {"auto":{"results":[
    {"type":"t","id":9001,"name":"Song 111","band_id":111,"band_name":"Band 111","album_name":"Album 111",
    "art_id":111,"item_url_root":"https://b111.bandcamp.com","item_url_path":"https://b111.bandcamp.com/track/song"},
    {"type":"t","id":9001,"name":"Song 333","band_id":333,"band_name":"Band 333","album_name":"Album 333",
    "art_id":333,"item_url_root":"https://b333.bandcamp.com","item_url_path":"https://b333.bandcamp.com/track/song"}]}}
    """

private fun song(bandId: Long) =
    SourceSong(
        id = ExternalMusicIds.bandcamp(bandId, TRACK_ID),
        title = "Song $bandId",
        artist = "Band $bandId",
        artworkUrl = "",
        durationSeconds = 0,
        pageUrl = pageUrl(bandId),
        album = "",
    )

private fun pageUrl(bandId: Long): String = "https://b$bandId.bandcamp.com/track/song"

private fun streamUrl(bandId: Long): String = "https://t4.bcbits.com/stream/b$bandId/mp3-128/$TRACK_ID"

private fun pageStreamUrl(bandId: Long): String = "https://t4.bcbits.com/page$bandId/mp3-128/$TRACK_ID"

private fun durationFor(bandId: Long): Int =
    when (bandId) {
        111L -> 245
        333L -> 100
        else -> 42
    }

/** Answers Bandcamp's asks from the band and track they name, counting every request. */
private class FakeBandcamp(
    private val withStream: Boolean,
) : Interceptor {
    private val urls = Collections.synchronizedList(mutableListOf<String>())

    fun client(): BandcampClient = BandcampClient(OkHttpClient.Builder().addInterceptor(this).build())

    fun requestedUrls(): List<String> = synchronized(urls) { urls.toList() }

    fun detailsCalls(): Int = requestedUrls().count { "/tralbum_details" in it }

    fun clear() {
        synchronized(urls) { urls.clear() }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        urls += request.url.toString()
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(bodyFor(request).toResponseBody())
            .build()
    }

    private fun bodyFor(request: Request): String {
        val url = request.url.toString()
        return when {
            "bcsearch_public_api" in url -> SEARCH_BODY
            "/tralbum_details" in url -> detailsBody(bandIdOf(request))
            url == pageUrl(111L) -> pageHtml(111L)
            url == pageUrl(333L) -> pageHtml(333L)
            else -> "{}"
        }
    }

    private fun bandIdOf(request: Request): Long = request.url.queryParameter("band_id")?.toLongOrNull() ?: postedBandId(request)

    private fun postedBandId(request: Request): Long {
        val body = request.body ?: return 0L
        val buffer = Buffer()
        body.writeTo(buffer)
        return bandIdInBody
            .find(buffer.readUtf8())
            ?.groupValues
            ?.get(1)
            ?.toLongOrNull() ?: 0L
    }

    private fun detailsBody(bandId: Long): String {
        val stream = if (withStream) ",\"streaming_url\":{\"mp3-128\":\"${streamUrl(bandId)}\"}" else ""
        return """
        {"id":$TRACK_ID,"type":"t","title":"Song $bandId","tralbum_artist":"Band $bandId","art_id":$bandId,
        "album_title":"Album $bandId","release_date":1615075200,"bandcamp_url":"${pageUrl(bandId)}",
        "band":{"band_id":$bandId,"name":"Band $bandId"},
        "tracks":[{"track_id":$TRACK_ID,"title":"Song $bandId","duration":${durationFor(bandId)},"is_streamable":true$stream}]}
        """
    }

    private fun pageHtml(bandId: Long): String {
        val tralbum =
            """{"item_type":"track","trackinfo":[{"track_id":$TRACK_ID,"file":{"mp3-128":"${pageStreamUrl(bandId)}"}}]}"""
        return """<html><script data-tralbum="${tralbum.replace("\"", "&quot;")}"></script></html>"""
    }
}
