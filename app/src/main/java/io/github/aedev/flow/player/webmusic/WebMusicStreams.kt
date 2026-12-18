package io.github.aedev.flow.player.webmusic

import android.content.Context
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.DESKTOP_AGENT
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where SoundCloud and Bandcamp songs stream from, and the player's sources for them. A song's
 * `webmusic:` address turns into its stream just before the player opens it, so a queue never holds
 * an address that has expired. SoundCloud streams AAC over HLS; Bandcamp a plain MP3.
 */
@Singleton
class WebMusicStreams
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
        private val http: OkHttpClient,
    ) {
        private val resolved = ConcurrentHashMap<String, Pair<SourceStream, Long>>()

        /** The last address each song opened, and the last problem it hit, for its Details page. */
        private val opened = ConcurrentHashMap<String, String>()
        private val problems = ConcurrentHashMap<String, String>()

        suspend fun stream(id: String): SourceStream {
            // Trust boundary: only an id whose numeric tail parses may become a fetch. A malformed external
            // id, such as one a restored queue still carries for display, is unavailable here, never asked of its site.
            if (!ExternalMusicIds.isWellFormed(id)) {
                val problem =
                    when (ExternalMusicIds.kindOf(id)) {
                        MusicSourceKind.SOUNDCLOUD -> "Bad SoundCloud id $id"
                        MusicSourceKind.BANDCAMP -> "Bad Bandcamp id $id"
                        null -> "$id is not a SoundCloud or Bandcamp song"
                    }
                if (ExternalMusicIds.isExternal(id)) noteProblem(id, problem)
                throw IOException(problem)
            }
            val now = SystemClock.elapsedRealtime()
            resolved[id]?.takeIf { it.second > now }?.let { return it.first }
            val kind = ExternalMusicIds.kindOf(id) ?: throw IOException("$id is not a SoundCloud or Bandcamp song")
            val stream =
                try {
                    when (kind) {
                        MusicSourceKind.SOUNDCLOUD -> {
                            soundCloud.stream(ExternalMusicIds.soundCloudTrackId(id) ?: throw IOException("Bad SoundCloud id $id"))
                        }

                        MusicSourceKind.BANDCAMP -> {
                            val (band, track) = ExternalMusicIds.bandcampIds(id) ?: throw IOException("Bad Bandcamp id $id")
                            bandcamp.stream(band, track)
                        }
                    }
                } catch (e: IOException) {
                    noteProblem(id, e.message ?: e.javaClass.simpleName)
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Fork: any other failure is still the site's answer, shown on Details and read by the player as one.
                    noteProblem(id, e.message ?: e.javaClass.simpleName)
                    throw IOException(e.message, e)
                }
            resolved[id] = stream to now + keepFor(kind)
            opened[id] = withoutQuery(stream.url)
            return stream
        }

        /** The host and path [id] last streamed from; the signed query is left off. Null before it played. */
        fun openedAddress(id: String): String? = opened[id]

        /** What last stopped [id] from playing, in the words of the site or the player. */
        fun lastProblem(id: String): String? = problems[id]

        fun noteProblem(
            id: String,
            problem: String,
        ) {
            problems[id] = problem.take(PROBLEM_CHARS)
        }

        /**
         * Drops [id]'s stream, so the next open asks its site again: a SoundCloud playlist's parts are
         * signed for minutes only, and a player error is how an expired one shows.
         */
        fun forget(id: String) {
            resolved.remove(id)
        }

        /**
         * Sources that open each `webmusic:` address as the song's stream and pass every other address
         * through. They ask as a desktop browser does, as NewPipe's player does, since a site's file
         * servers may turn away a request that names no browser.
         */
        @UnstableApi
        fun mediaSourceFactory(): DefaultMediaSourceFactory {
            // A song outlasts the app client's whole-call limit and has no place in its page cache.
            val streaming =
                http
                    .newBuilder()
                    .cache(null)
                    .callTimeout(0, TimeUnit.SECONDS)
                    .build()
            val network = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(streaming).setUserAgent(DESKTOP_AGENT))
            val resolving =
                ResolvingDataSource.Factory(network) { spec ->
                    val id = ExternalMusicIds.idOfStream(spec.uri.toString()) ?: return@Factory spec
                    spec.withUri(runBlocking(Dispatchers.IO) { stream(id) }.url.toUri())
                }
            return DefaultMediaSourceFactory(resolving)
        }

        /** Less than each site signs its addresses for, so a replay asks again before one runs out. */
        private fun keepFor(kind: MusicSourceKind): Long =
            when (kind) {
                MusicSourceKind.SOUNDCLOUD -> SOUNDCLOUD_KEEP_MS
                MusicSourceKind.BANDCAMP -> BANDCAMP_KEEP_MS
            }

        private fun withoutQuery(url: String): String = url.substringBefore('?').substringBefore('#')

        private companion object {
            const val PROBLEM_CHARS = 240
            const val SOUNDCLOUD_KEEP_MS = 3 * 60_000L
            const val BANDCAMP_KEEP_MS = 20 * 60_000L
        }
    }

/** Whether this source's songs play as HLS, which the player must know when it builds their items. */
internal fun MusicSourceKind.streamsHls(): Boolean = this == MusicSourceKind.SOUNDCLOUD

/**
 * A player error in a line: its code's name, then what its causes say, such as the status a
 * file server answered with. Nothing signed is in it, since the causes name no address.
 */
internal fun playbackProblem(error: PlaybackException): String {
    val causes =
        generateSequence(error.cause) { it.cause }
            .take(MAX_CAUSES)
            .mapNotNull {
                it.message
                    ?.lineSequence()
                    ?.firstOrNull()
                    ?.takeIf(String::isNotBlank)
            }.filterNot { "://" in it }
            .distinct()
            .toList()
    return (listOf(error.errorCodeName) + causes).joinToString(": ")
}

private const val MAX_CAUSES = 4
