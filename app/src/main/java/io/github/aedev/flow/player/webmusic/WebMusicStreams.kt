package io.github.aedev.flow.player.webmusic

import android.content.Context
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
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

        suspend fun stream(id: String): SourceStream {
            val now = SystemClock.elapsedRealtime()
            resolved[id]?.takeIf { it.second > now }?.let { return it.first }
            val kind = ExternalMusicIds.kindOf(id) ?: throw IOException("$id is not a SoundCloud or Bandcamp song")
            val stream =
                when (kind) {
                    MusicSourceKind.SOUNDCLOUD -> {
                        soundCloud.stream(ExternalMusicIds.soundCloudTrackId(id) ?: throw IOException("Bad SoundCloud id $id"))
                    }

                    MusicSourceKind.BANDCAMP -> {
                        val (band, track) = ExternalMusicIds.bandcampIds(id) ?: throw IOException("Bad Bandcamp id $id")
                        bandcamp.stream(band, track)
                    }
                }
            resolved[id] = stream to now + keepFor(kind)
            return stream
        }

        /** Sources that open each `webmusic:` address as the song's stream and pass every other address through. */
        @UnstableApi
        fun mediaSourceFactory(): DefaultMediaSourceFactory {
            val network = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(http))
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

        private companion object {
            const val SOUNDCLOUD_KEEP_MS = 3 * 60_000L
            const val BANDCAMP_KEEP_MS = 20 * 60_000L
        }
    }

/** Whether this source's songs play as HLS, which the player must know when it builds their items. */
internal fun MusicSourceKind.streamsHls(): Boolean = this == MusicSourceKind.SOUNDCLOUD
