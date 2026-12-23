package io.github.aedev.flow.data.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.player.audio.LoudnessMeter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork: Flow's own measure of how loud each file on the device is, for the files that carry no
 * ReplayGain tags. A file is decoded once, off the main thread and one at a time, and read with
 * [LoudnessMeter]; a long one, such as a mix, by twenty windows spread through it. Levels are kept
 * in the app's own storage by the file's id and size, so a file is measured again only when it
 * changes, and a file that can't be read is left alone until the app restarts.
 */
@Singleton
class FileLoudness
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private class Level(
            val sizeBytes: Long,
            val lkfs: Float,
        )

        private val levels = ConcurrentHashMap<String, Level>()
        private val unreadable: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Suppress("OPT_IN_USAGE")
        private val work = Dispatchers.IO.limitedParallelism(1)

        @Volatile private var loaded = false
        private val book by lazy { File(context.noBackupFilesDir, BOOK_FILE) }

        // Fork: the stored levels are read at once, not on the first measure(), which waits behind another file's
        // decode; a file measured before used to start at the untagged level and jump mid-song after a restart.
        init {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { load() }
        }

        /** The level of the file [mediaId] in LKFS, once measured; null before. */
        fun knownLkfs(mediaId: String): Float? = levels[mediaId]?.lkfs

        /**
         * Measures the file [mediaId] unless it is already known for its current size. Returns its level,
         * or null for a file that is not on the device, can't be decoded or holds only silence.
         */
        suspend fun measure(mediaId: String): Float? {
            if (!LocalMediaIds.isLocal(mediaId) || mediaId in unreadable) return null
            return withContext(work) {
                if (!loaded) load()
                val uri = LocalMediaIds.audioUri(mediaId) ?: return@withContext null
                val size = sizeOf(uri) ?: return@withContext null
                levels[mediaId]?.takeIf { it.sizeBytes == size }?.let { return@withContext it.lkfs }
                val lkfs =
                    try {
                        withTimeoutOrNull(MEASURE_LIMIT_MS) { decode(uri) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Couldn't measure a file's loudness: ${e.message}")
                        null
                    }
                if (lkfs == null) {
                    unreadable += mediaId
                    return@withContext null
                }
                levels[mediaId] = Level(size, lkfs)
                runCatching { book.appendText("$mediaId\t$size\t$lkfs\n") }
                lkfs
            }
        }

        @Synchronized
        private fun load() {
            if (loaded) return
            loaded = true
            runCatching {
                if (!book.exists()) return
                book.forEachLine { line ->
                    val parts = line.split('\t')
                    val size = parts.getOrNull(1)?.toLongOrNull()
                    val lkfs = parts.getOrNull(2)?.toFloatOrNull()
                    if (parts.size == BOOK_COLUMNS && size != null && lkfs != null && lkfs.isFinite()) levels[parts[0]] = Level(size, lkfs)
                }
            }
        }

        private fun sizeOf(uri: Uri): Long? =
            runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }
                .getOrNull()
                ?.takeIf { it > 0 }

        private suspend fun decode(uri: Uri): Float? {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                val track =
                    (0 until extractor.trackCount).firstOrNull {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                    } ?: return null
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return null)
                codec = decoder
                decoder.configure(format, null, null, 0)
                decoder.start()
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
                val reader = PcmReader(format)
                for ((startUs, endUs) in windows(durationUs)) {
                    if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    reader.restart()
                    run(extractor, decoder, endUs, reader)
                    decoder.flush()
                }
                return reader.meter?.integratedLkfs()?.toFloat()
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                extractor.release()
            }
        }

        /** Decodes until [endUs] or the end of the file, feeding [reader]. */
        private suspend fun run(
            extractor: MediaExtractor,
            codec: MediaCodec,
            endUs: Long,
            reader: PcmReader,
        ) {
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val input = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (input >= 0) {
                        val buffer = codec.getInputBuffer(input) ?: return
                        val size = extractor.readSampleData(buffer, 0)
                        val timeUs = extractor.sampleTime
                        if (size < 0 || timeUs > endUs) {
                            codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(input, 0, size, timeUs, 0)
                            extractor.advance()
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    output >= 0 -> {
                        val buffer = codec.getOutputBuffer(output)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            reader.read(buffer)
                        }
                        codec.releaseOutputBuffer(output, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                    }

                    output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        reader.formatChanged(codec.outputFormat)
                    }
                }
            }
        }

        /** The stretches to measure: all of a song, or windows spread through a long one. */
        private fun windows(durationUs: Long): List<Pair<Long, Long>> {
            if (durationUs <= FULL_LIMIT_US) return listOf(0L to Long.MAX_VALUE)
            val step = durationUs / WINDOWS
            return (0 until WINDOWS).map { index ->
                val start = (step * index + (step - WINDOW_US) / 2).coerceAtLeast(0L)
                start to start + WINDOW_US
            }
        }

        /** The decoder's PCM as floats for the meter, in whichever encoding it puts out. */
        private class PcmReader(
            format: MediaFormat,
        ) {
            private var sampleRate = format.intOr(MediaFormat.KEY_SAMPLE_RATE, 0)
            private var channels = format.intOr(MediaFormat.KEY_CHANNEL_COUNT, 0)
            private var encoding = PCM_16BIT
            private var samples = FloatArray(0)
            var meter: LoudnessMeter? = null
                private set

            fun formatChanged(format: MediaFormat) {
                val rate = format.intOr(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                val count = format.intOr(MediaFormat.KEY_CHANNEL_COUNT, channels)
                encoding = format.intOr(MediaFormat.KEY_PCM_ENCODING, PCM_16BIT)
                // A meter keeps its blocks across windows, but not across a change of rate or channels.
                if (rate != sampleRate || count != channels) meter = null
                sampleRate = rate
                channels = count
            }

            fun restart() {
                meter?.restart()
            }

            fun read(buffer: ByteBuffer) {
                if (sampleRate <= 0 || channels <= 0) return
                val meter = meter ?: LoudnessMeter(sampleRate, channels).also { meter = it }
                val bytes = buffer.order(ByteOrder.LITTLE_ENDIAN)
                val count =
                    when (encoding) {
                        PCM_FLOAT -> bytes.remaining() / Float.SIZE_BYTES
                        PCM_32BIT -> bytes.remaining() / Int.SIZE_BYTES
                        PCM_24BIT -> bytes.remaining() / BYTES_24
                        PCM_8BIT -> bytes.remaining()
                        else -> bytes.remaining() / Short.SIZE_BYTES
                    }
                if (samples.size < count) samples = FloatArray(count)
                for (i in 0 until count) {
                    samples[i] =
                        when (encoding) {
                            PCM_FLOAT -> bytes.float
                            PCM_32BIT -> bytes.int / FULL_32
                            PCM_24BIT -> int24(bytes) / FULL_24
                            PCM_8BIT -> ((bytes.get().toInt() and BYTE_MASK) - HALF_8) / HALF_8.toFloat()
                            else -> bytes.short / FULL_16
                        }
                }
                meter.add(samples, count / channels)
            }

            private fun int24(bytes: ByteBuffer): Int {
                val low = bytes.get().toInt() and BYTE_MASK
                val mid = bytes.get().toInt() and BYTE_MASK
                val high = bytes.get().toInt()
                return (high shl 16) or (mid shl 8) or low
            }

            private companion object {
                // android.media.AudioFormat's encodings, named here since some are newer than the app's oldest Android.
                const val PCM_16BIT = 2
                const val PCM_8BIT = 3
                const val PCM_FLOAT = 4
                const val PCM_24BIT = 21
                const val PCM_32BIT = 22
                const val BYTES_24 = 3
                const val BYTE_MASK = 0xFF
                const val HALF_8 = 128
                const val FULL_16 = 32_768f
                const val FULL_24 = 8_388_608f
                const val FULL_32 = 2_147_483_648f

                fun MediaFormat.intOr(
                    key: String,
                    fallback: Int,
                ): Int = if (containsKey(key)) getInteger(key) else fallback
            }
        }

        private companion object {
            const val TAG = "FileLoudness"
            const val BOOK_FILE = "file_loudness.tsv"
            const val BOOK_COLUMNS = 3
            const val TIMEOUT_US = 10_000L
            const val MEASURE_LIMIT_MS = 90_000L

            /** A song up to ten minutes is read whole; a longer file by [WINDOWS] windows of [WINDOW_US]. */
            const val FULL_LIMIT_US = 600_000_000L
            const val WINDOWS = 20
            const val WINDOW_US = 30_000_000L
        }
    }
