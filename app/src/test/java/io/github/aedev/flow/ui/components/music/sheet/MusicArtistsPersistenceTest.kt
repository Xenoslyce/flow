package io.github.aedev.flow.ui.components.music.sheet

import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.newmusic.MusicArtistLookup
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicArtistsPersistenceTest {
    private val fonsi = MusicArtist("Luis Fonsi", "UCk91oFc2hY2CdHirU93baLg")
    private val yankee = MusicArtist("Daddy Yankee", "UCXRloA7YFgCfd6sU2_Y12cA")

    private fun track(videoId: String = "kJQP7kiw5Fk") =
        MusicTrack(
            videoId = videoId,
            title = "Despacito",
            artist = "Luis Fonsi, Daddy Yankee",
            thumbnailUrl = "",
            duration = 282,
            channelId = fonsi.id!!,
        )

    /** Counts the favorites writes [resolveTrackArtists] asks for, and remembers the last one. */
    private class RecordingPersist {
        var calls = 0
        var videoId: String? = null
        var artists: List<MusicArtist> = emptyList()

        val persist: suspend (String, List<MusicArtist>) -> Unit = { videoId, artists ->
            calls++
            this.videoId = videoId
            this.artists = artists
        }
    }

    @Test
    fun `finding more artists persists them for the favorites store`() =
        runTest {
            val recording = RecordingPersist()
            val lookup = MusicArtistLookup { listOf(fonsi, yankee) }

            val resolved = resolveTrackArtists(track("persist-1"), lookup, recording.persist)

            assertEquals(listOf(fonsi, yankee), resolved)
            assertEquals(1, recording.calls)
            assertEquals("persist-1", recording.videoId)
            assertEquals(listOf(fonsi, yankee), recording.artists)
        }

    @Test
    fun `finding no more artists writes nothing`() =
        runTest {
            val recording = RecordingPersist()
            val lookup = MusicArtistLookup { listOf(fonsi) }

            val resolved = resolveTrackArtists(track("persist-2"), lookup, recording.persist)

            assertEquals(1, resolved.size)
            assertEquals(0, recording.calls)
        }

    @Test
    fun `finding fewer artists writes nothing`() =
        runTest {
            val recording = RecordingPersist()
            val lookup = MusicArtistLookup { emptyList() }

            resolveTrackArtists(track("persist-3"), lookup, recording.persist)

            assertEquals(0, recording.calls)
        }

    @Test
    fun `a failed favorites write still returns the resolved artists`() =
        runTest {
            val lookup = MusicArtistLookup { listOf(fonsi, yankee) }
            val persist: suspend (String, List<MusicArtist>) -> Unit = { _, _ -> error("disk full") }

            val resolved = resolveTrackArtists(track("persist-4"), lookup, persist)

            assertEquals(listOf(fonsi, yankee), resolved)
            assertTrue(resolved.size == 2)
        }
}
