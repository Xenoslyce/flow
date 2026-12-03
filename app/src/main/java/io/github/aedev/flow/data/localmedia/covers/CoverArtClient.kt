package io.github.aedev.flow.data.localmedia.covers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import io.github.aedev.flow.BuildConfig
import io.github.aedev.flow.data.localmedia.sampleSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork: finds album covers on MusicBrainz and fetches them from the Cover Art Archive, only when
 * the user searches. MusicBrainz asks each app for at most one request a second and a User-Agent
 * naming the app, so calls queue one at a time with that gap, under Flow's public project page.
 */
@Singleton
class CoverArtClient
    @Inject
    constructor(
        client: OkHttpClient,
    ) {
        private val client =
            client
                .newBuilder()
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        private val gate = Mutex()
        private var lastCallAt = 0L

        /** Albums for the song: by its album tag first, then by its title when that finds none. Throws when MusicBrainz can't be reached. */
        suspend fun search(
            artist: String,
            album: String,
            title: String,
        ): List<CoverCandidate> {
            val albumQuery = MusicBrainzQuery.releaseGroups(artist, album)
            if (albumQuery != null) {
                val byAlbum = MusicBrainzResults.releaseGroups(musicBrainz("release-group", albumQuery))
                if (byAlbum.isNotEmpty()) return byAlbum
            }
            val titleQuery = MusicBrainzQuery.recordings(artist, title) ?: return emptyList()
            return MusicBrainzResults.recordings(musicBrainz("recording", titleQuery))
        }

        /** The group's front cover at artwork size, or null when the archive has none. */
        suspend fun download(candidate: CoverCandidate): ByteArray? =
            withContext(Dispatchers.IO) {
                val bytes = fetch(candidate.imageUrl(CoverCandidate.SAVED_PX)) ?: fetch(candidate.imageUrl(CoverCandidate.FALLBACK_PX))
                bytes?.let(::normalized)
            }

        private suspend fun musicBrainz(
            entity: String,
            query: String,
        ): String {
            val url =
                MUSICBRAINZ_API
                    .toHttpUrl()
                    .newBuilder()
                    .addPathSegment(entity)
                    .addQueryParameter("query", query)
                    .addQueryParameter("fmt", "json")
                    .addQueryParameter("limit", SEARCH_LIMIT.toString())
                    .build()
            return gate.withLock {
                val wait = lastCallAt + MIN_GAP_MS - SystemClock.elapsedRealtime()
                if (wait > 0) delay(wait)
                try {
                    withContext(Dispatchers.IO) {
                        client.newCall(request(url.toString()).header("Accept", "application/json").build()).execute().use { response ->
                            if (!response.isSuccessful) throw IOException("MusicBrainz answered ${response.code}")
                            response.body.string()
                        }
                    }
                } finally {
                    lastCallAt = SystemClock.elapsedRealtime()
                }
            }
        }

        /**
         * Follows the archive's redirects to the image itself, over HTTPS even where a hop names
         * plain HTTP, and reads at most [MAX_IMAGE_BYTES].
         */
        private fun fetch(start: String): ByteArray? {
            var url = start
            repeat(MAX_REDIRECTS) {
                client.newCall(request(url).build()).execute().use { response ->
                    when {
                        response.isRedirect -> {
                            val next = response.header("Location")?.let { response.request.url.resolve(it) } ?: return null
                            val secure =
                                if (next.scheme == "http") {
                                    next
                                        .newBuilder()
                                        .scheme("https")
                                        .port(HTTPS_PORT)
                                        .build()
                                } else {
                                    next
                                }
                            url = secure.toString()
                        }

                        response.isSuccessful -> {
                            val body = response.body
                            if (body.contentLength() > MAX_IMAGE_BYTES) return null
                            val bytes = body.byteStream().use { it.readAtMost(MAX_IMAGE_BYTES + 1) }
                            return bytes.takeIf { it.size in 1..MAX_IMAGE_BYTES }
                        }

                        else -> {
                            return null
                        }
                    }
                }
            }
            return null
        }

        private fun request(url: String): Request.Builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)

        /** Only an image Android can decode is kept, re-encoded when it is larger than artwork needs. */
        private fun normalized(bytes: ByteArray): ByteArray? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            if (bytes.size <= MAX_KEPT_BYTES && bounds.outMimeType == "image/jpeg") return bytes
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, KEPT_SIZE_PX) }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
            return ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, KEPT_JPEG_QUALITY, out)
                bitmap.recycle()
                out.toByteArray()
            }
        }

        private fun InputStream.readAtMost(limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            var total = 0
            while (total < limit) {
                val read = read(buffer, 0, minOf(buffer.size, limit - total))
                if (read < 0) break
                out.write(buffer, 0, read)
                total += read
            }
            return out.toByteArray()
        }

        private companion object {
            const val MUSICBRAINZ_API = "https://musicbrainz.org/ws/2/"
            val USER_AGENT = "Flow/${BuildConfig.VERSION_NAME.substringBefore('+')} ( https://github.com/Flow-Tube/Flow )"
            const val SEARCH_LIMIT = 10
            const val MIN_GAP_MS = 1_100L
            const val CALL_TIMEOUT_SECONDS = 20L
            const val MAX_REDIRECTS = 5
            const val HTTPS_PORT = 443
            const val MAX_IMAGE_BYTES = 15 * 1024 * 1024
            const val MAX_KEPT_BYTES = 512 * 1024
            const val KEPT_SIZE_PX = 1024
            const val KEPT_JPEG_QUALITY = 90
            const val BUFFER_BYTES = 64 * 1024
        }
    }
