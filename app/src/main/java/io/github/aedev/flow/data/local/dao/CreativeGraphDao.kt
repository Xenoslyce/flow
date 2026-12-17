package io.github.aedev.flow.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.aedev.flow.data.local.entity.CreativeAssertionEntity
import io.github.aedev.flow.data.local.entity.CreativeCitationEntity
import io.github.aedev.flow.data.local.entity.CreativeEdgeEntity
import io.github.aedev.flow.data.local.entity.CreativeOriginEntity
import io.github.aedev.flow.data.local.entity.CreativePassageEntity
import io.github.aedev.flow.data.local.entity.CreativeRefEntity

data class CreativeEdgeTargetRow(
    val edgeId: String,
    val neighborId: String,
)

data class CreativeVoteRow(
    val supporters: Int,
    val disputed: Int,
)

data class CreativeAssertionDetail(
    val assertionId: String,
    val stance: String,
    val originId: String,
    val provider: String,
    val revision: String?,
    val observedAtMs: Long,
    val citationKey: String?,
    val url: String?,
    val label: String?,
)

@Dao
interface CreativeGraphDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRefIgnore(ref: CreativeRefEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEdgeIgnore(edge: CreativeEdgeEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOriginIgnore(origin: CreativeOriginEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAssertionIgnore(assertion: CreativeAssertionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCitationIgnore(citation: CreativeCitationEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPassageIgnore(passage: CreativePassageEntity)

    @Query("SELECT refId FROM creative_ref WHERE namespace = :namespace AND externalId = :externalId")
    suspend fun refId(
        namespace: String,
        externalId: String,
    ): String?

    @Query("SELECT edgeId FROM creative_edge WHERE fromId = :fromId AND kind = :kind AND toId = :toId")
    suspend fun edgeId(
        fromId: String,
        kind: String,
        toId: String,
    ): String?

    @Query("SELECT originId FROM creative_origin WHERE provider = :provider AND primaryKeyText = :primaryKeyText")
    suspend fun originId(
        provider: String,
        primaryKeyText: String,
    ): String?

    @Query(
        "SELECT assertionId FROM creative_assertion WHERE edgeId = :edgeId AND originId = :originId " +
            "AND stance = :stance AND upstreamId = :upstreamId",
    )
    suspend fun assertionId(
        edgeId: String,
        originId: String,
        stance: String,
        upstreamId: String,
    ): String?

    @Query(
        "UPDATE creative_assertion SET revision = :revision, observedAtMs = MAX(observedAtMs, :observedAtMs), " +
            "withdrawnAtMs = NULL WHERE assertionId = :assertionId",
    )
    suspend fun observeAssertion(
        assertionId: String,
        revision: String?,
        observedAtMs: Long,
    )

    @Query("SELECT firstSeenMs FROM creative_assertion WHERE assertionId = :assertionId")
    suspend fun assertionFirstSeen(assertionId: String): Long?

    @Query("SELECT observedAtMs FROM creative_assertion WHERE assertionId = :assertionId")
    suspend fun assertionObservedAt(assertionId: String): Long?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRef(ref: CreativeRefEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEdge(edge: CreativeEdgeEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrigin(origin: CreativeOriginEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAssertion(assertion: CreativeAssertionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCitation(citation: CreativeCitationEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPassage(passage: CreativePassageEntity)

    /** Forward SAMPLE_OF edges from [root] with an active supporting assertion; LIMIT 17 signals overflow. */
    @Query(
        """
        SELECT e.edgeId AS edgeId, e.toId AS neighborId FROM creative_edge e
        WHERE e.fromId = :root AND e.kind = 'SAMPLE_OF' AND EXISTS (
            SELECT 1 FROM creative_assertion a
            WHERE a.edgeId = e.edgeId AND a.withdrawnAtMs IS NULL AND a.stance = 'SUPPORT')
        ORDER BY e.toId LIMIT 17
        """,
    )
    suspend fun forwardSampleEdges(root: String): List<CreativeEdgeTargetRow>

    /** Reverse SAMPLE_OF edges into [root] with an active supporting assertion; LIMIT 17 signals overflow. */
    @Query(
        """
        SELECT e.edgeId AS edgeId, e.fromId AS neighborId FROM creative_edge e
        WHERE e.toId = :root AND e.kind = 'SAMPLE_OF' AND EXISTS (
            SELECT 1 FROM creative_assertion a
            WHERE a.edgeId = e.edgeId AND a.withdrawnAtMs IS NULL AND a.stance = 'SUPPORT')
        ORDER BY e.fromId LIMIT 17
        """,
    )
    suspend fun reverseSampleEdges(root: String): List<CreativeEdgeTargetRow>

    @Query(
        """
        SELECT CAST(COUNT(DISTINCT CASE WHEN stance = 'SUPPORT' THEN originId END) AS INTEGER) AS supporters,
            CAST(COALESCE(MAX(CASE WHEN stance = 'CHALLENGE' THEN 1 ELSE 0 END), 0) AS INTEGER) AS disputed
        FROM creative_assertion WHERE edgeId = :edgeId AND withdrawnAtMs IS NULL
        """,
    )
    suspend fun votes(edgeId: String): CreativeVoteRow

    @Query(
        """
        SELECT a.assertionId, a.stance, a.originId, o.provider, a.revision, a.observedAtMs,
            c.citationKey, c.url, c.label
        FROM creative_assertion a
        JOIN creative_origin o ON o.originId = a.originId
        LEFT JOIN creative_citation c ON c.assertionId = a.assertionId
        WHERE a.edgeId = :edgeId AND a.withdrawnAtMs IS NULL
        ORDER BY a.stance, a.originId, a.assertionId, c.citationKey
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun activeAssertions(
        edgeId: String,
        limit: Int,
        offset: Int,
    ): List<CreativeAssertionDetail>

    @Query("UPDATE creative_assertion SET withdrawnAtMs = :withdrawnAtMs WHERE assertionId = :assertionId")
    suspend fun withdrawAssertion(
        assertionId: String,
        withdrawnAtMs: Long,
    )

    @Query("SELECT COUNT(*) FROM creative_citation WHERE assertionId = :assertionId")
    suspend fun citationCount(assertionId: String): Int

    @Query("SELECT COUNT(*) FROM creative_passage WHERE assertionId = :assertionId")
    suspend fun passageCount(assertionId: String): Int

    @Query("SELECT kind FROM creative_edge WHERE edgeId = :edgeId")
    suspend fun edgeKind(edgeId: String): String?

    @Query("SELECT label FROM creative_ref WHERE refId = :refId")
    suspend fun refLabel(refId: String): String?
}
