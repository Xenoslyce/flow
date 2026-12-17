package io.github.aedev.flow.data.recommendation.music.graph

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import io.github.aedev.flow.data.local.entity.CreativeAssertionEntity
import io.github.aedev.flow.data.local.entity.CreativeCitationEntity
import io.github.aedev.flow.data.local.entity.CreativeEdgeEntity
import io.github.aedev.flow.data.local.entity.CreativeOriginEntity
import io.github.aedev.flow.data.local.entity.CreativePassageEntity
import io.github.aedev.flow.data.local.entity.CreativeRefEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * ULTRA-047 provenance store tests mirroring ASTRA-047.sql smoke checks: both claim sides are kept
 * and shown, supporters count distinct origins, withdrawal hides walks, traversal caps at 16 with
 * an overflow signal, and the invalid shapes rejected by SQL checks are rejected in the store.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class CreativeGraphStoreTest {
    private lateinit var db: AppDatabase
    private lateinit var store: CreativeGraphStore

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        store = CreativeGraphStore(db.creativeGraphDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedAtoB() {
        store.insertRef(CreativeRefEntity("a", "mb", "1", "A"))
        store.insertRef(CreativeRefEntity("b", "mb", "2", "B"))
        store.insertEdge(CreativeEdgeEntity("e", "SAMPLE_OF", "a", "b"))
        store.insertOrigin(CreativeOriginEntity("x", "mb", "1"))
        store.insertOrigin(CreativeOriginEntity("y", "manual", "1"))
        store.insertAssertion(CreativeAssertionEntity("s", "e", "x", "SUPPORT", "1", null, 1, 2, null))
        store.insertAssertion(CreativeAssertionEntity("n", "e", "y", "CHALLENGE", "2", null, 1, 2, null))
        store.insertCitation(CreativeCitationEntity("s", "1", null, "origin", 2))
        store.insertCitation(CreativeCitationEntity("s", "2", null, "mirror", 2))
        store.insertPassage(CreativePassageEntity("s", "1", 0, 10, null, null), fromDurationMs = 10)
    }

    @Test
    fun `both sides are stored and shown while supporters count distinct origins`() =
        runBlocking<Unit> {
            seedAtoB()
            // A copied second SUPPORT assertion from the same origin must not raise the vote.
            store.insertAssertion(CreativeAssertionEntity("s2", "e", "x", "SUPPORT", "copy", null, 1, 2, null))

            val votes = store.votes("e")
            val detail = store.activeAssertions("e")
            val neighbors = store.neighbors("a")

            assertThat(votes.supporters).isEqualTo(1)
            assertThat(votes.disputed).isEqualTo(1)
            assertThat(detail.map { it.stance })
                .containsExactly("CHALLENGE", "SUPPORT", "SUPPORT", "SUPPORT")
                .inOrder()
            assertThat(detail.map { it.provider })
                .containsExactly("manual", "mb", "mb", "mb")
                .inOrder()
            assertThat(store.neighbors("a").rows.map { it.neighborId }).containsExactly("b")
            assertThat(neighbors.truncated).isFalse()
            assertThat(db.creativeGraphDao().citationCount("s")).isEqualTo(2)
            assertThat(db.creativeGraphDao().passageCount("s")).isEqualTo(1)
        }

    @Test
    fun `withdrawing the support hides the walk and turns the vote into a dispute`() =
        runBlocking<Unit> {
            seedAtoB()

            store.withdraw("s", 3L)

            assertThat(store.neighbors("a").rows).isEmpty()
            assertThat(store.neighbors("b", reverse = true).rows).isEmpty()
            assertThat(store.votes("e").supporters).isEqualTo(0)
            assertThat(store.votes("e").disputed).isEqualTo(1)
            assertThat(store.activeAssertions("e").map { it.assertionId }).containsExactly("n")
        }

    @Test
    fun `reverse traversal reports who samples the root`() =
        runBlocking<Unit> {
            seedAtoB()

            val reverse = store.neighbors("b", reverse = true)

            assertThat(reverse.rows.map { it.neighborId }).containsExactly("a")
            assertThat(reverse.rows.single().edgeId).isEqualTo("e")
        }

    @Test
    fun `traversal caps at sixteen neighbors and reports overflow`() =
        runBlocking<Unit> {
            store.insertRef(CreativeRefEntity("root", "mb", "0", "Root"))
            store.insertOrigin(CreativeOriginEntity("x", "mb", "1"))
            for (index in 1..17) {
                val target = "t$index"
                val edge = "e$index"
                store.insertRef(CreativeRefEntity(target, "mb", target, target))
                store.insertEdge(CreativeEdgeEntity(edge, "SAMPLE_OF", "root", target))
                store.insertAssertion(CreativeAssertionEntity("a$index", edge, "x", "SUPPORT", "u$index", null, 1, 2, null))
            }

            val found = store.neighbors("root")

            assertThat(found.rows).hasSize(16)
            assertThat(found.truncated).isTrue()
            assertThat(found.rows.first().neighborId).isEqualTo("t1")
        }

    @Test
    fun `invalid edge, assertion and passage shapes are rejected before storage`() =
        runBlocking<Unit> {
            seedAtoB()

            val selfEdge = runCatching { store.insertEdge(CreativeEdgeEntity("bad", "SAMPLE_OF", "a", "a")) }.exceptionOrNull()
            val kindEdge = runCatching { store.insertEdge(CreativeEdgeEntity("bad", "RELATED", "a", "b")) }.exceptionOrNull()
            val badStance =
                runCatching {
                    store.insertAssertion(CreativeAssertionEntity("bad", "e", "x", "MAYBE", "u", null, 1, 2, null))
                }.exceptionOrNull()
            val timeOrder =
                runCatching {
                    store.insertAssertion(CreativeAssertionEntity("bad", "e", "x", "SUPPORT", "u2", null, 5, 2, null))
                }.exceptionOrNull()
            val halfSpan =
                runCatching {
                    store.insertPassage(CreativePassageEntity("s", "half", 0, null, null, null))
                }.exceptionOrNull()
            val emptySpan =
                runCatching {
                    store.insertPassage(CreativePassageEntity("s", "zero", 10, 10, null, null))
                }.exceptionOrNull()
            val noSide =
                runCatching {
                    store.insertPassage(CreativePassageEntity("s", "none", null, null, null, null))
                }.exceptionOrNull()
            val beyondDuration =
                runCatching {
                    store.insertPassage(CreativePassageEntity("s", "long", 0, 11, null, null), fromDurationMs = 10)
                }.exceptionOrNull()
            val missingRef =
                runCatching {
                    store.insertRef(CreativeRefEntity("", "mb", "9", "Blank"))
                }.exceptionOrNull()

            listOf(selfEdge, kindEdge, badStance, timeOrder, halfSpan, emptySpan, noSide, beyondDuration, missingRef).forEach {
                assertThat(it).isInstanceOf(IllegalArgumentException::class.java)
            }
        }
}
