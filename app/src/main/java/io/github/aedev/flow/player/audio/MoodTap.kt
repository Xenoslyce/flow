package io.github.aedev.flow.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import io.github.aedev.flow.data.recommendation.music.mood.MoodCapture
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Fork (Milestone 2): passes the music through untouched and, while [MoodCapture] is armed for the song playing,
 * copies [MoodCapture.SECONDS] of it as mono for the mood model. It joins the chain only while the mood model is on,
 * so with it off the audio never goes through it.
 */
@UnstableApi
class MoodTap : BaseAudioProcessor() {
    private var key: String? = null
    private var samples = FloatArray(0)
    private var filled = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val pcm = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        return if (MoodCapture.enabled && pcm && inputAudioFormat.channelCount > 0) inputAudioFormat else AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val armed = MoodCapture.armed
        if (armed == null) {
            key = null
        } else {
            copy(inputBuffer.duplicate().order(ByteOrder.nativeOrder()), armed)
        }
        replaceOutputBuffer(remaining).put(inputBuffer).flip()
    }

    private fun copy(
        input: ByteBuffer,
        armed: String,
    ) {
        val format = inputAudioFormat
        if (key != armed) {
            key = armed
            samples = FloatArray(format.sampleRate * MoodCapture.SECONDS)
            filled = 0
        }
        val channels = format.channelCount
        val float = format.encoding == C.ENCODING_PCM_FLOAT
        val frameBytes = channels * if (float) Float.SIZE_BYTES else Short.SIZE_BYTES
        while (input.remaining() >= frameBytes && filled < samples.size) {
            var sum = 0f
            for (c in 0 until channels) sum += if (float) input.getFloat() else input.getShort() / SHORT_SCALE
            samples[filled++] = sum / channels
        }
        if (filled == samples.size) {
            val done = samples
            key = null
            samples = FloatArray(0)
            MoodCapture.deliver(armed, done, format.sampleRate)
        }
    }

    override fun onFlush() {
        key = null
        samples = FloatArray(0)
        filled = 0
    }

    override fun onReset() = onFlush()

    private companion object {
        const val SHORT_SCALE = 32_768f
    }
}
