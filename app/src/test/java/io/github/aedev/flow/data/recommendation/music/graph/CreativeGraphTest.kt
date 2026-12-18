package io.github.aedev.flow.data.recommendation.music.graph

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Synthetic fixtures for the creative-relationship graph (ULTRA-047, K01-K04). No persisted
 * store yet: these pin the traversal contract — 2-hop sample ancestry with per-hop evidence
 * origin counting (copied claims count once), disputed hops withheld from confident reasons,
 * unavailable intermediates retained as references, cycles terminating, and covers or
 * interpolations never qualifying as direct samples.
 */
class CreativeGraphTest {
    private fun sample(
        from: String,
        to: String,
        origin: String = "mb:$from>$to",
        state: CreativeClaimState = CreativeClaimState.REPORTED,
    ) = CreativeClaim(CreativeEdgeKind.SAMPLE_OF, from, to, origin, state)

    @Test
    fun `K01 - a chain through an unavailable intermediate keeps every hop and claims no direct edge`() {
        // Carti-like shape: newest samples a middle recording that is unavailable, which
        // itself sampled the oldest.
        val graph =
            CreativeGraph(
                claims =
                    listOf(
                        sample("newest", "middle"),
                        sample("middle", "oldest"),
                    ),
                unavailableIds = setOf("middle"),
            )

        val paths = graph.sampleAncestry("newest")

        assertThat(paths.map { it.nodes })
            .containsExactly(
                listOf("newest", "middle"),
                listOf("newest", "middle", "oldest"),
            ).inOrder()
        val twoHop = paths.single { it.hops == 2 }
        assertThat(twoHop.unavailable).containsExactly("middle")
        val reason = graph.describe(twoHop)
        assertThat(reason).contains("newest samples middle (unavailable)")
        assertThat(reason).contains("which samples oldest")
        assertThat(reason).doesNotContain("newest samples oldest")
    }

    @Test
    fun `K02 - copied claims count as one origin and a dispute withholds the confident reason`() {
        val graph =
            CreativeGraph(
                claims =
                    listOf(
                        sample("a", "b", origin = "mb:rel-1"),
                        // A second page repeating the same claim is the same origin, not two.
                        sample("a", "b", origin = "mb:rel-1"),
                        // The primary source disputes that same relationship.
                        sample("a", "b", origin = "mb:rel-1", state = CreativeClaimState.DISPUTED),
                    ),
            )

        val paths = graph.sampleAncestry("a")

        assertThat(paths).hasSize(1)
        val path = paths.single()
        assertThat(path.originsPerHop).containsExactly(1)
        assertThat(path.disputed).isTrue()
        assertThat(path.confident).isFalse()
        assertThat(graph.describe(path)).startsWith("Disputed:")
    }

    @Test
    fun `K03 - a cycle through an unavailable recording terminates with references kept`() {
        val graph =
            CreativeGraph(
                claims =
                    listOf(
                        sample("a", "b"),
                        sample("b", "c"),
                        sample("c", "a"),
                    ),
                unavailableIds = setOf("b"),
            )

        val paths = graph.sampleAncestry("a", maxHops = 4)

        assertThat(paths.map { it.nodes })
            .containsExactly(
                listOf("a", "b"),
                listOf("a", "b", "c"),
            ).inOrder()
        // The unavailable recording is a reference in the chain, never a substitute.
        assertThat(paths[0].unavailable).containsExactly("b")
    }

    @Test
    fun `K04 - a cover or interpolation path never qualifies as a direct sample`() {
        val graph =
            CreativeGraph(
                claims =
                    listOf(
                        CreativeClaim(CreativeEdgeKind.COVER_OF, "a", "b", "mb:cover-a-b"),
                        CreativeClaim(CreativeEdgeKind.INTERPOLATION_OF, "a", "c", "mb:interp-a-c"),
                        sample("b", "d"),
                    ),
            )

        // Only b's sampling of d is a sample ancestry; a reaches neither through its cover
        // or interpolation, and no flattened a-to-anything sample claim appears.
        assertThat(graph.sampleAncestry("a")).isEmpty()
        assertThat(graph.sampleAncestry("b").map { it.nodes }).containsExactly(listOf("b", "d"))
        assertThat(graph.sampleDescendants("d").map { it.nodes }).containsExactly(listOf("d", "b"))
    }

    @Test
    fun `descendants describe the chain in sampled-by direction`() {
        val graph =
            CreativeGraph(
                claims =
                    listOf(
                        sample("a", "b"),
                        sample("b", "c"),
                    ),
            )

        val paths = graph.sampleDescendants("c")
        val twoHop = paths.single { it.hops == 2 }

        assertThat(twoHop.nodes).containsExactly("c", "b", "a").inOrder()
        assertThat(graph.describe(twoHop)).contains("c is sampled by b (1 origin), which is sampled by a (1 origin)")
    }
}
