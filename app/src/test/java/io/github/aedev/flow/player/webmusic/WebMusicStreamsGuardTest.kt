package io.github.aedev.flow.player.webmusic

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.io.IOException
import java.util.Collections

/** The stream resolution guard: a malformed external id is unavailable and is never fetched. */
class WebMusicStreamsGuardTest {
    @Test
    fun `a malformed external id is unavailable and asks nothing of its site`() {
        val fake = CountingHttp()
        val streams = webMusicStreams(fake)

        for (id in listOf("bandcamp_abc", "bandcamp_1_2_3", "soundcloud_x", "soundcloud_42_extra")) {
            val error = runBlocking { streamError(streams, id) }
            assertThat(error).isInstanceOf(IOException::class.java)
        }

        assertThat(fake.urls).isEmpty()
        assertThat(streams.lastProblem("bandcamp_abc")).isEqualTo("Bad Bandcamp id bandcamp_abc")
        assertThat(streams.lastProblem("soundcloud_x")).isEqualTo("Bad SoundCloud id soundcloud_x")
    }

    @Test
    fun `an id from no external source is refused without a fetch`() {
        val fake = CountingHttp()
        val streams = webMusicStreams(fake)

        val youTube = runBlocking { streamError(streams, "dQw4w9WgXcQ") }
        assertThat(youTube?.message).isEqualTo("dQw4w9WgXcQ is not a SoundCloud or Bandcamp song")

        val local = runBlocking { streamError(streams, "local_7") }
        assertThat(local?.message).isEqualTo("local_7 is not a SoundCloud or Bandcamp song")
        assertThat(fake.urls).isEmpty()
    }

    private suspend fun streamError(
        streams: WebMusicStreams,
        id: String,
    ): IOException? =
        try {
            streams.stream(id)
            null
        } catch (e: IOException) {
            e
        }

    private fun webMusicStreams(fake: CountingHttp): WebMusicStreams {
        val http = OkHttpClient.Builder().addInterceptor(fake).build()
        return WebMusicStreams(mockk<Context>(), SoundCloudClient(http), BandcampClient(http), http)
    }

    /** Counts every request either client makes, so a guard that fetched anyway cannot hide. */
    private class CountingHttp : Interceptor {
        val urls = Collections.synchronizedList(mutableListOf<String>())

        override fun intercept(chain: Interceptor.Chain): Response {
            urls += chain.request().url.toString()
            return Response
                .Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{}".toResponseBody())
                .build()
        }
    }
}
