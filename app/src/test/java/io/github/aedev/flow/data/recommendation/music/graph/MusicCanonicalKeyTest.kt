package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MusicCanonicalKeyTest {
    @Test
    fun `remaster variants collapse onto the studio key but live stays distinct`() {
        val studio = canonicalTrackKey("UCqueen", "Bohemian Rhapsody", "Queen")
        assertEquals(studio, canonicalTrackKey("UCqueen", "Bohemian Rhapsody (Remastered 2011)", "Queen"))
        assertNotEquals(studio, canonicalTrackKey("UCqueen", "Bohemian Rhapsody [Live]", "Queen"))
        assertEquals(studio, canonicalTrackKey("UCqueen", "Bohemian Rhapsody - 2011 Remaster", "Queen"))
    }

    @Test
    fun `different artists keep separate keys but duration no longer splits`() {
        val studio = canonicalTrackKey("UCqueen", "Bohemian Rhapsody", "Queen")
        assertNotEquals(studio, canonicalTrackKey("UCmuppets", "Bohemian Rhapsody", "Queen"))
        val longer =
            MusicTrack(
                videoId = "b",
                title = "Bohemian Rhapsody",
                artist = "Queen",
                thumbnailUrl = "",
                duration = 420,
                artists = listOf(MusicArtist("Queen", "UCqueen")),
            )
        assertEquals(studio, longer.canonicalKey())
    }

    @Test
    fun `track key prefers the artist browse id and falls back to the lowercased name`() {
        val withId =
            MusicTrack(
                videoId = "a",
                title = "Song",
                artist = "Queen",
                thumbnailUrl = "",
                duration = 200,
                artists = listOf(MusicArtist("Queen", "UCqueen")),
            )
        val withoutId = withId.copy(artists = emptyList(), channelId = "")
        assertEquals("ucqueen|song", withId.canonicalKey())
        assertEquals("queen|song", withoutId.canonicalKey())
    }
}
