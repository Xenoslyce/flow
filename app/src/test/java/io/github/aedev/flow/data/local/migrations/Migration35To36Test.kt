package io.github.aedev.flow.data.local.migrations

import android.app.Application
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.aedev.flow.data.local.AppDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Flow Ultra draft (docs/ultra/room-36-draft.md): each file starts from the schema an older build exported, then
 * the app's own database opens it, so Room runs the upgrades and checks the result against version 36 itself.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class Migration35To36Test {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration_35_to_36"

    @After
    fun deleteFile() {
        context.deleteDatabase(name)
    }

    @Test
    fun this_fork_s_35_gains_the_cover_and_keeps_its_rows() {
        createAt(version = 35) {
            execSQL(PLAYLIST_ROW)
            execSQL(
                "INSERT INTO music_station (id, seeds, depth, weights, filledDepth, pending, emitted, recentArtists, " +
                    "active, startedAt, updatedAt) VALUES (1, 'seed', 2, 'w', 1, 'p', 'e', 'r', 1, 5, 6)",
            )
            execSQL(
                "INSERT INTO music_station_feedback (songKey, videoId, skips, likes, banned, updatedAt) " +
                    "VALUES ('k', 'v', 1, 2, 1, 7)",
            )
        }

        openAndCheck { db ->
            db.single("SELECT name, position, customCover FROM playlists WHERE id = 'p1'") {
                assertEquals("Mix", it.getString(0))
                assertEquals(3, it.getInt(1))
                assertNull(it.getString(2))
            }
            db.single("SELECT seeds, depth FROM music_station WHERE id = 1") {
                assertEquals("seed", it.getString(0))
                assertEquals(2, it.getInt(1))
            }
            db.single("SELECT videoId, banned FROM music_station_feedback WHERE songKey = 'k'") {
                assertEquals("v", it.getString(0))
                assertEquals(1, it.getInt(1))
            }
        }
    }

    @Test
    fun upstream_s_35_keeps_its_cover_and_gains_the_station_tables() {
        createAt(version = 35, upstreamShape = true) {
            execSQL(
                "INSERT INTO playlists (id, name, description, thumbnailUrl, isPrivate, createdAt, videoCount, isMusic, " +
                    "isUserCreated, syncId, position, customCover) VALUES ('p1', 'Mix', '', 't', 0, 1, 0, 1, 1, NULL, 3, 'cover.jpg')",
            )
        }

        openAndCheck { db ->
            db.single("SELECT customCover FROM playlists WHERE id = 'p1'") { assertEquals("cover.jpg", it.getString(0)) }
            db.single("SELECT COUNT(*) FROM music_station") { assertEquals(0, it.getInt(0)) }
            db.single("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'index_music_station_feedback_banned'") {
                assertEquals(1, it.getInt(0))
            }
        }
    }

    @Test
    fun version_34_goes_through_35_to_36() {
        createAt(version = 34) { execSQL(PLAYLIST_ROW) }

        openAndCheck { db ->
            db.single("SELECT name, customCover FROM playlists WHERE id = 'p1'") {
                assertEquals("Mix", it.getString(0))
                assertNull(it.getString(1))
            }
            db.single("SELECT COUNT(*) FROM music_station_feedback") { assertEquals(0, it.getInt(0)) }
        }
    }

    /** Opens the file as the app does; Room throws here if any table differs from version 36. */
    private fun openAndCheck(check: (SupportSQLiteDatabase) -> Unit) {
        val database = AppDatabase.open(context, name)
        try {
            val db = database.openHelper.writableDatabase
            assertEquals(36, db.version)
            check(db)
        } finally {
            database.close()
        }
    }

    private fun SupportSQLiteDatabase.single(
        sql: String,
        read: (Cursor) -> Unit,
    ) {
        query(sql).use { cursor ->
            assertTrue("no row for $sql", cursor.moveToFirst())
            read(cursor)
            assertFalse("more than one row for $sql", cursor.moveToNext())
        }
    }

    /**
     * Builds [version] from this fork's exported schema. With [upstreamShape] it builds upstream's version 35
     * instead: the same tables less the station ones, with the cover on playlists.
     */
    private fun createAt(
        version: Int,
        upstreamShape: Boolean = false,
        rows: SQLiteDatabase.() -> Unit,
    ) {
        context.deleteDatabase(name)
        val schema =
            Json
                .parseToJsonElement(File("schemas/${AppDatabase::class.qualifiedName}/$version.json").readText())
                .jsonObject
                .getValue("database")
                .jsonObject
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.text("tableName")
                if (upstreamShape && table in STATION_TABLES) continue
                val create = if (upstreamShape && table == "playlists") UPSTREAM_35_PLAYLISTS else entity.text("createSql")
                db.execSQL(create.replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray?.forEach { db.execSQL(it.jsonObject.text("createSql").replace("\${TABLE_NAME}", table)) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.rows()
            db.version = version
        }
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private companion object {
        val STATION_TABLES = setOf("music_station", "music_station_feedback")

        /** Upstream's version 35 playlists table, from its exported 35.json. */
        const val UPSTREAM_35_PLAYLISTS =
            "CREATE TABLE IF NOT EXISTS `\${TABLE_NAME}` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`description` TEXT NOT NULL, `thumbnailUrl` TEXT NOT NULL, `isPrivate` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, `videoCount` INTEGER NOT NULL, `isMusic` INTEGER NOT NULL, " +
                "`isUserCreated` INTEGER NOT NULL, `syncId` TEXT, `position` INTEGER NOT NULL DEFAULT 0, " +
                "`customCover` TEXT, PRIMARY KEY(`id`))"

        const val PLAYLIST_ROW =
            "INSERT INTO playlists (id, name, description, thumbnailUrl, isPrivate, createdAt, videoCount, isMusic, " +
                "isUserCreated, syncId, position) VALUES ('p1', 'Mix', '', 't', 0, 1, 0, 1, 1, NULL, 3)"
    }
}
