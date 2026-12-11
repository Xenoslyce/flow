package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.model.musicArtistKey
import kotlinx.coroutines.test.runTest
import org.junit.Test

class StationPoolBuilderTest {
    private val lantern = song("v1", "Lantern", channelId = "UClantern")

    @Test
    fun aLocalSeedWorksFromItsTagsAloneAndNeverTouchesTheNetwork() =
        runTest {
            val home = (1L..12L).map { localFile(it, "Tagged Artist", album = "Home", genre = "Folk") }
            val neighbours = (20L..22L).map { localFile(it, "Other Folk", genre = "Folk") }
            val strangers = (30L..34L).map { localFile(it, "Unrelated", genre = "Metal") }
            val sources = FakeStationSources(local = home + neighbours + strangers)
            val seed = StationSeed.track(home.first().toMusicTrack())
            val builder = StationPoolBuilder(sources)

            val related = builder.gather(listOf(seed), StationDepth.RELATED)
            val explore = builder.gather(listOf(seed), StationDepth.EXPLORE)

            assertThat(related.localOnly).isTrue()
            assertThat(related.ringCounts[0]).isEqualTo(11)
            assertThat(related.gaps).containsExactly(1, StationGap.NO_VIDEO_ID)
            assertThat(related.filledDepth(StationDepth.RELATED)).isEqualTo(0)
            assertThat(explore.ringCounts[3]).isEqualTo(3)
            assertThat(explore.gaps).containsExactly(1, StationGap.NO_VIDEO_ID, 2, StationGap.NO_VIDEO_ID)
            assertThat(sources.relatedCalls).isEmpty()
        }

    @Test
    fun aDownloadFollowsTheYouTubeSongItCameFrom() =
        runTest {
            val download = localFile(7, "Tagged Artist", title = "Prey")
            val sources =
                FakeStationSources(
                    local = listOf(download),
                    graph = mapOf("ytPrey" to related(song("r1", "Ash"), song("r2", "Birch"))),
                    twins = mapOf(download.mediaId to "ytPrey"),
                )

            val pool = StationPoolBuilder(sources).gather(listOf(StationSeed.track(download.toMusicTrack())), StationDepth.RELATED)

            assertThat(pool.localOnly).isFalse()
            assertThat(pool.gaps).doesNotContainKey(1)
            assertThat(sources.relatedCalls).contains("ytPrey")
        }

    @Test
    fun offlineWithNothingStoredStopsAtTheSeedsOwnSongs() =
        runTest {
            val pool =
                StationPoolBuilder(
                    FakeStationSources(isOnline = false),
                ).gather(listOf(StationSeed.track(lantern)), StationDepth.RELATED)

            assertThat(pool.gaps).containsExactly(1, StationGap.OFFLINE)
        }

    @Test
    fun anEmptyGraphWhileOnlineIsNamedAsUnavailable() =
        runTest {
            val pool = StationPoolBuilder(FakeStationSources()).gather(listOf(StationSeed.track(lantern)), StationDepth.WIDER)

            assertThat(pool.gaps).containsExactly(1, StationGap.GRAPH_UNAVAILABLE, 2, StationGap.GRAPH_UNAVAILABLE)
        }

    @Test
    fun theRelatedGraphFillsRingsOneAndTwoAndEachNodeIsReadOnce() =
        runTest {
            val heardTwice = song("w1", "Cedar")
            val sources =
                FakeStationSources(
                    graph =
                        mapOf(
                            "v1" to related(song("r1", "Ash"), song("r2", "Birch")),
                            "r1" to related(heardTwice),
                            "r2" to related(heardTwice, song("w2", "Doe")),
                        ),
                )

            val pool = StationPoolBuilder(sources).gather(listOf(StationSeed.track(lantern)), StationDepth.WIDER)
            val merged = StationScoring.merge(pool.sightings, pool.facts, preferLocal = false)

            assertThat(pool.ringCounts.take(3)).containsExactly(0, 2, 2).inOrder()
            assertThat(pool.gaps).isEmpty()
            assertThat(pool.filledDepth(StationDepth.WIDER)).isEqualTo(2)
            assertThat(merged.single { it.track.videoId == "w1" }.coListens).isEqualTo(2)
            assertThat(sources.relatedCalls).containsExactly("v1", "r1", "r2").inOrder()
        }

