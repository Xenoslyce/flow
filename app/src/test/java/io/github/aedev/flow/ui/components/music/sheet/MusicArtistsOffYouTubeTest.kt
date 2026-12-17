package io.github.aedev.flow.ui.components.music.sheet

import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.newmusic.MusicArtistLookup
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicArtistsOffYouTubeTest {
    private val fonsi = MusicArtist("Luis Fonsi", "UCk91oFc2hY2CdHirU93baLg")
    private val yankee = MusicArtist("Daddy Yankee", "UCXRloA7YFgCfd6sU2_Y12cA")

    private fun track(videoId: String) =
        MusicTrack(
            videoId = videoId,
            title = "Despacito",
            artist = "Luis Fonsi, Daddy Yankee",
            thumbnailUrl = "",
            duration = 282,
            channelId = fonsi.id!!,
            artists = listOf(fonsi),
        )

    @Test
    fun `a local song naming two artists keeps its known artist without a lookup`() =
        runTest {
            var calls = 0
            val lookup =
                MusicArtistLookup {
                    calls++
                    listOf(fonsi, yankee)
                }

            assertEquals(listOf(fonsi), resolveTrackArtists(track("local_12345"), lookup))
            assertEquals(0, calls)
        }

    @Test
    fun `a soundcloud song naming two artists keeps its known artist without a lookup`() =
        runTest {
            var calls = 0
            val lookup =
                MusicArtistLookup {
                    calls++
                    listOf(fonsi, yankee)
                }

            assertEquals(listOf(fonsi), resolveTrackArtists(track("soundcloud_12345"), lookup))
            assertEquals(0, calls)
        }

    @Test
    fun `a bandcamp song naming two artists keeps its known artist without a lookup`() =
        runTest {
            var calls = 0
            val lookup =
                MusicArtistLookup {
                    calls++
                    listOf(fonsi, yankee)
                }

            assertEquals(listOf(fonsi), resolveTrackArtists(track("bandcamp_111_222"), lookup))
            assertEquals(0, calls)
        }

    @Test
    fun `a youtube song naming two artists is looked up once and returns what was found`() =
        runTest {
            var calls = 0
            val lookup =
                MusicArtistLookup {
                    calls++
                    listOf(fonsi, yankee)
                }

            assertEquals(listOf(fonsi, yankee), resolveTrackArtists(track("kJQP7kiw5Fk"), lookup))
            assertEquals(1, calls)
        }

    @Test
    fun `the lookup itself never fetches for an off youtube id`() =
        runTest {
            var calls = 0
            val lookup =
                MusicArtistLookup {
                    calls++
                    listOf(fonsi, yankee)
                }

            for (videoId in listOf("local_12345", "soundcloud_12345", "bandcamp_111_222")) {
                assertEquals(emptyList<MusicArtist>(), lookup.artistsOf(videoId))
            }
            assertEquals(0, calls)
        }
}
