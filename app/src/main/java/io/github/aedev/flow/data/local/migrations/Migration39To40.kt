package io.github.aedev.flow.data.local.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds ledger generation pointer and versioned import operations (ULTRA-044, DB 39 -> 40). */
class Migration39To40 : Migration(39, 40) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `ledger_generation` (
                `id` INTEGER NOT NULL,
                `generationId` TEXT NOT NULL,
                `epoch` TEXT NOT NULL,
                `sequence` INTEGER NOT NULL,
                `brainFile` TEXT NOT NULL,
                `brainSha256` TEXT NOT NULL,
                `fingerprintsFile` TEXT NOT NULL,
                `fingerprintsSha256` TEXT NOT NULL,
                `baseSha256` TEXT,
                `reducerVersion` INTEGER NOT NULL,
                `committedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `import_ledger_operations` (
                `batchId` TEXT NOT NULL,
                `sequence` INTEGER NOT NULL,
                `schemaVersion` INTEGER NOT NULL,
                `replayNowMs` INTEGER NOT NULL,
                `mergeNowMs` INTEGER NOT NULL,
                `payloadJson` TEXT NOT NULL,
                `committedAtMs` INTEGER NOT NULL,
                `removedAtMs` INTEGER,
                PRIMARY KEY(`batchId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_import_ledger_operations_sequence` ON `import_ledger_operations` (`sequence`)",
        )
    }
}
