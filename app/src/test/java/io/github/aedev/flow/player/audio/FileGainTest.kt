package io.github.aedev.flow.player.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FileGainTest {
    private val track = ReplayGainSettings(mode = ReplayGainMode.TRACK)
    private val loudTags = ReplayGainTags(trackDb = -8f, albumDb = null)

    @Test
    fun `a file's own tags come first, a dB above streamed songs`() {
        assertThat(ReplayGain.fileGainDb(loudTags, measuredLkfs = null, track, shuffled = false)).isEqualTo(-3f)
        // A measure never overrides the file's own tags.
        assertThat(ReplayGain.fileGainDb(loudTags, measuredLkfs = -20f, track, shuffled = false)).isEqualTo(-3f)
    }

    @Test
    fun `a file with no tags goes by its measured level`() {
        // A loud master is turned down to the streams' -14 LKFS, a dB louder.
        assertThat(ReplayGain.fileGainDb(null, measuredLkfs = -9f, track, shuffled = false)).isEqualTo(-4f)
        // A quiet one is lifted.
        assertThat(ReplayGain.fileGainDb(null, measuredLkfs = -17f, track, shuffled = false)).isEqualTo(4f)
        assertThat(ReplayGain.fileGainDb(null, measuredLkfs = -17f, track.copy(preampDb = -2f), shuffled = false)).isEqualTo(2f)
    }

    @Test
    fun `a lift stops at the most the knee can take, and a cut at the floor`() {
        assertThat(ReplayGain.fileGainDb(null, measuredLkfs = -30f, track, shuffled = false)).isEqualTo(ReplayGain.FILE_MAX_LIFT_DB)
        assertThat(ReplayGain.fileGainDb(ReplayGainTags(trackDb = 5f, albumDb = null), null, track, shuffled = false))
            .isEqualTo(ReplayGain.FILE_MAX_LIFT_DB)
        assertThat(ReplayGain.fileGainDb(null, measuredLkfs = 20f, track, shuffled = false)).isEqualTo(-24f)
    }

    @Test
    fun `until it is measured an untagged file plays at the untagged level`() {
        assertThat(ReplayGain.fileGainDb(null, null, track, shuffled = false)).isEqualTo(0f)
        assertThat(ReplayGain.fileGainDb(null, null, track.copy(untaggedDb = -6f), shuffled = false)).isEqualTo(-6f)
    }

    @Test
    fun `off leaves every file at its own level`() {
        val off = ReplayGainSettings(mode = ReplayGainMode.OFF)
        assertThat(ReplayGain.fileGainDb(loudTags, -9f, off, shuffled = false)).isNull()
        assertThat(ReplayGain.fileGainDb(null, -9f, off, shuffled = false)).isNull()
    }
}
