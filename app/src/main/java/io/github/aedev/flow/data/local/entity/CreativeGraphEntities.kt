package io.github.aedev.flow.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Creative-relationship provenance tables (ULTRA-047, per ASTRA-047.sql): one profile database,
 * stable reference IDs independent of volatile crawl ids, per-origin assertions keeping both support
 * and challenge sides, citations and recording-local passages. Hard SQL CHECK rules are mirrored by
 * CreativeGraphStore validators for fresh Room-created tables.
 */
@Entity(
    tableName = "creative_ref",
    indices = [Index(value = ["namespace", "externalId"], unique = true)],
)
data class CreativeRefEntity(
    @androidx.room.PrimaryKey val refId: String,
    val namespace: String,
    val externalId: String,
    val label: String,
)

@Entity(
    tableName = "creative_edge",
    primaryKeys = ["edgeId"],
    foreignKeys = [
        ForeignKey(
            entity = CreativeRefEntity::class,
            parentColumns = ["refId"],
            childColumns = ["fromId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = CreativeRefEntity::class,
            parentColumns = ["refId"],
            childColumns = ["toId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["fromId", "kind", "toId"], unique = true),
        Index(value = ["toId", "kind", "fromId"]),
    ],
)
data class CreativeEdgeEntity(
    val edgeId: String,
    val kind: String,
    val fromId: String,
    val toId: String,
)

@Entity(
    tableName = "creative_origin",
    indices = [Index(value = ["provider", "primaryKeyText"], unique = true)],
)
data class CreativeOriginEntity(
    @androidx.room.PrimaryKey val originId: String,
    val provider: String,
    val primaryKeyText: String,
)

@Entity(
    tableName = "creative_assertion",
    primaryKeys = ["assertionId"],
    foreignKeys = [
        ForeignKey(
            entity = CreativeEdgeEntity::class,
            parentColumns = ["edgeId"],
            childColumns = ["edgeId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CreativeOriginEntity::class,
            parentColumns = ["originId"],
            childColumns = ["originId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["edgeId", "originId", "stance", "upstreamId"], unique = true),
        Index(value = ["edgeId", "withdrawnAtMs", "stance", "originId"]),
        Index(value = ["originId", "upstreamId"]),
    ],
)
data class CreativeAssertionEntity(
    val assertionId: String,
    val edgeId: String,
    val originId: String,
    val stance: String,
    val upstreamId: String,
    val revision: String?,
    val firstSeenMs: Long,
    val observedAtMs: Long,
    val withdrawnAtMs: Long?,
)

@Entity(
    tableName = "creative_citation",
    primaryKeys = ["assertionId", "citationKey"],
    foreignKeys = [
        ForeignKey(
            entity = CreativeAssertionEntity::class,
            parentColumns = ["assertionId"],
            childColumns = ["assertionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CreativeCitationEntity(
    val assertionId: String,
    val citationKey: String,
    val url: String?,
    val label: String,
    val observedAtMs: Long,
)

@Entity(
    tableName = "creative_passage",
    primaryKeys = ["assertionId", "passageId"],
    foreignKeys = [
        ForeignKey(
            entity = CreativeAssertionEntity::class,
            parentColumns = ["assertionId"],
            childColumns = ["assertionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CreativePassageEntity(
    val assertionId: String,
    val passageId: String,
    val fromStartMs: Long?,
    val fromEndMs: Long?,
    val toStartMs: Long?,
    val toEndMs: Long?,
)
