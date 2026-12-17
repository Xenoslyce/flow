package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.MusicRadioPlanner
import org.junit.Test

/**
 * Admission must re-check the EMITTED copy, not only the lane's own track (ULTRA-041, B03):
 * skip ran on the pick before best-copy substitution, so an already-served recording could
 * re-enter through a differently credited upload whose better copy is the served one.
 */
class RadioBlendAdmissionTest {
    private fun pick(
        lane: RadioLane,
        id: String,
        title: String,
        artist: String,
    ) = RadioPick(
        MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 200),
        RadioWhy(lane, RadioSignal.RADIO),
    )

    private val shares =
        RadioShares(
            youTubeMusic = 0,
            youTubeVideo = 0,
            files = 1,
            soundCloud = 10,
            bandcamp = 0,
            listening = 0,
        )

    private fun lanes(): Pair<RadioPick, RadioPick> {
        val soundCloud = pick(RadioLane.SOUNDCLOUD, "sc1", title = "Artist A - Ghost Town", artist = "uploader")
        val file = pick(RadioLane.FILES, "file1", title = "Ghost Town", artist = "Artist A")
        return soundCloud to file
    }

    @Test
    fun `served file copy is not replayed through a soundcloud upload pick`() {
        val (soundCloud, file) = lanes()

        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.SOUNDCLOUD to listOf(soundCloud), RadioLane.FILES to listOf(file)),
                shares,
                limit = 5,
                skip = { it.videoId == "file1" },
            )

        assertThat(mixed.picks.map { it.track.videoId }).doesNotContain("file1")
    }

    @Test
    fun `served by session key is not replayed through a differently credited upload`() {
        val (soundCloud, file) = lanes()
        val served = setOf(MusicRadioPlanner.keyOf(file.track))

        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.SOUNDCLOUD to listOf(soundCloud), RadioLane.FILES to listOf(file)),
                shares,
                limit = 5,
                skip = { MusicRadioPlanner.keyOf(it) in served },
            )

        assertThat(mixed.picks.map { it.track.videoId }).doesNotContain("file1")
    }

    @Test
    fun `an unserved best copy still plays from the lane that found the song`() {
        val (soundCloud, file) = lanes()

        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.SOUNDCLOUD to listOf(soundCloud), RadioLane.FILES to listOf(file)),
                shares,
                limit = 5,
            )

        val played = mixed.picks.single()
        assertThat(played.track.videoId).isEqualTo("file1")
        assertThat(played.why.lane).isEqualTo(RadioLane.SOUNDCLOUD)
        assertThat(played.why.playedFrom).isEqualTo(RadioLane.FILES)
    }
}
