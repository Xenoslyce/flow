package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import org.junit.Test

/**
 * Genre must reach ranking inputs (ULTRA-040, L05): the ranker consumes per-candidate
 * genre (prox + context terms), genre affinity is learned from queue context, but no
 * production producer ever passed a genre — every input carried null.
 */
class MusicGenreWiringTest {
    private fun track(
        id: String,
        artist: String = "Artist $id",
        genre: String? = null,
    ) = MusicTrack(
        videoId = id,
        title = "Title $id",
        artist = artist,
        thumbnailUrl = "",
        duration = 200,
        genre = genre,
    )

    @Test
    fun `rank genre normalization trims lowercases and drops blanks`() {
        assertThat(MusicBrainRanker.rankGenre(" Pop ")).isEqualTo("pop")
        assertThat(MusicBrainRanker.rankGenre("")).isNull()
        assertThat(MusicBrainRanker.rankGenre("  ")).isNull()
        assertThat(MusicBrainRanker.rankGenre(null)).isNull()
    }

    @Test
    fun `a device file track carries its genre tag`() {
        val item =
            LocalMediaItem(
                id = 42L,
                isVideo = false,
                contentUri = "content://media/external/audio/media/42",
                title = "Tagged Song",
                durationMs = 200_000L,
                sizeBytes = 5_000_000L,
                dateAddedMs = 0L,
                artist = "Tagged Artist",
                genre = "Electronic",
            )

        assertThat(item.toMusicTrack(title = "Tagged Song").genre).isEqualTo("Electronic")
    }

    @Test
    fun `blend order lifts the track whose genre the listener prefers`() {
        val snapshot =
            MusicBlendSnapshot(
                genreAffinity = mapOf("pop" to 1.0),
                knownArtists = setOf("artistunknown", "artistpop"),
            )
        val unknown = track("u1", artist = "Unknown Artist")
        val pop = track("p1", artist = "Pop Artist", genre = "Pop")

        val ordered = orderForBlend(listOf(unknown, pop), currentTrack = null, brainSnapshot = snapshot)

        assertThat(ordered.map { it.videoId }).containsExactly("p1", "u1").inOrder()
    }

    @Test
    fun `snapshot genre map still applies when the track carries none`() {
        val snapshot =
            MusicBlendSnapshot(
                genreAffinity = mapOf("pop" to 1.0),
                genreByTrackId = mapOf("p1" to "Pop"),
                knownArtists = setOf("artistunknown", "artistpop"),
            )
        val unknown = track("u1", artist = "Unknown Artist")
        val pop = track("p1", artist = "Pop Artist")

        val ordered = orderForBlend(listOf(unknown, pop), currentTrack = null, brainSnapshot = snapshot)

        assertThat(ordered.map { it.videoId }).containsExactly("p1", "u1").inOrder()
    }
}
