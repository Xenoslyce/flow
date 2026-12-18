package io.github.aedev.flow.data.recommendation.music.graph

/**
 * Creative-relationship claims between recordings (ULTRA-047): who samples whom, with the
 * evidence behind each claim. Covers and interpolations are recorded but never qualify as
 * audio samples. This model is pure — the persisted store, its provenance side table and the
 * MusicBrainz ingest land in their own slices once the schema is approved.
 */
enum class CreativeEdgeKind {
    SAMPLE_OF,
    COVER_OF,
    INTERPOLATION_OF,
}

enum class CreativeClaimState {
    REPORTED,
    DISPUTED,
}

/**
 * One source's claim that [fromId] stands in relation [kind] to [toId]. [originId] identifies
 * the primary evidence: pages copying a claim repeat its origin, so copied claims count once.
 */
data class CreativeClaim(
    val kind: CreativeEdgeKind,
    val fromId: String,
    val toId: String,
    val originId: String,
    val state: CreativeClaimState = CreativeClaimState.REPORTED,
)

/**
 * One sample chain: [nodes] in chain order, the distinct evidence origins behind each hop, and
 * the nodes that are references only (known, but not available to play). A chain is [confident]
 * only when none of its hops is disputed.
 */
data class CreativePath(
    val nodes: List<String>,
    val originsPerHop: List<Int>,
    val disputed: Boolean,
    val unavailable: Set<String>,
    val sampledBy: Boolean = false,
) {
    val hops: Int get() = nodes.size - 1

    val confident: Boolean get() = !disputed
}

/**
 * Bounded traversal over sample claims. Only [CreativeEdgeKind.SAMPLE_OF] edges are walked;
 * covers and interpolations never become sample hops. Paths are simple (no recording repeats
 * within one chain), so cycles terminate, and unavailable intermediates stay in the chain as
 * references instead of being dropped or substituted.
 */
class CreativeGraph(
    claims: List<CreativeClaim>,
    private val unavailableIds: Set<String> = emptySet(),
    private val maxPaths: Int = MAX_PATHS,
) {
    private val sampleEdges: Map<String, Map<String, CollapsedClaim>> = collapse(claims, reverse = false)

    private val sampledByEdges: Map<String, Map<String, CollapsedClaim>> = collapse(claims, reverse = true)

    /** The recordings [recordingId] samples, directly or through a chain, nearest first. */
    fun sampleAncestry(
        recordingId: String,
        maxHops: Int = DEFAULT_MAX_HOPS,
    ): List<CreativePath> = traverse(recordingId, maxHops, sampleEdges, sampledBy = false)

    /** The recordings sampling [recordingId], directly or through a chain, nearest first. */
    fun sampleDescendants(
        recordingId: String,
        maxHops: Int = DEFAULT_MAX_HOPS,
    ): List<CreativePath> = traverse(recordingId, maxHops, sampledByEdges, sampledBy = true)

    /**
     * The chain as a sentence, one hop at a time: a two-hop ancestry reads "A samples B, which
     * samples C", never "A samples C" — no direct edge or audible inheritance is implied.
     */
    fun describe(path: CreativePath): String {
        fun label(id: String): String = if (id in path.unavailable) "$id (unavailable)" else id

        fun origins(hop: Int): String {
            val count = path.originsPerHop[hop]
            return if (count == 1) "1 origin" else "$count origins"
        }

        val verb = if (path.sampledBy) "is sampled by" else "samples"
        val text =
            (0 until path.hops).joinToString(", which ") { hop ->
                val subject = if (hop == 0) "${label(path.nodes[hop])} " else ""
                "$subject$verb ${label(path.nodes[hop + 1])} (${origins(hop)})"
            }
        return if (path.disputed) "Disputed: $text" else text
    }

    private fun traverse(
        start: String,
        maxHops: Int,
        forward: Map<String, Map<String, CollapsedClaim>>,
        sampledBy: Boolean,
    ): List<CreativePath> {
        if (maxHops <= 0) return emptyList()
        val out = ArrayList<CreativePath>()

        fun walk(
            path: List<String>,
            edges: List<CollapsedClaim>,
        ) {
            if (edges.isNotEmpty()) {
                out +=
                    CreativePath(
                        nodes = path,
                        originsPerHop = edges.map { it.origins },
                        disputed = edges.any { it.disputed },
                        unavailable = path.filter { it in unavailableIds }.toSet(),
                        sampledBy = sampledBy,
                    )
                if (out.size >= maxPaths) return
            }
            if (edges.size >= maxHops) return
            val next = forward[path.last()] ?: return
            for ((to, collapsed) in next.entries.sortedBy { it.key }) {
                if (to in path) continue
                walk(path + to, edges + collapsed)
                if (out.size >= maxPaths) return
            }
        }

        walk(listOf(start), emptyList())
        return out.sortedWith(compareBy<CreativePath> { it.hops }.thenBy { it.nodes.joinToString(">") })
    }

    companion object {
        const val DEFAULT_MAX_HOPS = 2
        const val MAX_PATHS = 64
    }
}

private data class CollapsedClaim(
    val origins: Int,
    val disputed: Boolean,
)

private fun collapse(
    claims: List<CreativeClaim>,
    reverse: Boolean,
): Map<String, Map<String, CollapsedClaim>> =
    claims
        .filter { it.kind == CreativeEdgeKind.SAMPLE_OF }
        .groupBy { if (reverse) it.toId else it.fromId }
        .mapValues { (_, fromClaims) ->
            fromClaims
                .groupBy { if (reverse) it.fromId else it.toId }
                .mapValues { (_, group) ->
                    CollapsedClaim(
                        origins = group.map { it.originId }.toSet().size,
                        disputed = group.any { it.state == CreativeClaimState.DISPUTED },
                    )
                }
        }
