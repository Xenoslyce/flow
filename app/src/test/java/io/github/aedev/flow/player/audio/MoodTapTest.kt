package io.github.aedev.flow.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.mood.MoodCapture
import org.junit.After
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Fork (Milestone 2): the mood tap leaves the music alone and copies one song's sound only while it's armed. */
@UnstableApi
class MoodTapTest {
    private val format = AudioFormat(1_000, 2, C.ENCODING_PCM_16BIT)

    @After
    fun reset() {
        MoodCapture.enabled = false
        MoodCapture.armed = null
        MoodCapture.receiver = null
    }

    private fun stereo(
        frames: Int,
        left: Short,
        right: Short,
    ): ByteBuffer =
        ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder()).apply {
            repeat(frames) {
                putShort(left)
                putShort(right)
            }
            flip()
        }

    @Test
    fun offItStaysOutOfTheChain() {
        val tap = MoodTap()
        tap.configure(format)
        tap.flush()

        assertThat(tap.isActive).isFalse()
    }

    @Test
    fun onItPassesSoundThroughAndCopiesTheArmedSongAsMono() {
        MoodCapture.enabled = true
        val heard = mutableListOf<Pair<String, FloatArray>>()
        MoodCapture.receiver = { key, samples, _ -> heard += key to samples }
        val tap = MoodTap()
        tap.configure(format)
        tap.flush()

        tap.queueInput(stereo(500, 0, 0))
        assertThat(tap.output.remaining()).isEqualTo(2_000)
        assertThat(heard).isEmpty()

        MoodCapture.armed = "artist\u0001song"
        repeat(MoodCapture.SECONDS * 2) {
            tap.queueInput(stereo(500, 16_384, 0))
            tap.output
        }

        assertThat(heard).hasSize(1)
        assertThat(heard.single().first).isEqualTo("artist\u0001song")
        assertThat(heard.single().second.size).isEqualTo(MoodCapture.SECONDS * 1_000)
        assertThat(
            heard
                .single()
                .second
                .first()
                .toDouble(),
        ).isWithin(1e-4).of(0.25)
        assertThat(MoodCapture.armed).isNull()
    }
}
