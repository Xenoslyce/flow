package io.github.aedev.flow.data.local

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.local.entity.LedgerGenerationEntity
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
 * ULTRA-044: a v39 profile database upgrades to v40 through Migration39To40, keeps existing data
 * and exposes the ledger generation pointer and import operation tables.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class LedgerGenerationMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `version 39 upgrades to 40 with ledger generation tables alongside existing data`() =
        runBlocking {
            val name = "ledger_generation_migration"
            context.deleteDatabase(name)
            val schema =
                Json
                    .parseToJsonElement(File("schemas/io.github.aedev.flow.data.local.AppDatabase/39.json").readText())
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
                db.version = 39
            }

            val database =
                Room
                    .databaseBuilder(context, AppDatabase::class.java, name)
                    .addMigrations(*MIGRATIONS)
                    .allowMainThreadQueries()
                    .build()
            try {
                val dao = database.ledgerGenerationDao()
                assertThat(dao.current()).isNull()
                val generation =
                    LedgerGenerationEntity(
                        generationId = "g1",
                        epoch = "e1",
                        sequence = 0,
                        brainFile = "gen_g1.brain",
                        brainSha256 = "a",
                        fingerprintsFile = "gen_g1.fingerprints",
                        fingerprintsSha256 = "b",
                        baseSha256 = "a",
                        reducerVersion = 1,
                        committedAtMs = 10,
                    )
                dao.upsertGeneration(generation)
                dao.upsertOperation(
                    ImportLedgerOperationEntity(
                        batchId = "b1",
                        sequence = 1,
                        schemaVersion = 1,
                        replayNowMs = 1,
                        mergeNowMs = 2,
                        payloadJson = "{}",
                        committedAtMs = 2,
                    ),
                )
                assertThat(dao.current()).isEqualTo(generation)
                assertThat(dao.operations().single().batchId).isEqualTo("b1")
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
