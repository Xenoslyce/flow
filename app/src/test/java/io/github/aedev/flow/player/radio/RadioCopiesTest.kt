package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class RadioCopiesTest {
    private fun song(
        id: String,
        title: String,
        artist: String,
        duration: Int = 240,
        isVideoSong: Boolean = false,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = duration, isVideoSong = isVideoSong)

    private val upload = song("soundcloud_1", "J. Cole - Power Trip", "uploader")
    private val file = song("local_7", "Power Trip", "J. Cole")
    private val download = song("yt1", "Power Trip (feat. Miguel)", "J. Cole, Miguel")

    @Test
    fun `an upload finds the device's copy of its song`() {
        assertThat(SongShelf(listOf(file)).find(upload)).isEqualTo(file)
        // A featured guest only labels the song.
        assertThat(SongShelf(listOf(download)).find(upload)).isEqualTo(download)
    }

    @Test
    fun `the copy filed first is the one found`() {
        assertThat(SongShelf(listOf(download, file)).find(upload)).isEqualTo(download)
    }

    @Test
    fun `another recording or another artist is not the song`() {
        val remix = song("local_8", "Power Trip (Remix)", "J. Cole")
        val live = song("local_9", "Power Trip - Live", "J. Cole")
        val namesake = song("local_10", "Power Trip", "Someone Else")
        assertThat(SongShelf(listOf(remix, live, namesake)).find(upload)).isNull()
    }

    @Test
    fun `copies far apart in length are not one recording`() {
        val extended = song("local_11", "Power Trip", "J. Cole", duration = 420)
        val close = song("local_12", "Power Trip", "J. Cole", duration = 250)
        val unknown = song("local_13", "Power Trip", "J. Cole", duration = 0)
        assertThat(SongShelf(listOf(extended)).find(upload)).isNull()
        assertThat(SongShelf(listOf(extended, close)).find(upload)).isEqualTo(close)
        assertThat(SongShelf(listOf(unknown)).find(upload)).isEqualTo(unknown)
        // A long song gets a tenth of its length of slack.
        assertThat(SongShelf.closeInLength(song("a", "x", "y", 600), song("b", "x", "y", 655))).isTrue()
        assertThat(SongShelf.closeInLength(song("a", "x", "y", 600), song("b", "x", "y", 670))).isFalse()
    }

    @Test
    fun `a pick playing another copy keeps the upload to switch back to`() {
        val pick = RadioPick(upload, RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "Seed"), tags = "hip hop")
        val playing = pick.playing(file, RadioLane.FILES)

        assertThat(playing.track).isEqualTo(file)
        assertThat(playing.tags).isEqualTo("hip hop")
        assertThat(playing.why.lane).isEqualTo(RadioLane.SOUNDCLOUD)
        assertThat(playing.why.playedFrom).isEqualTo(RadioLane.FILES)
        assertThat(playing.why.original).isEqualTo(upload)
        // Moving on to a third copy still switches back to the upload.
        assertThat(playing.playing(download, RadioLane.YOUTUBE_MUSIC).why.original).isEqualTo(upload)
    }

    @Test
    fun `the mix keeps the upload when another lane's copy plays in its place`() {
        val shares = RadioShares(youTubeMusic = 1, youTubeVideo = 0, files = 0, soundCloud = 10, bandcamp = 0)
        val soundCloud = RadioPick(upload, RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "Seed"))
        val youTube = RadioPick(download, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, "Seed"))
        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.SOUNDCLOUD to listOf(soundCloud), RadioLane.YOUTUBE_MUSIC to listOf(youTube)),
                shares,
                limit = 5,
            )

        val played = mixed.picks.single()
        assertThat(played.track.videoId).isEqualTo("yt1")
        assertThat(played.why.lane).isEqualTo(RadioLane.SOUNDCLOUD)
        assertThat(played.why.playedFrom).isEqualTo(RadioLane.YOUTUBE_MUSIC)
        assertThat(played.why.original).isEqualTo(upload)
    }

    @Test
    fun `a pick already playing your file stays the copy that plays`() {
        val shares = RadioShares(youTubeMusic = 10, youTubeVideo = 0, files = 0, soundCloud = 1, bandcamp = 0)
        val soundCloud = RadioPick(upload, RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "Seed")).playing(file, RadioLane.FILES)
        val youTube = RadioPick(download, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, "Seed"))
        val mixed =
            RadioBlend.mix(
                mapOf(RadioLane.SOUNDCLOUD to listOf(soundCloud), RadioLane.YOUTUBE_MUSIC to listOf(youTube)),
                shares,
                limit = 5,
            )

        val played = mixed.picks.single()
        assertThat(played.track).isEqualTo(file)
        assertThat(played.why.playedFrom).isEqualTo(RadioLane.FILES)
        // YouTube Music had the louder dial and picked the song; its download is kept as displaced.
        assertThat(played.why.lane).isEqualTo(RadioLane.YOUTUBE_MUSIC)
        assertThat(played.why.original).isEqualTo(download)
    }

    @Test
    fun `the switch plays the upload as the lane's own find, and goes back to the copy it replaced`() {
        val asFile = RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, "Seed", playedFrom = RadioLane.FILES, original = upload)

        val toUpload = RadioCopySwitch.switched(asFile, playing = file, remembered = null)
        assertThat(toUpload.playedFrom).isNull()
        assertThat(toUpload.original).isEqualTo(file)
        assertThat(toUpload.lane).isEqualTo(RadioLane.SOUNDCLOUD)

        val back = RadioCopySwitch.switched(toUpload, playing = upload, remembered = RadioLane.FILES)
        assertThat(back.playedFrom).isEqualTo(RadioLane.FILES)
        assertThat(back.original).isEqualTo(upload)
    }

    @Test
    fun `with nothing remembered the copy's own id says where it plays from`() {
        val why = RadioWhy(RadioLane.BANDCAMP, RadioSignal.RECOMMENDED, "Seed")
        assertThat(RadioCopySwitch.switched(why.copy(original = file), upload, null).playedFrom).isEqualTo(RadioLane.FILES)
        assertThat(RadioCopySwitch.switched(why.copy(original = download), upload, null).playedFrom).isEqualTo(RadioLane.YOUTUBE_MUSIC)
        val video = song("yt2", "Power Trip", "J. Cole", isVideoSong = true)
        assertThat(RadioCopySwitch.switched(why.copy(original = video), upload, null).playedFrom).isEqualTo(RadioLane.YOUTUBE_VIDEO)
        // A reason with no other copy is left as it is.
        assertThat(RadioCopySwitch.switched(why, upload, null)).isEqualTo(why)
    }
}
