package io.github.aedev.flow.innertube

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicRadioRequestTest {
    @Test
    fun `a song radio sends the seed as both the watch video and the RDAMVM queue`() {
        val endpoint = MusicRadioRequest.song("dQw4w9WgXcQ")

        assertThat(endpoint.videoId).isEqualTo("dQw4w9WgXcQ")
        assertThat(endpoint.playlistId).isEqualTo("RDAMVMdQw4w9WgXcQ")
        assertThat(endpoint.params).isEqualTo(MusicRadioRequest.START_RADIO_PARAMS)
        assertThat(MusicRadioRequest.START_RADIO_PARAMS).isEqualTo("wAEB")
    }

    @Test
    fun `playlist radio prefixes a bare id but never a mix or artist radio`() {
        assertThat(MusicRadioRequest.playlist("PL123").playlistId).isEqualTo("RDAMPLPL123")
        assertThat(MusicRadioRequest.playlist("RDCLAK5uy_mix").playlistId).isEqualTo("RDCLAK5uy_mix")
        assertThat(MusicRadioRequest.playlist("RDEMartist").playlistId).isEqualTo("RDEMartist")
        assertThat(MusicRadioRequest.playlist("PL123").params).isEqualTo("wAEB")
        assertThat(MusicRadioRequest.playlist("VLPL123").playlistId).isEqualTo("RDAMPLPL123")
    }

    @Test
    fun `radio builder ids keep their RDAT prefix and start-radio params`() {
        val endpoint = MusicRadioRequest.playlist("RDATa05mt_qE")

        assertThat(endpoint.playlistId).isEqualTo("RDATa05mt_qE")
        assertThat(endpoint.params).isEqualTo(MusicRadioRequest.START_RADIO_PARAMS)
    }
}
