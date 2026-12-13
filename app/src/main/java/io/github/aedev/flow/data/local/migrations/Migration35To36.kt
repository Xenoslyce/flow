package io.github.aedev.flow.data.local.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// Occurrences are rows, not videos: the key becomes (playlistId, position) so one playlist can
// hold the same video twice (ULTRA-037). Legacy rows with a duplicated position keep the last
// row written by INSERT OR REPLACE; positions were unique per playlist in practice.
class Migration35To36 : Migration(35, 36) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `playlist_video_cross_ref_new` (
                `playlistId` TEXT NOT NULL,
                `videoId` TEXT NOT NULL,
                `position` INTEGER NOT NULL,
                `addedAt` INTEGER NOT NULL,
                PRIMARY KEY(`playlistId`, `position`),
                FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`videoId`) REFERENCES `videos`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT OR REPLACE INTO `playlist_video_cross_ref_new` (`playlistId`, `videoId`, `position`, `addedAt`)
            SELECT `playlistId`, `videoId`, `position`, `addedAt` FROM `playlist_video_cross_ref`
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE `playlist_video_cross_ref`")
        db.execSQL("ALTER TABLE `playlist_video_cross_ref_new` RENAME TO `playlist_video_cross_ref`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_video_cross_ref_videoId` ON `playlist_video_cross_ref` (`videoId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_video_cross_ref_playlistId` ON `playlist_video_cross_ref` (`playlistId`)")
    }
}
