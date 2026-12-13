package io.github.aedev.flow.data.music.identity

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalSongOrigins
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.OffYouTubeLikes
import io.github.aedev.flow.data.recommendation.music.graph.MusicGraphStore
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Equivalence tiers ([SongIdentity.equivalence]) and the Strong-only like transfer built on them. */
class SongIdentityEquivalenceTest {
    private fun song(
        id: String,
        title: String = TITLE,
        artist: String = ARTIST,
        duration: Int = SOURCE_DURATION,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = duration)

    private fun equivalence(
        aDuration: Int,
        bDuration: Int,
        aTitle: String = TITLE,
        bTitle: String = TITLE,
        aArtist: String = ARTIST,
        bArtist: String = ARTIST,
    ) = SongIdentity.equivalence(aTitle, aArtist, aDuration, bTitle, bArtist, bDuration)

    @Test
    fun `identical strings and lengths are strong`() {
        assertThat(equivalence(SOURCE_DURATION, SOURCE_DURATION)).isEqualTo(SongIdentity.Equivalence.STRONG)
    }

    @Test
    fun `close lengths are strong`() {
        assertThat(equivalence(SOURCE_DURATION, SOURCE_DURATION + 3)).isEqualTo(SongIdentity.Equivalence.STRONG)
    }

    @Test
    fun `an unlabelled cover with the same strings is strong by the rules`() {
        // Accepted residual: strings and a close length cannot tell a cover credited under the
        // same strings from the song itself, and no extra check is invented to try.
        assertThat(equivalence(SOURCE_DURATION, SOURCE_DURATION - 3)).isEqualTo(SongIdentity.Equivalence.STRONG)
    }

    @Test
    fun `an unknown length on either side is medium`() {
        assertThat(equivalence(SOURCE_DURATION, 0)).isEqualTo(SongIdentity.Equivalence.MEDIUM)
        assertThat(equivalence(0, SOURCE_DURATION)).isEqualTo(SongIdentity.Equivalence.MEDIUM)
        assertThat(equivalence(0, 0)).isEqualTo(SongIdentity.Equivalence.MEDIUM)
    }

    @Test
    fun `lengths far apart are weak`() {
        // 3:41 against 5:12: 91 seconds apart, well past a tenth of the longer length.
        assertThat(equivalence(SOURCE_DURATION, IMPOSTOR_DURATION)).isEqualTo(SongIdentity.Equivalence.WEAK)
    }

    @Test
    fun `a labelled remix of the plain song is weak`() {
        val remix = equivalence(SOURCE_DURATION, SOURCE_DURATION, bTitle = "$TITLE (DJ Fern Remix)")
        assertThat(remix).isEqualTo(SongIdentity.Equivalence.WEAK)
    }

    @Test
    fun `a different artist is weak even at the same length`() {
        assertThat(equivalence(SOURCE_DURATION, SOURCE_DURATION, bArtist = "Someone Else"))
            .isEqualTo(SongIdentity.Equivalence.WEAK)
    }

    @Test
    fun `the length tolerance mirrors radio copies`() {
        // A tenth of 600 seconds is 60, past the 15 second floor.
        assertThat(equivalence(600, 655)).isEqualTo(SongIdentity.Equivalence.STRONG)
        assertThat(equivalence(600, 670)).isEqualTo(SongIdentity.Equivalence.WEAK)
    }

    private fun likes(
        namedId: String?,
        seen: MusicTrack?,
        hits: List<MusicTrack>,
        learned: MutableList<MusicTrack>,
        searches: MutableList<String> = mutableListOf(),
    ): OffYouTubeLikes {
        val origins = mockk<LocalSongOrigins> { coEvery { youTubeId(any()) } returns namedId }
        val graph = mockk<MusicGraphStore> { coEvery { youTubeCopy(any()) } returns seen }
        val brain =
            mockk<MusicBrainEngine>(relaxed = true) {
                coEvery { onExplicitLike(any()) } coAnswers {
                    learned += firstArg<MusicTrack>()
                    Unit
                }
            }
        return OffYouTubeLikes(origins, graph, brain).also { transfer ->
            transfer.searchHits = { query, _ ->
                searches += query
                hits
            }
        }
    }

    @Test
    fun `the strong official hit beats a same-strings impersonator listed first`() =
        runTest {
            val learned = mutableListOf<MusicTrack>()
            val transfer =
                likes(
                    namedId = null,
                    seen = null,
                    hits = listOf(song("imp1", duration = IMPOSTOR_DURATION), song("off1")),
                    learned,
                )
            assertThat(transfer.youTubeCopy(source)?.videoId).isEqualTo("off1")
            transfer.learn(source)
            assertThat(learned.map { it.videoId }).containsExactly("off1")
        }

    @Test
    fun `a tagged origin that is not strong does not win`() =
        runTest {
            val learned = mutableListOf<MusicTrack>()
            val transfer =
                likes(
                    namedId = "tag1",
                    seen = null,
                    hits = listOf(song("tag1", duration = IMPOSTOR_DURATION), song("off1")),
                    learned,
                )
            assertThat(transfer.youTubeCopy(source)?.videoId).isEqualTo("off1")
        }

    @Test
    fun `a tagged origin that is strong wins over search order`() =
        runTest {
            val learned = mutableListOf<MusicTrack>()
            val transfer =
                likes(
                    namedId = "tag1",
                    seen = null,
                    hits = listOf(song("off1"), song("tag1", duration = SOURCE_DURATION + 3)),
                    learned,
                )
            assertThat(transfer.youTubeCopy(source)?.videoId).isEqualTo("tag1")
        }

    @Test
    fun `a seen copy that is not strong falls through to a strong search hit`() =
        runTest {
            // Strong search evidence beats the seen copy by recency: post-filtering the graph copy
            // leaves the Strong hit the winner.
            val learned = mutableListOf<MusicTrack>()
            val transfer = likes(namedId = null, seen = song("graph1", duration = IMPOSTOR_DURATION), hits = listOf(song("off1")), learned)
            assertThat(transfer.youTubeCopy(source)?.videoId).isEqualTo("off1")
        }

    @Test
    fun `a strong seen copy needs no search`() =
        runTest {
            val learned = mutableListOf<MusicTrack>()
            val searches = mutableListOf<String>()
            val transfer = likes(namedId = null, seen = song("graph1"), hits = listOf(song("off1")), learned, searches)
            assertThat(transfer.youTubeCopy(source)?.videoId).isEqualTo("graph1")
            assertThat(searches).isEmpty()
        }

    @Test
    fun `no strong copy learns nothing`() =
        runTest {
            val learned = mutableListOf<MusicTrack>()
            val transfer =
                likes(
                    namedId = null,
                    seen = null,
                    hits = listOf(song("imp1", duration = IMPOSTOR_DURATION), song("unk1", duration = 0)),
                    learned,
                )
            assertThat(transfer.youTubeCopy(source)).isNull()
            transfer.learn(source)
            assertThat(learned).isEmpty()
        }

    private companion object {
        const val TITLE = "Glass Orchard"
        const val ARTIST = "Mara Vell"
        const val SOURCE_DURATION = 221 // 3:41
        const val IMPOSTOR_DURATION = 312 // 5:12
    }

    private val source = song("local_42")
}
