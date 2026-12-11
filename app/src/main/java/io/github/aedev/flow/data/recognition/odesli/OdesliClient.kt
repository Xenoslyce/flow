package io.github.aedev.flow.data.recognition.odesli

import io.github.aedev.flow.data.recognition.RecognitionResult
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Keyless song.link lookup. A failed or slow call never blocks the recognition result. */
@Singleton
class OdesliClient
    @Inject
    constructor(
        okHttpClient: OkHttpClient,
    ) {
        private val client by lazy {
            HttpClient(OkHttp) {
                engine { preconfigured = okHttpClient }
                install(ContentNegotiation) {
                    json(
                        Json {
                            isLenient = true
                            ignoreUnknownKeys = true
                        },
                    )
                }
                expectSuccess = false
            }
        }

        suspend fun links(result: RecognitionResult): OdesliLinks? {
            val source =
                result.appleMusicUrl
                    ?: result.spotifyUrl
                    ?: result.youtubeVideoId?.let { "https://music.youtube.com/watch?v=$it" }
                    ?: return null
            return lookup(source)?.toLinks()
        }

        /**
         * The YouTube Music page of a Spotify, Apple Music or Deezer song or album link: a watch link
         * for a song, a playlist link for an album. A song song.link only knows on YouTube still gets
         * a YouTube Music watch link, so it plays as music.
         */
        suspend fun youtubeUrlFor(url: String): String? {
            val byPlatform = lookup(url)?.linksByPlatform ?: return null
            byPlatform[LinkPlatform.YOUTUBE_MUSIC.key]?.url?.let { return it }
            return byPlatform[LinkPlatform.YOUTUBE.key]?.url?.let(::youtubeVideoId)?.let { "https://music.youtube.com/watch?v=$it" }
        }

        private suspend fun lookup(url: String): OdesliResponseJson? =
            try {
                withTimeout(TIMEOUT_MS) {
                    val response =
                        client.get("https://api.odesli.co/v1-alpha.1/links") {
                            parameter("url", url)
                            parameter("userCountry", Locale.getDefault().country.lowercase())
                            parameter("songIfSingle", "true")
                        }
                    if (!response.status.isSuccess()) return@withTimeout null
                    response.body<OdesliResponseJson>()
                }
            } catch (ce: CancellationException) {
                if (ce is TimeoutCancellationException) null else throw ce
            } catch (e: Exception) {
                null
            }

        private companion object {
            const val TIMEOUT_MS = 4_000L
        }
    }
