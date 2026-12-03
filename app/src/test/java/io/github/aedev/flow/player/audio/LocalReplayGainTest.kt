package io.github.aedev.flow.player.audio

import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalReplayGainTest {
    @Test
    fun `flac, mp3 and m4a tags all reach the parser`() {
        val entries =
            listOf(
                VorbisComment("REPLAYGAIN_TRACK_GAIN", "-7.10 dB"),
                TextInformationFrame("TXXX", "REPLAYGAIN_ALBUM_GAIN", listOf("-5.00 dB")),
                InternalFrame("com.apple.iTunes", "replaygain_track_gain", "-3.20 dB"),
                MdtaMetadataEntry("com.apple.iTunes.replaygain_album_gain", "-1 dB".toByteArray(), MdtaMetadataEntry.TYPE_INDICATOR_STRING),
            )

        assertThat(entries.map { LocalReplayGain.tagOf(it) })
            .containsExactly(
                "REPLAYGAIN_TRACK_GAIN" to "-7.10 dB",
                "REPLAYGAIN_ALBUM_GAIN" to "-5.00 dB",
                "replaygain_track_gain" to "-3.20 dB",
                "replaygain_album_gain" to "-1 dB",
            ).inOrder()
    }

    @Test
    fun `ID3 frames other than TXXX are skipped`() {
        assertThat(LocalReplayGain.tagOf(TextInformationFrame("TIT2", null, listOf("Title")))).isNull()
    }
}
