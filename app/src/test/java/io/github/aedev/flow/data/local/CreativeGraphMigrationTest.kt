package io.github.aedev.flow.data.local

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.entity.CreativeRefEntity
import io.github.aedev.flow.data.local.migrations.MIGRATIONS
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * ULTRA-047: a v38 profile database (no creative tables) upgrades to v39 through Migration38To39
 * and the migrated tables are usable by CreativeGraphDao.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class CreativeGraphMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `version 38 upgrades to 39 with creative tables alongside existing data`() =
        runBlocking {
            val name = "creative_migration"
            context.deleteDatabase(name)
            val schema =
                Json
                    .parseToJsonElement(File("schemas/io.github.aedev.flow.data.local.AppDatabase/38.json").readText())
                    .jsonObject
                    .getValue("database")
                    .jsonObject
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                    val table = entity.text("tableName")
                    db.execSQL(entity.text("createSql").replace("\${TABLE_NAME}", table))
                    entity["indices"]?.jsonArray?.forEach { db.execSQL(it.jsonObject.text("createSql").replace("\${TABLE_NAME}", table)) }
                }
                schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
                db.execSQL(
                    "INSERT INTO music_station_feedback (songKey, videoId, skips, likes, banned, updatedAt) VALUES ('k','v',0,0,0,1)",
                )
                db.version = 38
            }

            val database =
                Room
                    .databaseBuilder(context, AppDatabase::class.java, name)
                    .addMigrations(*MIGRATIONS)
                    .allowMainThreadQueries()
                    .build()
            try {
                val dao = database.creativeGraphDao()
                dao.insertRef(CreativeRefEntity("a", "mb", "1", "A"))
                dao.insertRef(CreativeRefEntity("b", "mb", "2", "B"))
                dao.insertEdge(
                    io.github.aedev.flow.data.local.entity
                        .CreativeEdgeEntity("e", "SAMPLE_OF", "a", "b"),
                )
                assertThat(dao.edgeKind("e")).isEqualTo("SAMPLE_OF")
                database.openHelper.readableDatabase
                    .query("SELECT COUNT(*) FROM creative_ref")
                    .use {
                        it.moveToFirst()
                        assertThat(it.getInt(0)).isEqualTo(2)
                    }
                database.openHelper.readableDatabase
                    .query("SELECT COUNT(*) FROM music_station_feedback")
                    .use {
                        it.moveToFirst()
                        assertThat(it.getInt(0)).isEqualTo(1)
                    }
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
        }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
}
