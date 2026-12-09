package io.github.aedev.flow.data.music.record

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.model.withDetailsOf
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** OMEGA 9.3: a failed lookup's "Unknown Title" is never taken, or kept, as a real title. */
class PlaceholderTitleTest {
    private val id = "bBmsRbjO22s"

    @Test
    fun `placeholders, blanks and the song's own id are not titles`() {
        listOf(null, "", "   ", id, "Unknown Title", " unknown title ").forEach { title ->
            assertThat(isKnownTitle(title, id)).isFalse()
        }
        assertThat(isKnownTitle("Ocean Eyes", id)).isTrue()
    }

    @Test
    fun `placeholder and Topic names are not artists`() {
        listOf(null, "", "Unknown Artist", "Unknown Channel", "Billie Eilish - Topic").forEach { artist ->
            assertThat(isKnownArtist(artist)).isFalse()
        }
        assertThat(isKnownArtist("Billie Eilish")).isTrue()
        assertThat(isPlaceholderName(" Unknown Title ")).isTrue()
        assertThat(isPlaceholderName("Unknown Pleasures")).isFalse()
    }

    @Test
    fun `a failed lookup leaves an untitled like as it was`() {
        val like = LikedVideoInfo(id, id, "", "", likedAt = 1L, isMusic = true)
        val failed = MusicTrack(videoId = id, title = PLACEHOLDER_TITLE, artist = PLACEHOLDER_ARTIST, thumbnailUrl = "", duration = 0)

        assertThat(like.withDetailsOf(failed)).isEqualTo(like)
    }

    @Test
    fun `a real answer fills an untitled like and never replaces a known title`() {
        val untitled = LikedVideoInfo(id, PLACEHOLDER_TITLE, "", PLACEHOLDER_CHANNEL, likedAt = 1L, isMusic = true)
        val answer = MusicTrack(videoId = id, title = "Ocean Eyes", artist = "Billie Eilish", thumbnailUrl = "t", duration = 200)

        val filled = untitled.withDetailsOf(answer)
        assertThat(filled.title).isEqualTo("Ocean Eyes")
        assertThat(filled.channelName).isEqualTo("Billie Eilish")
        assertThat(filled.durationSeconds).isEqualTo(200)

        val titled = LikedVideoInfo(id, "My Title", "", "Someone", likedAt = 1L, isMusic = true)
        assertThat(titled.withDetailsOf(answer).title).isEqualTo("My Title")
        assertThat(titled.withDetailsOf(answer).channelName).isEqualTo("Someone")
    }
}
