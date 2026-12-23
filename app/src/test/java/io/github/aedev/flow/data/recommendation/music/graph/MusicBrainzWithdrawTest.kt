package io.github.aedev.flow.data.recommendation.music.graph

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A credit MusicBrainz removed or flipped stops showing on the next lookup; a broken answer removes nothing. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class MusicBrainzWithdrawTest {
    private val subject = "11111111-1111-1111-1111-111111111111"
    private val source = "22222222-2222-2222-2222-222222222222"
    private val later = "33333333-3333-3333-3333-333333333333"
    private val sample = "9efd9ce9-e702-448b-8e76-641515e8fe62"

    private fun relation(
        id: String,
        direction: String,
        other: String,
    ) = """{"id":"$id","type-id":"$sample","direction":"$direction","recording":{"id":"$other","title":"Other"}}"""

    private fun answer(vararg relations: String) =
        """{"id":"$subject","title":"Subject Song","relations":[${relations.joinToString(",")}]}"""

    @Test
    fun `a removed or flipped relation is withdrawn and a broken answer keeps everything`() =
        runBlocking<Unit> {
            val db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                val store = CreativeGraphStore(db.creativeGraphDao())
                var clock = 1_000L
                var body = answer(relation("rel-forward", "forward", source), relation("rel-backward", "backward", later))
                val client = MusicBrainzClient(fetch = { body }, now = { clock }, sleep = {})
                val ingest = CreativeGraphIngest(client, store) { clock }
                ingest.ingestRecording(subject).getOrThrow()

                // An editor flips "subject samples source" to "source samples subject".
                clock = 5_000L
                body = answer(relation("rel-flipped", "backward", source), relation("rel-backward", "backward", later))
                ingest.ingestRecording(subject).getOrThrow()

                assertThat(store.neighbors("musicbrainz:$subject").rows).isEmpty()
                assertThat(store.neighbors("musicbrainz:$subject", reverse = true).rows.map { it.neighborId })
                    .containsExactly("musicbrainz:$source", "musicbrainz:$later")

                clock = 9_000L
                body = "{}"
                ingest.ingestRecording(subject).getOrThrow()
                assertThat(store.neighbors("musicbrainz:$subject", reverse = true).rows).hasSize(2)
            } finally {
                db.close()
            }
        }
}
