package io.github.aedev.flow.player.dj

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Fork (Milestone 2): plays one line the Flow DJ made with Phonon, over the music. [onStart] runs just before the
 * voice comes in, so the music has started to dip; [onEnd] runs once it's over or cut off.
 */
internal class DjClip(
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun play(
        pcm: FloatArray,
        onStart: () -> Unit,
        onEnd: () -> Unit,
    ) {
        stop()
        job =
            scope.launch(Dispatchers.IO) {
                val samples = levelled(pcm)
                val track =
                    AudioTrack
                        .Builder()
                        .setAudioAttributes(
                            AudioAttributes
                                .Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build(),
                        ).setAudioFormat(
                            AudioFormat
                                .Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                .setSampleRate(SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        ).setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(samples.size * Float.SIZE_BYTES)
                        .build()
                try {
                    track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                    withContext(Dispatchers.Main) { onStart() }
                    delay(LEAD_IN_MS)
                    track.play()
                    while (isActive && track.playState == AudioTrack.PLAYSTATE_PLAYING && track.playbackHeadPosition < samples.size) {
                        delay(POLL_MS)
                    }
                } finally {
                    track.release()
                    withContext(NonCancellable + Dispatchers.Main) { onEnd() }
                }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** The line at one steady peak, whatever level the engine gave it. */
    private fun levelled(pcm: FloatArray): FloatArray {
        val peak = pcm.maxOfOrNull { abs(it) } ?: 0f
        if (peak <= 0f) return pcm
        val gain = PEAK / peak
        return FloatArray(pcm.size) { pcm[it] * gain }
    }

    private companion object {
        const val SAMPLE_RATE = 24_000
        const val PEAK = 0.89f
        const val LEAD_IN_MS = 250L
        const val POLL_MS = 50L
    }
}
