package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongName
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongPick
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

/** Fork (Milestone 2, A9): radio plays songs from your whole history, found on YouTube once and only as themselves. */
class StationHistoryCopiesTest {
    private fun pick(
        key: Long,
        artist: String,
        title: String,
        videoId: String? = null,
    ) = NextSongPick(key, NextSongName(artist, title, videoId), 0.5)

    private fun song(
        videoId: String,
        title: String,
        artist: String,
    ) = MusicTrack(videoId = videoId, title = title, artist = artist, thumbnailUrl = "", duration = 200)

    @Test
    fun aSongPlayedBeforeKeepsItsIdWithoutASearch() =
        runTest {
            var searches = 0
            val copies =
                StationHistoryCopies {
                    searches++
                    emptyList()
                }

            val out = copies.playable(listOf(pick(1, "SOPHIE", "Faceshopping", "abcdefghijk")), limit = 6, online = true)

            assertThat(out.map { it.videoId }).containsExactly("abcdefghijk")
            assertThat(out.single().title).isEqualTo("Faceshopping")
            assertThat(searches).isEqualTo(0)
        }

    @Test
    fun aLastFmOnlySongIsSearchedOnceAndKeptOnlyAsItself() =
        runTest {
            val queries = mutableListOf<String>()
            val copies =
                StationHistoryCopies { query ->
                    queries += query
                    listOf(song("cover000001", "Faceshopping", "Some Cover Band"), song("real0000001", "Faceshopping", "SOPHIE"))
                }

            val first = copies.playable(listOf(pick(2, "SOPHIE", "Faceshopping")), limit = 6, online = true)
            val second = copies.playable(listOf(pick(2, "SOPHIE", "Faceshopping")), limit = 6, online = true)

            assertThat(first.map { it.videoId }).containsExactly("real0000001")
            assertThat(second.map { it.videoId }).containsExactly("real0000001")
            assertThat(queries).containsExactly("SOPHIE Faceshopping")
        }

    @Test
    fun aMissIsRememberedButAFailedSearchIsTriedAgain() =
        runTest {
            var calls = 0
            val copies =
                StationHistoryCopies { query ->
                    calls++
                    if (query.startsWith("Broken") && calls <= 2) throw IOException("offline for a moment")
                    emptyList()
                }
            val picks = listOf(pick(3, "Nobody", "Unfindable"), pick(4, "Broken", "Connection"))

            copies.playable(picks, limit = 6, online = true)
            copies.playable(picks, limit = 6, online = true)

            assertThat(calls).isEqualTo(3)
        }

    @Test
    fun offlineNothingIsSearchedAndAtMostThreeAtOnce() =
        runTest {
            var calls = 0
            val copies =
                StationHistoryCopies {
                    calls++
                    emptyList()
                }
            val picks = (10L..15L).map { pick(it, "Artist $it", "Song $it") }

            copies.playable(picks, limit = 6, online = false)
            assertThat(calls).isEqualTo(0)

            copies.playable(picks, limit = 6, online = true)
            assertThat(calls).isEqualTo(3)
        }
}
