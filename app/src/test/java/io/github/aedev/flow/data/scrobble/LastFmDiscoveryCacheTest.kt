package io.github.aedev.flow.data.scrobble

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class LastFmDiscoveryCacheTest {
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

    private fun pick(
        id: String,
        vararg seeds: MusicTrack,
    ) = LastFmDiscoveryPick(track = track(id), seeds = seeds.toList())

    @Test
    fun `cache honours the six hour ttl and seed key`() {
        val cache = LastFmDiscoveryCache()
        val picks = listOf(pick("p1", track("s1")))
        cache.put(listOf("seed-a"), nowMs = 1_000L, picks = picks)

        assertThat(cache.get(listOf("seed-a"), nowMs = 1_000L)).isEqualTo(picks)
        assertThat(cache.get(listOf("seed-a"), nowMs = 1_000L + LAST_FM_DISCOVERY_TTL_MS - 1)).isEqualTo(picks)
        assertThat(cache.get(listOf("seed-a"), nowMs = 1_000L + LAST_FM_DISCOVERY_TTL_MS)).isNull()
        assertThat(cache.get(listOf("seed-a"), nowMs = 999L)).isNull()
        assertThat(cache.get(listOf("seed-b"), nowMs = 1_000L)).isNull()
    }

    @Test
    fun `clear drops stale picks and a new seed key needs fresh picks`() {
        val cache = LastFmDiscoveryCache()
        cache.put(listOf("seed-a"), nowMs = 1_000L, picks = listOf(pick("old", track("s1"))))
        cache.clear()
        assertThat(cache.get(listOf("seed-a"), nowMs = 1_000L)).isNull()

        cache.put(listOf("seed-a"), nowMs = 1_000L, picks = listOf(pick("old", track("s1"))))
        cache.put(listOf("seed-b"), nowMs = 2_000L, picks = listOf(pick("new", track("s2"))))
        assertThat(cache.get(listOf("seed-a"), nowMs = 2_000L)).isNull()
        assertThat(cache.get(listOf("seed-b"), nowMs = 2_000L)?.map { it.track.videoId }).containsExactly("new")
    }

    @Test
    fun `seed key changes when source or sent artist and title change`() {
        val base = track("s1", "Artist A", "Song A")
        assertThat(lastFmSeedKey(listOf(LastFmSeed(base, LastFmSeedSource.RECENT))))
            .isNotEqualTo(lastFmSeedKey(listOf(LastFmSeed(base, LastFmSeedSource.REDISCOVER))))
        assertThat(lastFmSeedKey(listOf(LastFmSeed(base, LastFmSeedSource.RECENT))))
            .isNotEqualTo(lastFmSeedKey(listOf(LastFmSeed(track("s1", "Artist B", "Song A"), LastFmSeedSource.RECENT))))
        assertThat(lastFmSeedKey(listOf(LastFmSeed(base, LastFmSeedSource.RECENT))))
            .isNotEqualTo(lastFmSeedKey(listOf(LastFmSeed(track("s1", "Artist A", "Song B"), LastFmSeedSource.RECENT))))
    }

    @Test
    fun `blocked and rested picks are removed from cached results`() {
        val picks =
            listOf(
                pick("blocked", track("s1", "Artist Blocked")),
                pick("rested", track("s2", "Artist Ok")),
                pick("clean", track("s3", "Artist Ok")),
            )
        val filtered =
            filterLastFmPicks(
                picks = picks,
                hiddenArtists = setOf("artist blocked"),
                restedTrackIds = setOf("rested"),
            )

        assertThat(filtered.map { it.track.videoId }).containsExactly("clean")
    }

    @Test
    fun `blocked or rested seeds are dropped from multi seed attribution or the pick if none remain`() {
        val blockedSeed = track("s-blocked", "Artist Blocked")
        val restedSeed = track("s-rested", "Artist Rested")
        val cleanSeed = track("s-clean", "Artist Clean")
        val picks =
            listOf(
                pick("all-bad", blockedSeed, restedSeed),
                pick("kept", blockedSeed, cleanSeed),
            )

        val filtered =
            filterLastFmPicks(
                picks = picks,
                hiddenArtists = setOf("artist blocked"),
                restedTrackIds = setOf("s-rested"),
            )

        assertThat(filtered.map { it.track.videoId }).containsExactly("kept")
        assertThat(filtered.single().seeds.map { it.videoId }).containsExactly("s-clean")
    }
}