    @Test
    fun anAlbumSeedThatNamesNoArtistReadsItFromItsSongs() =
        runTest {
            val tracks = List(3) { song("t$it", "Album Artist", channelId = "UCaa", album = "Album", albumId = "MPREalbum") }
            val sources = FakeStationSources(albums = mapOf("MPREalbum" to tracks))
            val seed = StationSeed(kind = StationSeedKind.ALBUM, id = "MPREalbum", name = "Album")

            val pool = StationPoolBuilder(sources).gather(listOf(seed), StationDepth.THIS_ARTIST)

            assertThat(pool.seeds.single().artist).isEqualTo("Album Artist")
            assertThat(pool.facts.artistKeys).containsExactly(musicArtistKey("Album Artist"))
            assertThat(pool.ringCounts[0]).isEqualTo(3)
            assertThat(stationExemptArtists(pool.seeds, StationDepth.THIS_ARTIST)).containsExactly(musicArtistKey("Album Artist"))
        }

    @Test
    fun theLikedClusterStartsFromTheLikesThemselves() =
        runTest {
            val liked = listOf(song("l1", "Ash"), song("l2", "Ash", title = "Other"), song("l3", "Birch"), song("l4", "Cedar"))
            val pool =
                StationPoolBuilder(
                    FakeStationSources(likedTracks = liked),
                ).gather(listOf(StationSeed.Liked), StationDepth.THIS_ARTIST)

            assertThat(pool.localOnly).isFalse()
            assertThat(pool.ringCounts[0]).isEqualTo(4)
            assertThat(pool.facts.artistKeys).containsExactly("ash", "birch", "cedar")
        }

    @Test
    fun exploreWithoutAnyGenreTagSaysSo() =
        runTest {
            val sources = FakeStationSources(graph = mapOf("v1" to related(song("r1", "Ash"))))

            val pool = StationPoolBuilder(sources).gather(listOf(StationSeed.track(lantern)), StationDepth.EXPLORE)

            assertThat(pool.gaps).containsEntry(3, StationGap.NO_GENRE)
        }

    @Test
    fun reachNamesTheStepsThatNeedSomethingExtraBeforeAnyFetch() =
        runTest {
            val builder = StationPoolBuilder(FakeStationSources())
            val localFiles = listOf(localFile(1, "Tagged Artist", genre = "Folk"))
            val localPlan =
                builder.plan(
                    listOf(StationSeed.track(localFiles.first().toMusicTrack())),
                    localFiles,
                    emptyList(),
                    online = false,
                )
            val streamPlan = builder.plan(listOf(StationSeed.track(lantern)), emptyList(), emptyList(), online = false)

            assertThat(reachGaps(localPlan, online = true, storedGraph = false))
                .containsExactly(1, StationGap.NO_VIDEO_ID, 2, StationGap.NO_VIDEO_ID)
            assertThat(reachGaps(streamPlan, online = false, storedGraph = false))
                .containsExactly(1, StationGap.OFFLINE, 2, StationGap.OFFLINE, 3, StationGap.NO_GENRE)
            assertThat(reachGaps(streamPlan, online = false, storedGraph = true)).containsExactly(3, StationGap.NO_GENRE)
            assertThat(reachGaps(streamPlan, online = true, storedGraph = false)).containsExactly(3, StationGap.NO_GENRE)
        }

    @Test
    fun aStationStopsAtTheLastStepItCanFill() {
        val reach = StationReach(mapOf(1 to StationGap.NO_VIDEO_ID, 2 to StationGap.NO_VIDEO_ID, 3 to StationGap.NO_GENRE))

        assertThat(reach.reaches(StationDepth.THIS_ARTIST)).isTrue()
        assertThat(reach.reaches(StationDepth.RELATED)).isFalse()
        assertThat(reach.stopsAt(StationDepth.EXPLORE)).isEqualTo(StationDepth.THIS_ARTIST)
        assertThat(StationReach().stopsAt(StationDepth.WIDER)).isEqualTo(StationDepth.WIDER)
    }
}
