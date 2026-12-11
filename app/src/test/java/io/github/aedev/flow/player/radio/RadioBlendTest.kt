package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class RadioBlendTest {
    private fun pick(
        lane: RadioLane,
        id: String,
        title: String = id,
        artist: String = "Artist $id",
    ) = RadioPick(
        MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 200),
        RadioWhy(lane, RadioSignal.RADIO),
    )

    private fun lane(
        lane: RadioLane,
        prefix: String,
        count: Int,
    ) = (1..count).map { pick(lane, "$prefix$it") }

    private val musicOnly = RadioShares(youTubeMusic = 1, youTubeVideo = 0, files = 0, soundCloud = 0, bandcamp = 0)

    @Test
    fun `lanes take turns by their shares, spread rather than bunched`() {
        val shares = musicOnly.with(RadioLane.FILES, 1).with(RadioLane.YOUTUBE_MUSIC, 3)
        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.YOUTUBE_MUSIC to lane(RadioLane.YOUTUBE_MUSIC, "m", 20), RadioLane.FILES to lane(RadioLane.FILES, "f", 20)),
                shares,
                limit = 8,
            )

        val lanes = mixed.picks.map { it.why.lane }
        assertThat(lanes.count { it == RadioLane.YOUTUBE_MUSIC }).isEqualTo(6)
        assertThat(lanes.count { it == RadioLane.FILES }).isEqualTo(2)
        // Never two files in a row at a 3 to 1 split.
        assertThat(lanes.zipWithNext().none { (a, b) -> a == RadioLane.FILES && b == RadioLane.FILES }).isTrue()
        // Each lane keeps its own order.
        assertThat(mixed.picks.filter { it.why.lane == RadioLane.FILES }.map { it.track.videoId }).containsExactly("f1", "f2").inOrder()
    }

    @Test
    fun `a lane that runs dry gives its turns to the rest`() {
        val shares = musicOnly.with(RadioLane.SOUNDCLOUD, 5)
        val mixed =
            RadioBlend.mix(
                mapOf(
                    RadioLane.YOUTUBE_MUSIC to lane(RadioLane.YOUTUBE_MUSIC, "m", 10),
                    RadioLane.SOUNDCLOUD to lane(RadioLane.SOUNDCLOUD, "s", 1),
                ),
                shares,
                limit = 6,
            )

        assertThat(mixed.picks).hasSize(6)
        assertThat(mixed.picks.count { it.why.lane == RadioLane.SOUNDCLOUD }).isEqualTo(1)
    }

    @Test
    fun `what the batch left stays with its lane for the next one`() {
        val mixed = RadioBlend.mix(mapOf(RadioLane.YOUTUBE_MUSIC to lane(RadioLane.YOUTUBE_MUSIC, "m", 5)), musicOnly, limit = 3)

        assertThat(mixed.rest.getValue(RadioLane.YOUTUBE_MUSIC).map { it.track.videoId }).containsExactly("m4", "m5").inOrder()
    }

    @Test
    fun `a lane dialed to zero brings nothing`() {
        val mixed =
            RadioBlend.mix(
                mapOf(
                    RadioLane.YOUTUBE_MUSIC to lane(RadioLane.YOUTUBE_MUSIC, "m", 4),
                    RadioLane.BANDCAMP to lane(RadioLane.BANDCAMP, "b", 4),
                ),
                musicOnly,
                limit = 6,
            )

        assertThat(mixed.picks.map { it.why.lane }.toSet()).containsExactly(RadioLane.YOUTUBE_MUSIC)
    }

    @Test
    fun `a song two lanes found comes once, from the best copy`() {
        val shares = musicOnly.with(RadioLane.SOUNDCLOUD, 10)
        val soundCloud = pick(RadioLane.SOUNDCLOUD, "sc1", title = "Artist A - Ghost Town", artist = "uploader")
        val file = pick(RadioLane.FILES, "file1", title = "Ghost Town", artist = "Artist A")
        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.SOUNDCLOUD to listOf(soundCloud), RadioLane.FILES to listOf(file)),
                shares.with(RadioLane.FILES, 1),
                limit = 5,
            )

        assertThat(mixed.picks).hasSize(1)
        val played = mixed.picks.single()
        assertThat(played.track.videoId).isEqualTo("file1")
        // SoundCloud had the louder dial, so it picked the song; the file is the copy that plays.
        assertThat(played.why.lane).isEqualTo(RadioLane.SOUNDCLOUD)
        assertThat(played.why.playedFrom).isEqualTo(RadioLane.FILES)
    }

    @Test
    fun `songs the radio already served are skipped`() {
        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.YOUTUBE_MUSIC to lane(RadioLane.YOUTUBE_MUSIC, "m", 4)),
                musicOnly,
                limit = 4,
                skip = { it.videoId == "m2" },
            )

        assertThat(mixed.picks.map { it.track.videoId }).containsExactly("m1", "m3", "m4").inOrder()
    }

    @Test
    fun `quotas split a batch by share, at least one for a lane that is on`() {
        val shares = RadioShares(youTubeMusic = 6, youTubeVideo = 1, files = 2, soundCloud = 1, bandcamp = 0)

        assertThat(shares.quota(RadioLane.YOUTUBE_MUSIC, 30)).isEqualTo(18)
        assertThat(shares.quota(RadioLane.FILES, 30)).isEqualTo(6)
        assertThat(shares.quota(RadioLane.SOUNDCLOUD, 2)).isEqualTo(1)
        assertThat(shares.quota(RadioLane.BANDCAMP, 30)).isEqualTo(0)
    }

    @Test
    fun `the dials survive a save, and a line missing a lane keeps its default`() {
        val shares = RadioShares(youTubeMusic = 3, youTubeVideo = 0, files = 10, soundCloud = 2, bandcamp = 4)

        assertThat(RadioShares.decode(shares.encode())).isEqualTo(shares)
        assertThat(RadioShares.decode("youtube_music=9,unknown=3,files=x")).isEqualTo(RadioShares(youTubeMusic = 9))
        assertThat(RadioShares.decode(null)).isEqualTo(RadioShares())
        assertThat(RadioShares().with(RadioLane.FILES, 40).files).isEqualTo(RadioShares.MAX)
    }
}
