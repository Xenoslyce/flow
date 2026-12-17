package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MusicCanonicalKeyUnificationTest {
    private fun track(
        videoId: String,
        title: String,
        artist: String,
        duration: Int = 200,
        artists: List<MusicArtist> = emptyList(),
    ): MusicTrack =
        MusicTrack(
            videoId = videoId,
            title = title,
            artist = artist,
            thumbnailUrl = "",
            duration = duration,
            artists = artists,
        )

    // Id-less namesakes are indistinguishable by design: same folded name and
    // title means same key, even for different uploads by different people.
    @Test
    fun `id-less namesakes with the same folded name and title share a key`() {
        val first = track("a", "Small Town", "Mabel June")
        val second = track("b", "Small Town", "Mabel June")
        assertEquals(first.canonicalKey(), second.canonicalKey())
    }

    @Test
    fun `diacritic variants of artist and title share a key`() {
        val accented = track("a", "Resolución", "Beyoncé")
        val plain = track("b", "Resolucion", "Beyonce")
        assertEquals(accented.canonicalKey(), plain.canonicalKey())
    }

    @Test
    fun `topic channel variant of an id-less artist shares a key`() {
        val topic = track("a", "Small Town", "Mabel June - Topic")
        val plain = track("b", "Small Town", "Mabel June")
        assertEquals(topic.canonicalKey(), plain.canonicalKey())
    }

    @Test
    fun `id present path is unchanged and display spelling does not matter`() {
        val first = track("a", "Song", "Queen", artists = listOf(MusicArtist("Queen", "UCqueen")))
        val second = track("b", "Song", "QUEEN!", artists = listOf(MusicArtist("QUEEN!", "UCqueen")))
        assertEquals("ucqueen|song", first.canonicalKey())
        assertEquals(first.canonicalKey(), second.canonicalKey())
    }

    @Test
    fun `duration no longer splits the same recording`() {
        val shorter = track("a", "Song", "Queen", duration = 199)
        val longer = track("b", "Song", "Queen", duration = 200)
        val longest = track("c", "Song", "Queen", duration = 420)
        assertEquals(shorter.canonicalKey(), longer.canonicalKey())
        assertEquals(shorter.canonicalKey(), longest.canonicalKey())
    }

    @Test
    fun `labelled remix and live recordings keep distinct keys`() {
        val plain = track("a", "Small Town", "Mabel June")
        val remix = track("b", "Small Town (Remix)", "Mabel June")
        val live = track("c", "Small Town - Live", "Mabel June")
        assertNotEquals(plain.canonicalKey(), remix.canonicalKey())
        assertNotEquals(plain.canonicalKey(), live.canonicalKey())
    }
}
