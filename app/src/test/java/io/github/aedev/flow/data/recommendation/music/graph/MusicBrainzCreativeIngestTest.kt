package io.github.aedev.flow.data.recommendation.music.graph

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * ULTRA-047 MusicBrainz ingest: recording relationship parsing normalizes forward/backward
 * sample claims, only the samples-material relationship UUID qualifies, the client paces at one
 * request per second, and repeated ingest is idempotent while advancing observedAt.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class MusicBrainzCreativeIngestTest {
    private val subject = "11111111-1111-1111-1111-111111111111"
    private val source = "22222222-2222-2222-2222-222222222222"
    private val later = "33333333-3333-3333-3333-333333333333"

    private val responseJson =
        """
        {
          "id": "$subject", "title": "Subject Song",
          "relations": [
            {"id":"rel-forward","type-id":"9efd9ce9-e702-448b-8e76-641515e8fe62","direction":"forward",
             "recording":{"id":"$source","title":"Source Song"}},
            {"id":"rel-backward","type-id":"9efd9ce9-e702-448b-8e76-641515e8fe62","direction":"backward",
             "recording":{"id":"$later","title":"Later Song"}},
            {"id":"rel-cover","type-id":"different-uuid","direction":"forward",
             "recording":{"id":"44444444-4444-4444-4444-444444444444","title":"Cover"}}
          ]
        }
        """.trimIndent()

    @Test
    fun `parser normalizes forward and backward sample claims only`() {
        val claims = MusicBrainzRelationsParser.parseSampleClaims(subject, responseJson, 5_000L)

        assertThat(claims).hasSize(2)
        val forward = claims.single { it.relationId == "rel-forward" }
        assertThat(forward.fromMbid).isEqualTo(subject)
        assertThat(forward.toMbid).isEqualTo(source)
        assertThat(forward.fromTitle).isEqualTo("Subject Song")
        assertThat(forward.toTitle).isEqualTo("Source Song")
        assertThat(forward.citationUrl).contains(subject)
        val backward = claims.single { it.relationId == "rel-backward" }
        assertThat(backward.fromMbid).isEqualTo(later)
        assertThat(backward.toMbid).isEqualTo(subject)
        assertThat(backward.fromTitle).isEqualTo("Later Song")
        assertThat(claims.none { it.relationId == "rel-cover" }).isTrue()
        assertThat(MusicBrainzRelationsParser.parseSampleClaims(subject, "{oops", 1L)).isEmpty()
    }

    @Test
    fun `client paces requests one second apart and rejects invalid ids`() =
        runBlocking {
            var time = 0L
            var fetches = 0
            val sleeps = mutableListOf<Long>()
            val client =
                MusicBrainzClient(
                    fetch = {
                        fetches++
                        "{}"
                    },
                    now = { time },
                    sleep = { ms ->
                        sleeps += ms
                        time += ms
                    },
                )

            client.recordingRelations(subject)
            time = 300L
            client.recordingRelations(subject)

            assertThat(fetches).isEqualTo(2)
            assertThat(sleeps).containsExactly(700L)
            val invalid = runCatching { client.recordingRelations("not-an-mbid") }
            assertThat(invalid.isFailure).isTrue()
            assertThat(fetches).isEqualTo(2)
        }

    @Test
    fun `repeated ingest is idempotent and advances observed time without duplicating claims`() =
        runBlocking<Unit> {
            val db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                val store = CreativeGraphStore(db.creativeGraphDao())
                var clock = 1_000L
                val client = MusicBrainzClient(fetch = { responseJson }, now = { clock }, sleep = {})
                val ingest = CreativeGraphIngest(client, store) { clock }

                val first = ingest.ingestRecording(subject)
                val firstEdge = "musicbrainz:$subject|SAMPLE_OF|musicbrainz:$source"
                val firstAssertion = "$firstEdge|musicbrainz:rel-forward|SUPPORT|rel-forward"
                clock = 5_000L
                val second = ingest.ingestRecording(subject)

                assertThat(first.getOrThrow().claims).isEqualTo(2)
                assertThat(second.getOrThrow().claims).isEqualTo(2)
                val forwardVotes = store.votes(firstEdge)
                assertThat(forwardVotes.supporters).isEqualTo(1)
                assertThat(forwardVotes.disputed).isEqualTo(0)
                assertThat(store.neighbors("musicbrainz:$subject").rows.map { it.neighborId })
                    .containsExactly("musicbrainz:$source")
                assertThat(store.neighbors("musicbrainz:$subject", reverse = true).rows.map { it.neighborId })
                    .containsExactly("musicbrainz:$later")
                val detail = store.activeAssertions(firstEdge)
                assertThat(detail).hasSize(1)
                assertThat(detail.single().citationKey).isEqualTo("mb-rel-forward")
                assertThat(detail.single().label).isEqualTo("MusicBrainz recording relationship")
                assertThat(db.creativeGraphDao().citationCount(firstAssertion)).isEqualTo(1)
                assertThat(store.assertionFirstSeen(firstAssertion)).isEqualTo(1_000L)
                assertThat(store.assertionObservedAt(firstAssertion)).isEqualTo(5_000L)
            } finally {
                db.close()
            }
        }
}
