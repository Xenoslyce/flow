package io.github.aedev.flow.data.music.sources

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

/**
 * Hydration must adopt the track's own credit: Bandcamp search rows name the ACCOUNT
 * (band_name), while the details read names the track's credited artist (tralbum_artist).
 * A label-hosted guest track searched under the label keeps the label as its artist
 * forever if withDetails discards the read — the guest never reaches the guest's shelf
 * and every downstream identity decision uses the stale account credit (ULTRA-043, I04/I08).
 */
class BandcampHydrationCreditTest {
    @Test
    fun `details credit replaces the account name from search`() =
        runTest {
            val client = BandcampClient(OkHttpClient.Builder().addInterceptor(FakeDetails(creditedArtist = "Guest Performer")).build())

            val hydrated = client.detailed(listOf(searchSong()))

            assertThat(hydrated.single().artist).isEqualTo("Guest Performer")
            assertThat(hydrated.single().durationSeconds).isEqualTo(180)
        }

    @Test
    fun `blank details credit keeps the search credit`() =
        runTest {
            val client = BandcampClient(OkHttpClient.Builder().addInterceptor(FakeDetails(creditedArtist = "")).build())

            val hydrated = client.detailed(listOf(searchSong()))

            assertThat(hydrated.single().artist).isEqualTo("Label Account")
        }

    private fun searchSong() =
        SourceSong(
            id = ExternalMusicIds.bandcamp(55L, 7001L),
            title = "Guest Track",
            artist = "Label Account",
            artworkUrl = "",
            durationSeconds = 0,
            pageUrl = "https://label55.bandcamp.com/track/guest-track",
            album = "",
        )

    /** Answers the details ask with one credited artist; everything else is an empty body. */
    private class FakeDetails(
        private val creditedArtist: String,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request: Request = chain.request()
            val body =
                if ("/tralbum_details" in request.url.toString() || request.method == "POST") {
                    """
                    {"id":7001,"type":"t","title":"Guest Track","tralbum_artist":"$creditedArtist","art_id":55,
                    "album_title":"Compilation","release_date":1615075200,
                    "bandcamp_url":"https://label55.bandcamp.com/track/guest-track",
                    "band":{"band_id":55,"name":"Label Account"},
                    "tracks":[{"track_id":7001,"title":"Guest Track","duration":180,"is_streamable":true}]}
                    """
                } else {
                    "{}"
                }
            return Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody())
                .build()
        }
    }
}
