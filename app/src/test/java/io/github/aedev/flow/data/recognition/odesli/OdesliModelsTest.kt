package io.github.aedev.flow.data.recognition.odesli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OdesliModelsTest {
    @Test
    fun parsesAllSupportedYoutubeUrlShapes() {
        assertEquals("dQw4w9WgXcQ", youtubeVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", youtubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123"))
        assertEquals("dQw4w9WgXcQ", youtubeVideoId("https://youtu.be/dQw4w9WgXcQ?t=30"))
        assertNull(youtubeVideoId("https://example.com/watch?v=short"))
    }

    @Test
    fun mapsPlatformsInStableOrderAndDerivesVideoId() {
        val response =
            OdesliResponseJson(
                pageUrl = "https://song.link/s/abc",
                linksByPlatform =
                    mapOf(
                        "spotify" to OdesliLinkJson("https://open.spotify.com/track/abc"),
                        "youtubeMusic" to OdesliLinkJson("https://music.youtube.com/watch?v=dQw4w9WgXcQ"),
                        "deezer" to OdesliLinkJson("https://deezer.com/track/1"),
                    ),
            )
        val links = response.toLinks()
        assertEquals(
            listOf(LinkPlatform.SPOTIFY, LinkPlatform.YOUTUBE_MUSIC, LinkPlatform.DEEZER, LinkPlatform.SONG_LINK),
            links.links.map { it.platform },
        )
        assertEquals("dQw4w9WgXcQ", links.youtubeVideoId)
    }
}
