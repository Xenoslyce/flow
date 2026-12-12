package io.github.aedev.flow.data.local.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Two builds call themselves version 35: this fork's has the music station tables, and upstream's has a chosen cover
 * on each playlist. Version 36 is both, so this upgrade adds whichever half the file lacks and keeps every row.
 *
 * Flow Ultra draft (docs/ultra/room-36-draft.md): kept on its own branch until upstream's next release says
 * which version 36 is, and Bandit confirms.
 */
class Migration35To36 : Migration(35, 36) {
    override fun migrate(db: SupportSQLiteDatabase) {
        if (!db.hasColumn("playlists", "customCover")) {
            db.execSQL("ALTER TABLE `playlists` ADD COLUMN `customCover` TEXT")
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_station` (`id` INTEGER NOT NULL, `seeds` TEXT NOT NULL, " +
                "`depth` INTEGER NOT NULL, `weights` TEXT NOT NULL, `filledDepth` INTEGER NOT NULL, `pending` TEXT NOT NULL, " +
                "`emitted` TEXT NOT NULL, `recentArtists` TEXT NOT NULL, `active` INTEGER NOT NULL, " +
                "`startedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `music_station_feedback` (`songKey` TEXT NOT NULL, `videoId` TEXT NOT NULL, " +
                "`skips` INTEGER NOT NULL, `likes` INTEGER NOT NULL, `banned` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`songKey`))",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_music_station_feedback_banned` ON `music_station_feedback` (`banned`)",
        )
    }

    private fun SupportSQLiteDatabase.hasColumn(
        table: String,
        column: String,
    ): Boolean =
        query("PRAGMA table_info(`$table`)").use { cursor ->
            val name = cursor.getColumnIndexOrThrow("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }.any { it == column }
        }
}
