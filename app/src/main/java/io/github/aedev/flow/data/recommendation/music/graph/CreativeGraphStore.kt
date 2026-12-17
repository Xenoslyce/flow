package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.local.dao.CreativeAssertionDetail
import io.github.aedev.flow.data.local.dao.CreativeEdgeTargetRow
import io.github.aedev.flow.data.local.dao.CreativeGraphDao
import io.github.aedev.flow.data.local.dao.CreativeVoteRow
import io.github.aedev.flow.data.local.entity.CreativeAssertionEntity
import io.github.aedev.flow.data.local.entity.CreativeCitationEntity
import io.github.aedev.flow.data.local.entity.CreativeEdgeEntity
import io.github.aedev.flow.data.local.entity.CreativeOriginEntity
import io.github.aedev.flow.data.local.entity.CreativePassageEntity
import io.github.aedev.flow.data.local.entity.CreativeRefEntity
import javax.inject.Inject
import javax.inject.Singleton

data class CreativeNeighbors(
    val rows: List<CreativeEdgeTargetRow>,
    val truncated: Boolean,
)

/**
 * Persisted provenance store for creative relationships (ULTRA-047, ASTRA-047.sql). Room's fresh
 * tables cannot carry SQL CHECK constraints, so the same invalid shapes are rejected here before
 * reaching the DAO; the migration creates the same tables with checks as a second line of defence.
 */
@Singleton
class CreativeGraphStore
    @Inject
    constructor(
        private val dao: CreativeGraphDao,
    ) {
        suspend fun insertRef(ref: CreativeRefEntity) {
            require(ref.refId.isNotBlank() && ref.namespace.isNotBlank() && ref.externalId.isNotBlank() && ref.label.isNotBlank()) {
                "creative ref ids/label must not be blank"
            }
            dao.insertRef(ref)
        }

        suspend fun insertEdge(edge: CreativeEdgeEntity) {
            require(edge.edgeId.isNotBlank() && edge.fromId.isNotBlank() && edge.toId.isNotBlank()) {
                "creative edge ids must not be blank"
            }
            require(edge.kind in KINDS) { "unknown creative edge kind ${edge.kind}" }
            require(edge.fromId != edge.toId) { "creative edge must not join a recording to itself" }
            dao.insertEdge(edge)
        }

        suspend fun insertOrigin(origin: CreativeOriginEntity) {
            require(origin.originId.isNotBlank() && origin.provider.isNotBlank() && origin.primaryKeyText.isNotBlank()) {
                "creative origin ids/provider/primary key must not be blank"
            }
            dao.insertOrigin(origin)
        }

        suspend fun insertAssertion(assertion: CreativeAssertionEntity) {
            require(assertion.assertionId.isNotBlank() && assertion.edgeId.isNotBlank() && assertion.originId.isNotBlank()) {
                "creative assertion ids must not be blank"
            }
            require(assertion.stance in STANCES) { "unknown assertion stance ${assertion.stance}" }
            require(assertion.upstreamId.isNotBlank()) { "assertion upstreamId must not be blank" }
            require(assertion.firstSeenMs >= 0L) { "firstSeenMs must not be negative" }
            require(assertion.observedAtMs >= assertion.firstSeenMs) { "observedAtMs must not precede firstSeenMs" }
            assertion.withdrawnAtMs?.let { require(it >= assertion.firstSeenMs) { "withdrawnAtMs must not precede firstSeenMs" } }
            dao.insertAssertion(assertion)
        }

        suspend fun insertCitation(citation: CreativeCitationEntity) {
            require(citation.assertionId.isNotBlank() && citation.citationKey.isNotBlank() && citation.label.isNotBlank()) {
                "citation ids/label must not be blank"
            }
            require(citation.observedAtMs >= 0L) { "citation observedAtMs must not be negative" }
            dao.insertCitation(citation)
        }

        suspend fun insertPassage(
            passage: CreativePassageEntity,
            fromDurationMs: Long? = null,
            toDurationMs: Long? = null,
        ) {
            require(passage.assertionId.isNotBlank() && passage.passageId.isNotBlank()) { "passage ids must not be blank" }
            require(validSpan(passage.fromStartMs, passage.fromEndMs, fromDurationMs)) {
                "passage source span must be both set with 0 <= start < end within duration, or both null"
            }
            require(validSpan(passage.toStartMs, passage.toEndMs, toDurationMs)) {
                "passage target span must be both set with 0 <= start < end within duration, or both null"
            }
            require(passage.fromStartMs != null || passage.toStartMs != null) { "passage must have at least one known side" }
            dao.insertPassage(passage)
        }

        suspend fun votes(edgeId: String): CreativeVoteRow = dao.votes(edgeId)

        suspend fun activeAssertions(
            edgeId: String,
            limit: Int = 50,
            offset: Int = 0,
        ): List<CreativeAssertionDetail> = dao.activeAssertions(edgeId, limit.coerceIn(1, 50), offset.coerceAtLeast(0))

        /** Active supporting SAMPLE_OF neighbours, direct first; 17th row marks truncation (ASTRA-047). */
        suspend fun neighbors(
            root: String,
            reverse: Boolean = false,
        ): CreativeNeighbors {
            val found = if (reverse) dao.reverseSampleEdges(root) else dao.forwardSampleEdges(root)
            val truncated = found.size > NEIGHBOR_CAP
            return CreativeNeighbors(found.take(NEIGHBOR_CAP), truncated)
        }

        suspend fun withdraw(
            assertionId: String,
            atMs: Long,
        ) {
            require(assertionId.isNotBlank()) { "assertionId must not be blank" }
            require(atMs >= 0L) { "withdrawnAtMs must not be negative" }
            dao.withdrawAssertion(assertionId, atMs)
        }

        suspend fun edgeKind(edgeId: String): String? = dao.edgeKind(edgeId)

        private fun validSpan(
            start: Long?,
            end: Long?,
            durationMs: Long?,
        ): Boolean {
            if (start == null && end == null) return true
            if (start == null || end == null) return false
            if (start < 0L || end <= start) return false
            if (durationMs != null && end > durationMs) return false
            return true
        }

        companion object {
            const val NEIGHBOR_CAP = 16
            val KINDS = setOf("SAMPLE_OF", "COVER_OF", "INTERPOLATION_OF")
            val STANCES = setOf("SUPPORT", "CHALLENGE")
        }
    }
