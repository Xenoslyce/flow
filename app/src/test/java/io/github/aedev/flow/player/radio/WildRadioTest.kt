package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test
import kotlin.random.Random

class WildRadioTest {
    private fun song(
        id: String,
        artist: String = "Artist $id",
        title: String = "Song $id",
        year: Int? = null,
        album: String = "",
        colour: CoverColour? = null,
    ) = WildSong(
        MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 0, album = album, year = year),
        colour,
    )

    private val seed = song("seed", artist = "Seed Artist", title = "Ghost Town", year = 2018, colour = CoverColour(200f, 0.6f, 0.4f))

    @Test
    fun `what you play right after the song comes first, its own artist included`() {
        val after = song("a", artist = "Seed Artist", title = "Reborn")
        val picks = WildRadio.picks(seed, listOf(after, song("b")), WildLinks(after = listOf("a")), limit = 5, random = Random(1))

        assertThat(picks.first().track.videoId).isEqualTo("a")
        assertThat(picks.first().why).isEqualTo(RadioWhy(RadioLane.LISTENING, RadioSignal.PLAYED_AFTER, "Ghost Town"))
    }

    @Test
    fun `the year, word, colour and hour links go to other artists`() {
        val own = song("own", artist = "Seed Artist", title = "Ghost Ship", year = 2018, colour = CoverColour(201f, 0.6f, 0.4f))
        val year = song("year", year = 2018)
        val echo = song("echo", title = "Ghost (Remix)")
        val colour = song("colour", colour = CoverColour(210f, 0.5f, 0.45f))
        val hour = song("hour")
        val picks =
            WildRadio.picks(
                seed,
                listOf(own, year, echo, colour, hour),
                WildLinks(thisHour = listOf("own", "hour")),
                limit = 10,
                random = Random(7),
            )

        assertThat(picks.map { it.track.videoId }).containsExactly("year", "echo", "colour", "hour")
        val why = picks.associate { it.track.videoId to it.why }
        assertThat(why.getValue("year").signal).isEqualTo(RadioSignal.SAME_YEAR)
        assertThat(why.getValue("year").about).isEqualTo("2018")
        assertThat(why.getValue("echo").signal).isEqualTo(RadioSignal.TITLE_ECHO)
        assertThat(why.getValue("echo").about).isEqualTo("ghost")
        assertThat(why.getValue("colour").signal).isEqualTo(RadioSignal.COVER_COLOUR)
        assertThat(why.getValue("hour").signal).isEqualTo(RadioSignal.THIS_HOUR)
    }

    @Test
    fun `no artist comes more than twice, and the seed never comes back`() {
        val same = (1..5).map { song("p$it", artist = "Busy Artist") }
        val again = song("again", artist = "Seed Artist", title = "Ghost Town")
        val picks =
            WildRadio.picks(
                seed,
                same + again + seed,
                WildLinks(after = same.map { it.track.videoId } + "again" + "seed"),
                limit = 10,
                random = Random(3),
            )

        assertThat(picks.map { it.track.videoId }).containsExactly("p1", "p2").inOrder()
    }

    @Test
    fun `the reasons take turns, in a fresh order for each radio`() {
        val years = (1..6).map { song("y$it", year = 2018) }
        val echoes = (1..6).map { song("e$it", title = "Ghost $it") }
        val withs = (1..6).map { song("w$it") }
        val songs = years + echoes + withs
        val links = WildLinks(with = withs.map { it.track.videoId })

        val first = WildRadio.picks(seed, songs, links, limit = 6, random = Random(11))
        val signals = first.map { it.why.signal }
        assertThat(signals.take(3).toSet()).containsExactly(RadioSignal.SAME_YEAR, RadioSignal.TITLE_ECHO, RadioSignal.PLAYED_WITH)
        assertThat(signals.drop(3)).isEqualTo(signals.take(3))

        val orders = (1..20).map { WildRadio.picks(seed, songs, links, limit = 6, random = Random(it)).map { pick -> pick.track.videoId } }
        assertThat(orders.toSet().size).isGreaterThan(1)
        assertThat(WildRadio.picks(seed, songs, links, limit = 6, random = Random(11))).isEqualTo(first)
    }

    @Test
    fun `a name echoes on its own words, not on what uploads add to it`() {
        assertThat(WildRadio.words("Ghost Town (feat. Someone) [Official Video]")).containsExactly("ghost", "town")
        assertThat(WildRadio.words("The Love You Give - Remastered 2011")).containsExactly("love", "give")

        val picks =
            WildRadio.picks(
                song("s", title = "Midnight (Official Audio)", album = "Deluxe Edition"),
                listOf(
                    song("noise", title = "Daylight (Official Audio)", album = "Deluxe Edition"),
                    song("word", album = "Midnight Hours"),
                ),
                WildLinks(),
                limit = 5,
            )
        assertThat(picks.map { it.track.videoId }).containsExactly("word")
        assertThat(picks.single().why.about).isEqualTo("midnight")
    }

    @Test
    fun `covers meet on close colours, round the colour wheel too, and greys only meet greys`() {
        val red = CoverColour(355f, 0.7f, 0.5f)
        assertThat(red.distance(CoverColour(5f, 0.6f, 0.45f))).isNotNull()
        assertThat(red.distance(CoverColour(40f, 0.7f, 0.5f))).isNull()
        assertThat(red.distance(CoverColour(355f, 0.7f, 0.9f))).isNull()

        val grey = CoverColour(120f, 0.05f, 0.5f)
        assertThat(grey.distance(CoverColour(300f, 0.08f, 0.55f))).isNotNull()
        assertThat(grey.distance(red)).isNull()
        assertThat(CoverColour(10f, 0.9f, 0.05f).distance(CoverColour(220f, 0.9f, 0.06f))).isNotNull()

        val near = CoverColour(357f, 0.7f, 0.5f)
        assertThat(red.distance(near)!!).isLessThan(red.distance(CoverColour(10f, 0.6f, 0.45f))!!)
    }

    @Test
    fun `your listening takes its share on top of the sources' split, and old dials turn it on`() {
        val shares = RadioShares(youTubeMusic = 6, youTubeVideo = 1, files = 2, soundCloud = 1, bandcamp = 0, listening = 1)

        assertThat(shares.quota(RadioLane.YOUTUBE_MUSIC, 30)).isEqualTo(18)
        assertThat(shares.quota(RadioLane.LISTENING, 30)).isEqualTo(3)
        assertThat(shares.with(RadioLane.LISTENING, 0).quota(RadioLane.LISTENING, 30)).isEqualTo(0)
        assertThat(RadioShares.decode(shares.with(RadioLane.LISTENING, 4).encode()).listening).isEqualTo(4)
        assertThat(RadioShares.decode("youtube_music=6,youtube_video=1,files=2,soundcloud=1,bandcamp=1").listening).isEqualTo(1)
    }
}
