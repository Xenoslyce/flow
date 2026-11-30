package io.github.aedev.flow.player.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReplayGainTest {
    private val tags = ReplayGainTags(trackDb = -8f, albumDb = -6f)

    @Test
    fun `gains are read from REPLAYGAIN tags in any case and format`() {
        val parsed =
            ReplayGainTags.parse(
                listOf(
                    "replaygain_track_gain" to "-6.48 dB",
                    "REPLAYGAIN_ALBUM_GAIN" to "+1,5 dB",
                    "REPLAYGAIN_TRACK_PEAK" to "0.98",
                ),
            )
        assertThat(parsed).isEqualTo(ReplayGainTags(trackDb = -6.48f, albumDb = 1.5f))
        assertThat(ReplayGainTags.decibels("−3 dB")).isEqualTo(-3f)
        assertThat(ReplayGainTags.decibels(" .5")).isEqualTo(0.5f)
    }

    @Test
    fun `opus R128 gains are moved from -23 LUFS to the ReplayGain reference`() {
        // -1024 / 256 = -4 dB against -23 LUFS, which is +1 dB against -18 LUFS.
        val parsed = ReplayGainTags.parse(listOf("R128_TRACK_GAIN" to "-1024", "R128_ALBUM_GAIN" to "0"))
        assertThat(parsed).isEqualTo(ReplayGainTags(trackDb = 1f, albumDb = 5f))
    }

    @Test
    fun `a REPLAYGAIN tag wins over an R128 one and the first of a kind is kept`() {
        val parsed =
            ReplayGainTags.parse(
                listOf(
                    "R128_TRACK_GAIN" to "0",
                    "REPLAYGAIN_TRACK_GAIN" to "-2 dB",
                    "REPLAYGAIN_TRACK_GAIN" to "-9 dB",
                ),
            )
        assertThat(parsed).isEqualTo(ReplayGainTags(trackDb = -2f, albumDb = null))
    }

    @Test
    fun `files without a usable gain have no tags`() {
        assertThat(ReplayGainTags.parse(emptyList())).isNull()
        assertThat(ReplayGainTags.parse(listOf("REPLAYGAIN_TRACK_GAIN" to "loud", "ARTIST" to "Someone"))).isNull()
        assertThat(ReplayGainTags.parse(listOf("REPLAYGAIN_TRACK_GAIN" to "-400 dB"))).isNull()
    }

    @Test
    fun `tagged files are levelled 4 dB above ReplayGain's reference to match streamed songs`() {
        val track = ReplayGainSettings(mode = ReplayGainMode.TRACK)
        assertThat(ReplayGain.gainDb(tags, track, shuffled = false)).isEqualTo(-4f)
        assertThat(ReplayGain.gainDb(tags, track.copy(preampDb = -2f), shuffled = false)).isEqualTo(-6f)
    }

    @Test
    fun `files are only ever turned down`() {
        val quiet = ReplayGainTags(trackDb = 3f, albumDb = null)
        assertThat(ReplayGain.gainDb(quiet, ReplayGainSettings(mode = ReplayGainMode.TRACK), shuffled = false)).isEqualTo(0f)
        assertThat(ReplayGain.gainDb(tags, ReplayGainSettings(mode = ReplayGainMode.TRACK, preampDb = 6f), shuffled = false))
            .isEqualTo(0f)
    }

    @Test
    fun `auto uses album gain in order and track gain on shuffle`() {
        val auto = ReplayGainSettings(mode = ReplayGainMode.AUTO)
        assertThat(ReplayGain.gainDb(tags, auto, shuffled = false)).isEqualTo(-2f)
        assertThat(ReplayGain.gainDb(tags, auto, shuffled = true)).isEqualTo(-4f)
    }

    @Test
    fun `a missing gain falls back to the other one`() {
        val trackOnly = ReplayGainTags(trackDb = -8f, albumDb = null)
        val albumOnly = ReplayGainTags(trackDb = null, albumDb = -6f)
        assertThat(ReplayGain.gainDb(trackOnly, ReplayGainSettings(mode = ReplayGainMode.ALBUM), shuffled = false)).isEqualTo(-4f)
        assertThat(ReplayGain.gainDb(albumOnly, ReplayGainSettings(mode = ReplayGainMode.TRACK), shuffled = false)).isEqualTo(-2f)
    }

    @Test
    fun `untagged files get their own level and off leaves every file alone`() {
        assertThat(ReplayGain.gainDb(null, ReplayGainSettings(), shuffled = false)).isEqualTo(0f)
        assertThat(ReplayGain.gainDb(null, ReplayGainSettings(untaggedDb = -6f), shuffled = false)).isEqualTo(-6f)
        assertThat(ReplayGain.gainDb(tags, ReplayGainSettings(mode = ReplayGainMode.OFF), shuffled = false)).isNull()
    }

    @Test
    fun `an unknown saved mode reads as auto`() {
        assertThat(ReplayGainMode.fromString(null)).isEqualTo(ReplayGainMode.AUTO)
        assertThat(ReplayGainMode.fromString("SMART")).isEqualTo(ReplayGainMode.AUTO)
        assertThat(ReplayGainMode.fromString("ALBUM")).isEqualTo(ReplayGainMode.ALBUM)
    }
}
