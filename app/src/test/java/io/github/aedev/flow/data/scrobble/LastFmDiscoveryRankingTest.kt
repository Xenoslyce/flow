package io.github.aedev.flow.data.scrobble

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class LastFmDiscoveryRankingTest {
    private fun track(
        id: String,
        artist: String = "Artist $id",
        title: String = "Song $id",
    ) = MusicTrack(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = "",
        duration = 0,
        artists = listOf(MusicArtist(name = artist)),
    )

    private fun seed(
        track: MusicTrack,
        source: LastFmSeedSource = LastFmSeedSource.RECENT,
    ) = LastFmSeed(track = track, source = source)

    @Test
    fun `same artist double keeps the anchor and favors a different current artist second`() {
        val seeds =
            planLastFmSeeds(
                recent = listOf(track("a1", "Artist A"), track("a2", "Artist A"), track("b1", "Artist B")),
                dormant = listOf(track("d1", "Artist D")),
                hiddenArtists = emptySet(),
            )

        assertThat(seeds.map { it.track.videoId }).containsExactly("a1", "b1", "d1").inOrder()
        assertThat(seeds.map { it.source })
            .containsExactly(LastFmSeedSource.RECENT, LastFmSeedSource.RECENT, LastFmSeedSource.REDISCOVER)
            .inOrder()
    }

    @Test
    fun `deep history adds one well-loved dormant artist as the third seed`() {
        val seeds =
            planLastFmSeeds(
                recent = listOf(track("a1", "Artist A"), track("b1", "Artist B"), track("c1", "Artist C")),
                dormant = listOf(track("d1", "Artist D"), track("d2", "Artist E")),
                hiddenArtists = emptySet(),
            )

        assertThat(seeds.map { it.track.videoId }).containsExactly("a1", "b1", "d1").inOrder()
        assertThat(seeds.last().source).isEqualTo(LastFmSeedSource.REDISCOVER)
    }

    @Test
    fun `sparse history falls back to stable rotation without inventing seeds`() {
        assertThat(planLastFmSeeds(emptyList(), listOf(track("d1")), emptySet())).isEmpty()
        assertThat(planLastFmSeeds(listOf(track("a1", "Artist A")), emptyList(), emptySet()).map { it.track.videoId })
            .containsExactly("a1")
        val sameArtist = listOf(track("a1", "Artist A"), track("a2", "Artist A"))
        assertThat(planLastFmSeeds(sameArtist, emptyList(), emptySet()).map { it.track.videoId })
            .containsExactly("a1", "a2")
        assertThat(planLastFmSeeds(sameArtist, emptyList(), emptySet()).map { it.track.videoId })
            .containsExactly("a1", "a2")
            .inOrder()
    }

    @Test
    fun `blocked cooldown and rested seeds are skipped before selection`() {
        val seeds =
            planLastFmSeeds(
                recent =
                    listOf(
                        track("hidden", "Artist Hidden"),
                        track("rested", "Artist Rested"),
                        track("a1", "Artist A"),
                        track("b1", "Artist B"),
                    ),
                dormant =
                    listOf(
                        track("blocked", "Artist Blocked"),
                        track("cooled", "Artist Cooled"),
                        track("d1", "Artist D"),
                    ),
                hiddenArtists = setOf("artist hidden", "artist blocked", "artist cooled"),
                restedTrackIds = setOf("rested"),
            )

        assertThat(seeds.map { it.track.videoId }).containsExactly("a1", "b1", "d1").inOrder()
        assertThat(seeds.last().source).isEqualTo(LastFmSeedSource.REDISCOVER)
    }

    @Test
    fun `genuine recent and older overlap surfaces early with evidence from both seeds`() {
        val seeds =
            listOf(
                seed(track("a1", "Artist A")),
                seed(track("b1", "Artist B")),
                seed(track("d1", "Artist D"), LastFmSeedSource.REDISCOVER),
            )
        val ranked =
            rankLastFmPicks(
                similar =
                    listOf(
                        listOf("Artist X" to "X1", "Artist O" to "Both"),
                        listOf("Artist Y" to "Y1"),
                        listOf("Artist O" to "Both", "Artist Z" to "Z1"),
                    ),
                seeds = seeds,
                hiddenArtists = emptySet(),
                limit = 12,
            )

        assertThat(ranked.first().artist).isEqualTo("Artist X")
        val overlap = ranked.first { it.title == "Both" }
        assertThat(ranked.indexOf(overlap)).isAtMost(1)
        assertThat(overlap.distinctSeedArtists).isEqualTo(2)
        assertThat(overlap.recentOlderOverlap).isTrue()
        assertThat(overlap.evidence.map { it.seedIndex }).containsExactly(0, 2).inOrder()
        assertThat(overlap.evidence.map { it.rank }).containsExactly(1, 0).inOrder()
    }

    @Test
    fun `same artist duplicate seed support is not mistaken for independent overlap`() {
        val seeds =
            listOf(
                seed(track("a1", "Same Artist")),
                seed(track("a2", "Same Artist"), LastFmSeedSource.REDISCOVER),
            )
        val ranked =
            rankLastFmPicks(
                similar = listOf(listOf("Artist O" to "Both"), listOf("Artist O" to "Both")),
                seeds = seeds,
                hiddenArtists = emptySet(),
                limit = 12,
            )

        assertThat(ranked).hasSize(1)
        assertThat(ranked[0].evidence.map { it.seedIndex }).containsExactly(0, 1).inOrder()
        assertThat(ranked[0].distinctSeedArtists).isEqualTo(1)
        assertThat(ranked[0].recentOlderOverlap).isFalse()
    }

    @Test
    fun `pick attribution keeps every supporting seed in seed order`() {
        val seeds =
            listOf(
                seed(track("a1", "Artist A")),
                seed(track("b1", "Artist B")),
                seed(track("d1", "Artist D"), LastFmSeedSource.REDISCOVER),
            )
        val ranked =
            rankLastFmPicks(
                similar =
                    listOf(
                        listOf("Artist O" to "Both"),
                        listOf("Artist Y" to "Y1"),
                        listOf("Artist O" to "Both", "Artist Z" to "Z1"),
                    ),
                seeds = seeds,
                hiddenArtists = emptySet(),
                limit = 12,
            )

        val both = ranked.first { it.title == "Both" }
        assertThat(lastFmPickSeeds(both.evidence, seeds).map { it.videoId })
            .containsExactly("a1", "d1")
            .inOrder()
    }

    @Test
    fun `niche retention keeps the anchor's closest pick first beside a dormant seed`() {
        val seeds =
            listOf(
                seed(track("a1", "Artist A")),
                seed(track("b1", "Artist B")),
                seed(track("d1", "Artist D"), LastFmSeedSource.REDISCOVER),
            )
        val ranked =
            rankLastFmPicks(
                similar =
                    listOf(
                        listOf("Artist X" to "Anchor Close", "Artist X2" to "Anchor Next"),
                        listOf("Artist Y" to "Second Close"),
                        listOf("Artist Z" to "Dormant Close", "Artist W" to "Dormant Next"),
                    ),
                seeds = seeds,
                hiddenArtists = emptySet(),
                limit = 5,
            )

        assertThat(ranked.first().title).isEqualTo("Anchor Close")
        assertThat(ranked.map { it.title }).contains("Anchor Next")
    }

    @Test
    fun `duplicate candidate artists are spread across the first screen when comparable alternatives exist`() {
        val seeds =
            listOf(
                seed(track("a1", "Artist A")),
                seed(track("b1", "Artist B")),
                seed(track("c1", "Artist C")),
            )
        val ranked =
            rankLastFmPicks(
                similar =
                    listOf(
                        listOf("Artist X" to "X1"),
                        listOf("Artist X" to "X2"),
                        listOf("Artist Y" to "Y1"),
                    ),
                seeds = seeds,
                hiddenArtists = emptySet(),
                limit = 12,
            )

        assertThat(ranked.take(2).map { it.artist }).containsExactly("Artist X", "Artist Y").inOrder()
        assertThat(ranked.map { it.title }).containsExactly("X1", "Y1", "X2").inOrder()
    }

    @Test
    fun `deterministic ties keep source order`() {
        val seeds = listOf(seed(track("a1", "Artist A")), seed(track("b1", "Artist B")))
        val similar =
            listOf(
                listOf("Artist P" to "First", "Artist Q" to "Third"),
                listOf("Artist R" to "Second"),
            )

        val first = rankLastFmPicks(similar, seeds, emptySet(), limit = 12)
        val second = rankLastFmPicks(similar, seeds, emptySet(), limit = 12)

        assertThat(first).isEqualTo(second)
        assertThat(first.map { it.title }).containsExactly("First", "Second", "Third").inOrder()
    }

    @Test
    fun `seeds themselves hidden artists and blank candidates are filtered`() {
        val seeds = listOf(seed(track("seed", "Seed Artist", "Seed Song")))
        val ranked =
            rankLastFmPicks(
                similar =
                    listOf(
                        listOf(
                            "Seed Artist" to "Seed Song",
                            "Hidden Artist" to "Blocked",
                            " " to "Blank",
                            "Artist A" to "Kept",
                        ),
                    ),
                seeds = seeds,
                hiddenArtists = setOf("Hidden Artist"),
                limit = 12,
            )

        assertThat(ranked.map { it.title }).containsExactly("Kept")
    }
}
