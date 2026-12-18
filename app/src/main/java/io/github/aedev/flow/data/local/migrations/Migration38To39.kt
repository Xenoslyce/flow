package io.github.aedev.flow.data.local.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds the creative-relationship provenance tables (ULTRA-047, DB 38 -> 39). */
class Migration38To39 : Migration(38, 39) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `creative_ref` (
                `refId` TEXT NOT NULL,
                `namespace` TEXT NOT NULL,
                `externalId` TEXT NOT NULL,
                `label` TEXT NOT NULL,
                PRIMARY KEY(`refId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_creative_ref_namespace_externalId` ON `creative_ref` (`namespace`, `externalId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `creative_edge` (
                `edgeId` TEXT NOT NULL,
                `kind` TEXT NOT NULL CHECK(`kind` IN ('SAMPLE_OF','COVER_OF','INTERPOLATION_OF')),
                `fromId` TEXT NOT NULL,
                `toId` TEXT NOT NULL,
                PRIMARY KEY(`edgeId`),
                FOREIGN KEY(`fromId`) REFERENCES `creative_ref`(`refId`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`toId`) REFERENCES `creative_ref`(`refId`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                CHECK(`fromId` <> `toId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_creative_edge_fromId_kind_toId` ON `creative_edge` (`fromId`, `kind`, `toId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_creative_edge_toId_kind_fromId` ON `creative_edge` (`toId`, `kind`, `fromId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `creative_origin` (
                `originId` TEXT NOT NULL,
                `provider` TEXT NOT NULL,
                `primaryKeyText` TEXT NOT NULL,
                PRIMARY KEY(`originId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_creative_origin_provider_primaryKeyText` ON `creative_origin` (`provider`, `primaryKeyText`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `creative_assertion` (
                `assertionId` TEXT NOT NULL,
                `edgeId` TEXT NOT NULL,
                `originId` TEXT NOT NULL,
                `stance` TEXT NOT NULL CHECK(`stance` IN ('SUPPORT','CHALLENGE')),
                `upstreamId` TEXT NOT NULL,
                `revision` TEXT,
                `firstSeenMs` INTEGER NOT NULL,
                `observedAtMs` INTEGER NOT NULL,
                `withdrawnAtMs` INTEGER,
                PRIMARY KEY(`assertionId`),
                FOREIGN KEY(`edgeId`) REFERENCES `creative_edge`(`edgeId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`originId`) REFERENCES `creative_origin`(`originId`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                CHECK(`observedAtMs` >= `firstSeenMs`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_creative_assertion_edgeId_originId_stance_upstreamId` ON `creative_assertion` (`edgeId`, `originId`, `stance`, `upstreamId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_creative_assertion_edgeId_withdrawnAtMs_stance_originId` ON `creative_assertion` (`edgeId`, `withdrawnAtMs`, `stance`, `originId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_creative_assertion_originId_upstreamId` ON `creative_assertion` (`originId`, `upstreamId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `creative_citation` (
                `assertionId` TEXT NOT NULL,
                `citationKey` TEXT NOT NULL,
                `url` TEXT,
                `label` TEXT NOT NULL,
                `observedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`assertionId`, `citationKey`),
                FOREIGN KEY(`assertionId`) REFERENCES `creative_assertion`(`assertionId`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `creative_passage` (
                `assertionId` TEXT NOT NULL,
                `passageId` TEXT NOT NULL,
                `fromStartMs` INTEGER,
                `fromEndMs` INTEGER,
                `toStartMs` INTEGER,
                `toEndMs` INTEGER,
                PRIMARY KEY(`assertionId`, `passageId`),
                FOREIGN KEY(`assertionId`) REFERENCES `creative_assertion`(`assertionId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                CHECK((`fromStartMs` IS NULL AND `fromEndMs` IS NULL) OR
                    (`fromStartMs` IS NOT NULL AND `fromEndMs` IS NOT NULL AND `fromStartMs` >= 0 AND `fromEndMs` > `fromStartMs`)),
                CHECK((`toStartMs` IS NULL AND `toEndMs` IS NULL) OR
                    (`toStartMs` IS NOT NULL AND `toEndMs` IS NOT NULL AND `toStartMs` >= 0 AND `toEndMs` > `toStartMs`)),
                CHECK(`fromStartMs` IS NOT NULL OR `toStartMs` IS NOT NULL)
            )
            """.trimIndent(),
        )
    }
}
