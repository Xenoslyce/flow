package io.github.aedev.flow.data.recommendation.catchup

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import io.github.aedev.flow.data.recommendation.music.mood.MoodCapture
import io.github.aedev.flow.data.video.storage.DownloadFiles
import io.github.aedev.flow.player.datasource.GoogleVideoRequestPolicy
import io.github.aedev.flow.player.error.StreamDenialClassifier
import io.github.aedev.flow.utils.MusicPlayerUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.ByteOrder

/** A stretch of a song's sound as mono samples at [rate]. */
internal class SongSound(
    val samples: FloatArray,
    val rate: Int,
)

/**
 * Fork (Milestone 2): the [MoodCapture.SECONDS] of a song the mood model listens to, fetched without playing it, for
 * the history catch-up. A song you've downloaded is read straight from its file. Any other takes the song's smallest
 * audio stream and reads only as far as it needs (about a third of a megabyte for most songs), decodes that on the
 * phone and keeps nothing: the part file is deleted straight after.
 */
internal object MoodHead {
    /** The listening stretch of a downloaded song, read from its file at [path] with no network. */
    suspend fun fromDownload(
        context: Context,
        path: String,
    ): SongSound? =
        withContext(Dispatchers.IO) {
            if (!DownloadFiles.exists(context, path)) return@withContext null
            val extractor = MediaExtractor()
            if (DownloadFiles.isDocument(path)) {
                extractor.setDataSource(context, Uri.parse(path), null)
            } else {
                extractor.setDataSource(path)
            }
            decode(extractor, seek = true)
        }

    suspend fun listen(
        client: OkHttpClient,
        videoId: String,
        scratch: File,
    ): SongSound? =
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(TIMEOUT_MS) {
                val playback = MusicPlayerUtils.playerResponseForPlayback(videoId).getOrNull() ?: return@withTimeoutOrNull null
                val format =
                    (playback.audioFormats + playback.format)
                        .filter { it.url != null && it.mimeType.startsWith("audio/") }
                        .minByOrNull { if (it.bitrate > 0) it.bitrate else Int.MAX_VALUE } ?: return@withTimeoutOrNull null
                val length = format.approxDurationMs?.toLongOrNull() ?: 0L
                val fromMs = if (length >= FROM_MS + MoodCapture.SECONDS * 1_000L) FROM_MS else 0L
                val untilMs = fromMs + MoodCapture.SECONDS * 1_000L
                val bitrate = if (format.bitrate > 0) format.bitrate.toLong() else FALLBACK_BITRATE
                val wanted = (untilMs + SLACK_MS) * bitrate / BITS_PER_BYTE / 1_000L + HEADER_BYTES
                val bytes = format.contentLength?.let { minOf(it, wanted) } ?: wanted
                val url = format.url ?: return@withTimeoutOrNull null
                val streamClient = StreamDenialClassifier.clientOf(url)
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .apply {
                            GoogleVideoRequestPolicy.headers(streamClient).forEach { (name, value) -> header(name, value) }
                            header("User-Agent", GoogleVideoRequestPolicy.userAgent(streamClient, playback.usedClient.userAgent))
                            header("Range", "bytes=0-${bytes - 1}")
                        }.build()
                val part = File(scratch, "mood_head_$videoId.part")
                try {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        part.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                    }
                    decode(MediaExtractor().apply { setDataSource(part.path) }, seek = false, fromUs = fromMs * MICROS)
                } finally {
                    part.delete()
                }
            }
        }

    /**
     * Decodes [MoodCapture.SECONDS] of the audio [extractor] holds into mono, from [fromUs], or from 30 s in when it's
     * a whole song long enough; null if there was no audio there or it took too long. [seek] jumps straight there,
     * which only a whole file can do; a part file is read from its start.
     */
    private fun decode(
        extractor: MediaExtractor,
        seek: Boolean,
        fromUs: Long = -1L,
    ): SongSound? {
        var codec: MediaCodec? = null
        try {
            val track =
                (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: return null
            extractor.selectTrack(track)
            val input = extractor.getTrackFormat(track)
            val length = if (input.containsKey(MediaFormat.KEY_DURATION)) input.getLong(MediaFormat.KEY_DURATION) else 0L
            val startUs =
                if (fromUs >=
                    0
                ) {
                    fromUs
                } else if (length >= (FROM_MS + MoodCapture.SECONDS * 1_000L) * MICROS) {
                    FROM_MS * MICROS
                } else {
                    0L
                }
            val untilUs = startUs + MoodCapture.SECONDS * 1_000_000L
            if (seek && startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(input, null, null, 0)
            decoder.start()
            var rate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val out = FloatCollector(rate * MoodCapture.SECONDS)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            val deadline = System.nanoTime() + DECODE_LIMIT_NS
            while (System.nanoTime() < deadline) {
                if (!inputDone) {
                    val slot = decoder.dequeueInputBuffer(WAIT_US)
                    if (slot >= 0) {
                        val buffer = decoder.getInputBuffer(slot)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(slot, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val slot = decoder.dequeueOutputBuffer(info, WAIT_US)
                when {
                    slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        rate = decoder.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = decoder.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }

                    slot >= 0 -> {
                        if (info.size > 0 && info.presentationTimeUs >= startUs) {
                            val pcm = decoder.getOutputBuffer(slot)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val frames = pcm.remaining() / channels
                            for (frame in 0 until frames) {
                                var sum = 0f
                                for (channel in 0 until channels) sum += pcm.get(frame * channels + channel)
                                out.add(sum / channels / Short.MAX_VALUE)
                            }
                        }
                        decoder.releaseOutputBuffer(slot, false)
                        val ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (ended || info.presentationTimeUs >= untilUs) break
                    }
                }
            }
            return out.takeIf { it.size >= rate * MIN_SECONDS }?.let { SongSound(it.toArray(), rate) }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** A growing float array, so 12 seconds of samples aren't boxed one by one. */
    private class FloatCollector(
        capacity: Int,
    ) {
        private var data = FloatArray(capacity)
        var size = 0
            private set

        fun add(value: Float) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = value
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }

    private const val FROM_MS = 30_000L
    private const val SLACK_MS = 4_000L
    private const val HEADER_BYTES = 96L * 1024
    private const val FALLBACK_BITRATE = 160_000L
    private const val BITS_PER_BYTE = 8L
    private const val MICROS = 1_000L
    private const val WAIT_US = 10_000L
    private const val MIN_SECONDS = 4
    private const val TIMEOUT_MS = 60_000L
    private const val DECODE_LIMIT_NS = 20_000_000_000L
}
