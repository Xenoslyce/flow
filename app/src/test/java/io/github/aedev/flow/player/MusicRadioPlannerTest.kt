package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/**
 * The seed a radio is built from is inferred from the queue, so the inference decides whether
 * "Start radio" works at all: the track it seeds from is normally the one already playing, which
 * every "did the user leave their queue" heuristic reads as the session it is meant to replace.
 */
class MusicRadioPlannerTest {
    @Test
    fun `a track from outside the queue opens a new session`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "new",
                queueIds = listOf("new"),
                previousIds = listOf("a", "b", "c"),
                explicitSeedId = null,
            )

        assertThat(context.reseed).isTrue()
        assertThat(context.explicit).isFalse()
        assertThat(context.knownIds).containsExactly("new")
    }

    @Test
    fun `a skip inside the queue keeps the session`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "b",
                queueIds = listOf("a", "b", "c"),
                previousIds = listOf("a", "b", "c"),
                explicitSeedId = null,
            )

        assertThat(context.reseed).isFalse()
    }

    @Test
    fun `a saved queue loaded around the playing song opens a new session`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "b",
                queueIds = listOf("x", "b", "y"),
                previousIds = listOf("a", "b", "c"),
                explicitSeedId = null,
                newQueue = true,
            )

        assertThat(context.reseed).isTrue()
        assertThat(context.explicit).isFalse()
        assertThat(context.knownIds).containsExactly("x", "b", "y").inOrder()
    }

    @Test
    fun `a reorder of the songs still to come keeps the session`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "b",
                queueIds = listOf("a", "b", "y", "x"),
                previousIds = listOf("a", "b", "x", "y"),
                explicitSeedId = null,
            )

        assertThat(context.reseed).isFalse()
    }

    @Test
    fun `the first queue of the process opens a session`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "a",
                queueIds = listOf("a", "b"),
                previousIds = null,
                explicitSeedId = null,
            )

        assertThat(context.reseed).isTrue()
        assertThat(context.explicit).isFalse()
    }

    @Test
    fun `a pruned rebuild does not shrink the known context`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "b",
                queueIds = listOf("b"),
                previousIds = listOf("a", "b", "c"),
                explicitSeedId = null,
            )

        assertThat(context.reseed).isFalse()
        assertThat(context.knownIds).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `an explicit radio reseeds from a track already in the queue`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "c",
                queueIds = listOf("c"),
                previousIds = listOf("a", "b", "c", "d"),
                explicitSeedId = "c",
            )

        assertThat(context.reseed).isTrue()
        assertThat(context.explicit).isTrue()
    }

    @Test
    fun `an explicit radio leaves the old queue behind instead of remembering it`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "c",
                queueIds = listOf("c"),
                previousIds = listOf("a", "b", "c", "d"),
                explicitSeedId = "c",
            )

        assertThat(context.knownIds).containsExactly("c")
    }

    @Test
    fun `an explicit radio reseeds when it is the only track playing`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "a",
                queueIds = listOf("a"),
                previousIds = listOf("a"),
                explicitSeedId = "a",
            )

        assertThat(context.reseed).isTrue()
        assertThat(context.explicit).isTrue()
    }

    @Test
    fun `a stale seed from another track does not hijack this queue change`() {
        val context =
            MusicRadioPlanner.resolveQueueContext(
                currentId = "b",
                queueIds = listOf("a", "b", "c"),
                previousIds = listOf("a", "b", "c"),
                explicitSeedId = "z",
            )

        assertThat(context.reseed).isFalse()
        assertThat(context.explicit).isFalse()
    }

    // Distinct by default so the pool tests exercise pooling, not the per-artist cap.
    private fun track(
        id: String,
        artist: String = id,
    ) = MusicTrack(videoId = id, title = id, artist = artist, thumbnailUrl = "", duration = 100)

    @Test
    fun `a station never refills with a song it already served`() {
        val candidates = listOf(track("a"), track("b"), track("a"), track("c"))

        val fresh = MusicRadioPlanner.unserved(candidates, setOf(MusicRadioPlanner.keyOf(track("a"))))

        assertThat(fresh.map { it.videoId }).containsExactly("b", "c").inOrder()
    }

    @Test
    fun `a fresh pool never lists what is already queued`() {
        val pool =
            MusicRadioPlanner.seedPool(
                candidates = listOf(track("a"), track("b"), track("c")),
                current = track("a"),
                queue = listOf(track("b")),
            )

        assertThat(pool.map { it.videoId }).containsExactly("c")
    }

    @Test
    fun `a fresh pool keeps the order it was given`() {
        val pool =
            MusicRadioPlanner.seedPool(
                candidates = listOf(track("c"), track("a"), track("b")),
                current = null,
                queue = emptyList(),
            )

        assertThat(pool.map { it.videoId }).containsExactly("c", "a", "b").inOrder()
    }

    @Test
    fun `growing the pool appends and never reorders what is on screen`() {
        val existing = listOf(track("a"), track("b"))

        val grown = MusicRadioPlanner.growPool(existing, listOf(track("c"), track("a")), null, emptyList())

        assertThat(grown.map { it.videoId }).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `growing the pool with nothing new returns the same list`() {
        val existing = listOf(track("a"), track("b"))

        assertThat(MusicRadioPlanner.growPool(existing, listOf(track("a")), null, emptyList())).isSameInstanceAs(existing)
    }

    @Test
    fun `the pool does not grow without bound over a long session`() {
        val existing = List(MusicRadioPlanner.MAX_POOL_SIZE - 2) { track("old$it") }

        val grown = MusicRadioPlanner.growPool(existing, List(20) { track("new$it") }, null, emptyList())

        assertThat(grown).hasSize(MusicRadioPlanner.MAX_POOL_SIZE)
        assertThat(grown.map { it.videoId }.takeLast(2)).containsExactly("new0", "new1").inOrder()
    }

    @Test
    fun `a full pool is left alone`() {
        val existing = List(MusicRadioPlanner.MAX_POOL_SIZE) { track("old$it") }

        assertThat(MusicRadioPlanner.growPool(existing, listOf(track("new")), null, emptyList())).isSameInstanceAs(existing)
    }

    @Test
    fun `the queue takes the head of the list the user is looking at`() {
        val pool = listOf(track("a"), track("b"), track("c"), track("d"))

        val batch = MusicRadioPlanner.nextBatch(pool, queue = emptyList(), limit = 2)

        assertThat(batch.map { it.videoId }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `the queue skips pool entries it already holds`() {
        val pool = listOf(track("a"), track("b"), track("c"))

        val batch = MusicRadioPlanner.nextBatch(pool, queue = listOf(track("a")), limit = 2)

        assertThat(batch.map { it.videoId }).containsExactly("b", "c").inOrder()
    }

    @Test
    fun `one artist cannot fill the station`() {
        val candidates = List(10) { track("x$it", artist = "Same") }

        val pool = MusicRadioPlanner.seedPool(candidates, current = null, queue = emptyList())

        assertThat(pool).hasSize(MusicRadioPlanner.MAX_TRACKS_PER_ARTIST)
    }

    @Test
    fun `capping keeps an artist's best-placed tracks and the order around them`() {
        val candidates =
            listOf(
                track("a1", "A"),
                track("b1", "B"),
                track("a2", "A"),
                track("a3", "A"),
                track("c1", "C"),
            )

        val pool = MusicRadioPlanner.seedPool(candidates, current = null, queue = emptyList())

        assertThat(pool.map { it.videoId }).containsExactly("a1", "b1", "a2", "c1").inOrder()
    }

    @Test
    fun `a top-up cannot sneak an artist past the cap`() {
        val existing = listOf(track("a1", "A"), track("a2", "A"), track("b1", "B"))

        val grown = MusicRadioPlanner.growPool(existing, listOf(track("a3", "A"), track("b2", "B")), null, emptyList())

        assertThat(grown.map { it.videoId }).containsExactly("a1", "a2", "b1", "b2").inOrder()
    }

    @Test
    fun `a varied page is kept whole`() {
        val candidates = List(6) { track("t$it", artist = "Artist $it") }

        val pool = MusicRadioPlanner.seedPool(candidates, current = null, queue = emptyList())

        assertThat(pool).hasSize(6)
    }

    @Test
    fun `artists are counted by identity, not by track`() {
        val counts = MusicRadioPlanner.artistCounts(listOf(track("a1", "A"), track("a2", "A"), track("b1", "B")))

        assertThat(counts.values).containsExactly(2, 1)
    }

    @Test
    fun `a station refills from the seed's nearest songs before anything else`() {
        val anchors = MusicRadioPlanner.radioAnchors("seed", listOf(track("n1"), track("n2"), track("seed"), track("local_x")))

        assertThat(anchors).containsExactly("seed", "n1", "n2").inOrder()
        assertThat(MusicRadioPlanner.nextAnchor(anchors, setOf("seed"))).isEqualTo("n1")
        assertThat(MusicRadioPlanner.nextAnchor(anchors, setOf("seed", "n1", "n2"))).isNull()
    }

    @Test
    fun `one upload under two titles enters the pool once`() {
        val plain = track("same", artist = "Kanye West")
        val retitled =
            MusicTrack(
                videoId = "same",
                title = "HOLD TIGHT (Official Audio)",
                artist = "Kanye West - Topic",
                thumbnailUrl = "",
                duration = 100,
            )

        val seeded = MusicRadioPlanner.seedPool(listOf(plain, retitled), current = null, queue = emptyList())
        val grown = MusicRadioPlanner.growPool(listOf(plain), listOf(retitled), current = null, queue = emptyList())

        assertThat(seeded.map { it.videoId }).containsExactly("same")
        assertThat(grown.map { it.videoId }).containsExactly("same")
    }

    @Test
    fun `an upload already queued under another title is not queued again`() {
        val queued = track("same", artist = "A")
        val retitled = MusicTrack(videoId = "same", title = "Other spelling", artist = "B", thumbnailUrl = "", duration = 100)

        assertThat(MusicRadioPlanner.nextBatch(listOf(retitled, track("next")), listOf(queued), limit = 5).map { it.videoId })
            .containsExactly("next")
    }

    @Test
    fun `a saved pool that repeats an upload comes back with it once`() {
        val pool = listOf(track("a"), track("b"), track("a"))

        assertThat(MusicRadioPlanner.cleanPool(pool).map { it.videoId }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `anchors stop at the cap`() {
        val page = (1..20).map { track("t$it") }

        assertThat(MusicRadioPlanner.radioAnchors("seed", page)).hasSize(MusicRadioPlanner.MAX_RADIO_ANCHORS)
    }
}
