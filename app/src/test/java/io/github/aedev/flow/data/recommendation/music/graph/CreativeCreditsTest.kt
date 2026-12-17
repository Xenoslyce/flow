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

/** ULTRA-047 credits lookup: search parsing, rate-limited client URL, provenance claims with both sides. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class CreativeCreditsTest {
    private val subject = "11111111-1111-1111-1111-111111111111"
    private val source = "22222222-2222-2222-2222-222222222222"
    private val sampler = "33333333-3333-3333-3333-333333333333"

    private val searchJson =
        """
        {
          "recordings": [
            {"id":"$subject","title":"Subject Song","score":95,
             "artist-credit":[{"name":"Artist","joinphrase":" feat. "},{"name":"Guest","joinphrase":""}]},
            {"id":"$source","title":"Source Song","score":80,"artist-credit":[{"name":"Old Artist","joinphrase":""}]},
            {"id":"$subject","title":"Duplicate lower","score":10,"artist-credit":[]},
            {"id":"not-an-mbid","title":"Bad","score":100,"artist-credit":[]},
            {"id":"$sampler","title":"","score":100,"artist-credit":[]}
          ]
        }
        """.trimIndent()

    @Test
    fun `search parser sorts dedupes validates ids and joins artist credits`() {
        val candidates = MusicBrainzRecordingSearchParser.parse(searchJson)

        assertThat(candidates.map { it.mbid }).containsExactly(subject, source).inOrder()
        assertThat(candidates.first().title).isEqualTo("Subject Song")
        assertThat(candidates.first().artist).isEqualTo("Artist feat. Guest")
        assertThat(candidates.first().score).isEqualTo(95)
        assertThat(MusicBrainzRecordingSearchParser.parse("{oops")).isEmpty()
        assertThat(MusicBrainzRecordingSearchParser.parse("""{"recordings":[]}""")).isEmpty()
    }

    @Test
    fun `client search URL carries query json and limit and shares the rate limit`() =
        runBlocking<Unit> {
            var time = 0L
            val urls = mutableListOf<String>()
            val sleeps = mutableListOf<Long>()
            val client =
                MusicBrainzClient(
                    fetch = { url ->
                        urls += url
                        """{"recordings":[]}"""
                    },
                    now = { time },
                    sleep = { ms ->
                        sleeps += ms
                        time += ms
                    },
                )

            client.searchRecordings("Artist Name", "Song Title")
            time = 250L
            client.searchRecordings("Artist Name", "Song Title")

            assertThat(urls).hasSize(2)
            assertThat(urls.first()).startsWith("https://musicbrainz.org/ws/2/recording?")
            assertThat(urls.first()).contains("query=")
            assertThat(urls.first()).contains("fmt=json")
            assertThat(urls.first()).contains("limit=8")
            assertThat(urls.first()).contains("Song%20Title")
            assertThat(urls.first()).contains("Artist%20Name")
            assertThat(sleeps).containsExactly(750L)
        }

    @Test
    fun `repository searches ingests and returns both claim directions with both stances`() =
        runBlocking<Unit> {
            val db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                val store = CreativeGraphStore(db.creativeGraphDao())
                val relationsJson =
                    """
                    {
                      "id": "$subject", "title": "Subject Song",
                      "relations": [
                        {"id":"rel-forward","type-id":"9efd9ce9-e702-448b-8e76-641515e8fe62","direction":"forward",
                         "recording":{"id":"$source","title":"Source Song"}},
                        {"id":"rel-backward","type-id":"9efd9ce9-e702-448b-8e76-641515e8fe62","direction":"backward",
                         "recording":{"id":"$sampler","title":"Sampler Song"}}
                      ]
                    }
                    """.trimIndent()
                var time = 0L
                val client =
                    MusicBrainzClient(
                        fetch = { url ->
                            if (url.contains("/ws/2/recording?")) searchJson else relationsJson
                        },
                        now = { time },
                        sleep = { time += it },
                    )
                val ingest = CreativeGraphIngest(client, store) { time }
                val repository = CreativeCreditsRepository(client, store, ingest)

                val found = repository.search("Artist", "Subject Song").getOrThrow()
                assertThat(found.map { it.mbid }).containsExactly(subject, source).inOrder()

                val credits = repository.ingestAndLoad(subject).getOrThrow()
                assertThat(credits.truncated).isFalse()
                assertThat(credits.claims.map { it.direction })
                    .containsExactly(CreativeDirection.SAMPLES, CreativeDirection.SAMPLED_BY)
                    .inOrder()
                val forward = credits.claims.first { it.direction == CreativeDirection.SAMPLES }
                assertThat(forward.otherLabel).isEqualTo("Source Song")
                assertThat(forward.supporters).isEqualTo(1)
                assertThat(forward.disputed).isFalse()
                assertThat(forward.assertions.single().url).contains(subject)
                val reverse = credits.claims.first { it.direction == CreativeDirection.SAMPLED_BY }
                assertThat(reverse.otherLabel).isEqualTo("Sampler Song")

                // A challenge from another origin is shown beside the support, not hidden.
                val edgeId = forward.edgeId
                val origin = store.upsertOrigin("musicbrainz", "challenge-rel")
                store.observeAssertion(edgeId, origin, "CHALLENGE", "challenge-rel", "rev", time + 1_000L)
                val disputed = store.creditClaims(subject)
                val updated = disputed.claims.first { it.direction == CreativeDirection.SAMPLES }
                assertThat(updated.disputed).isTrue()
                assertThat(updated.supporters).isEqualTo(1)
                assertThat(updated.assertions.map { it.stance }).containsExactly("CHALLENGE", "SUPPORT")
            } finally {
                db.close()
            }
        }
}
