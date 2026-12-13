package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/**
 * Mix accounting (ULTRA-041 slice 2, P21): every offered pick lands in exactly one bucket —
 * emitted, served-skip, duplicate, or emitted-copy skip — so a batch's removals can be
 * accounted for instead of vanishing silently.
 */
class RadioBlendLedgerTest {
    private fun pick(
        lane: RadioLane,
        id: String,
        title: String = id,
        artist: String = "Artist $id",
    ) = RadioPick(
        MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 200),
        RadioWhy(lane, RadioSignal.RADIO),
    )

    @Test
    fun `served duplicates and emitted picks balance`() {
        val shares =
            RadioShares(youTubeMusic = 10, youTubeVideo = 0, files = 0, soundCloud = 0, bandcamp = 0, listening = 0)
        val served = pick(RadioLane.YOUTUBE_MUSIC, "served")
        val ok = pick(RadioLane.YOUTUBE_MUSIC, "ok")
        val dup = pick(RadioLane.YOUTUBE_MUSIC, "ok") // same readings as ok

        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.YOUTUBE_MUSIC to listOf(served, ok, dup)),
                shares,
                limit = 10,
                skip = { it.videoId == "served" },
            )

        assertThat(mixed.picks.map { it.track.videoId }).containsExactly("ok")
        assertThat(mixed.ledger.offered).isEqualTo(3)
        assertThat(mixed.ledger.skippedServed).isEqualTo(1)
        assertThat(mixed.ledger.duplicate).isEqualTo(1)
        assertThat(mixed.ledger.emitted).isEqualTo(1)
        assertThat(mixed.ledger.balanced).isTrue()
    }

    @Test
    fun `substituted copy counts once as emitted and its lane twin as duplicate`() {
        val shares =
            RadioShares(youTubeMusic = 0, youTubeVideo = 0, files = 1, soundCloud = 10, bandcamp = 0, listening = 0)
        val soundCloud = pick(RadioLane.SOUNDCLOUD, "sc1", title = "Artist A - Ghost Town", artist = "uploader")
        val file = pick(RadioLane.FILES, "file1", title = "Ghost Town", artist = "Artist A")

        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.SOUNDCLOUD to listOf(soundCloud), RadioLane.FILES to listOf(file)),
                shares,
                limit = 5,
            )

        assertThat(mixed.picks.map { it.track.videoId }).containsExactly("file1")
        assertThat(mixed.ledger.offered).isEqualTo(2)
        assertThat(mixed.ledger.substituted).isEqualTo(1)
        assertThat(mixed.ledger.duplicate).isEqualTo(1)
        assertThat(mixed.ledger.emitted).isEqualTo(1)
        assertThat(mixed.ledger.balanced).isTrue()
    }
}
