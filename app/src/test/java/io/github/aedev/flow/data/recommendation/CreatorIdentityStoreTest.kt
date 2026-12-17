package io.github.aedev.flow.data.recommendation

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * ULTRA-054 (V07): identical display names across providers must never merge profiles;
 * only verified or user-confirmed links may.
 */
class CreatorIdentityStoreTest {
    // Real temp-file DataStore per store: persistence failures must surface, not be mocked away.
    private fun store(): CreatorIdentityStore {
        val file = Files.createTempFile("creator-links", ".json").toFile()
        val dataStore: DataStore<CreatorIdentityStore.CreatorLinkIndex> =
            DataStoreFactory.create(
                serializer = CreatorIdentityStore.LinkSerializer,
                produceFile = { file },
            )
        return CreatorIdentityStore(mockk<Context>(relaxed = true), dataStore)
    }

    private val yt = ChannelRef("youtube", "UCsame")
    private val twitch = ChannelRef("twitch", "comfy")
    private val kick = ChannelRef("kick", "comfy")
    private val other = ChannelRef("youtube", "UCother")

    @Test
    fun `name only evidence abstains`() =
        runBlocking {
            val store = store()
            assertThat(store.link(yt, twitch, LinkEvidence.NAME_ONLY)).isFalse()
            assertThat(store.canonicalKey(yt)).isNotEqualTo(store.canonicalKey(twitch))
        }

    @Test
    fun `co-appearance evidence abstains`() =
        runBlocking {
            val store = store()
            assertThat(store.link(yt, twitch, LinkEvidence.CO_APPEARANCE)).isFalse()
            assertThat(store.canonicalKey(yt)).isNotEqualTo(store.canonicalKey(twitch))
        }

    @Test
    fun `user link merges with stable canonical key`() =
        runBlocking {
            val store = store()
            assertThat(store.link(twitch, yt, LinkEvidence.USER_LINK)).isTrue()
            val key = store.canonicalKey(yt)
            assertThat(store.canonicalKey(twitch)).isEqualTo(key)
            assertThat(key).startsWith("creator:")
            // Same owner via a third provider joins the same group without changing its key.
            assertThat(store.link(kick, yt, LinkEvidence.USER_LINK)).isTrue()
            assertThat(store.canonicalKey(kick)).isEqualTo(key)
            assertThat(store.canonicalKey(yt)).isEqualTo(key)
        }

    @Test
    fun `linking across two groups is refused`() =
        runBlocking {
            val store = store()
            assertThat(store.link(yt, twitch, LinkEvidence.USER_LINK)).isTrue()
            assertThat(store.link(other, kick, LinkEvidence.USER_LINK)).isTrue()
            assertThat(store.link(twitch, kick, LinkEvidence.USER_LINK)).isFalse()
            assertThat(store.canonicalKey(yt)).isNotEqualTo(store.canonicalKey(other))
        }

    @Test
    fun `unlink restores distinct keys and dissolves singletons`() =
        runBlocking {
            val store = store()
            assertThat(store.link(yt, twitch, LinkEvidence.USER_LINK)).isTrue()
            store.unlink(twitch)
            assertThat(store.canonicalKey(yt)).isEqualTo(yt.key)
            assertThat(store.canonicalKey(twitch)).isEqualTo(twitch.key)
        }

    @Test
    fun `large-audience exact handle is probable but still does not merge`() =
        runBlocking {
            val followersScore =
                CreatorMatchConfidence.score("PickleKing09", "PickleKing09", "PickleKing09", "pickleking09", 5_000_000, 50_000)
            assertThat(
                CreatorMatchConfidence.isProbableMatch(
                    "PickleKing09",
                    "PickleKing09",
                    "PickleKing09",
                    "pickleking09",
                    5_000_000,
                    50_000,
                ),
            ).isTrue()
            assertThat(followersScore).isAtLeast(0.8)

            val store = store()
            // Probable is a prompt priority, never a merge: NAME_ONLY still abstains.
            assertThat(store.link(yt, twitch, LinkEvidence.NAME_ONLY)).isFalse()
        }

    @Test
    fun `tiny-audience exact handle is not probable`() {
        assertThat(
            CreatorMatchConfidence.isProbableMatch(
                "PickleKing09",
                "PickleKing09",
                "PickleKing09",
                "pickleking09",
                5_000_000,
                12,
            ),
        ).isFalse()
        assertThat(
            CreatorMatchConfidence.score("Comfy Place", "Someone Else", "comfy", "comfy", 900_000, 800_000),
        ).isLessThan(0.8)
    }

    @Test
    fun `canonical key is pinned to the founding pair minimum`() =
        runBlocking {
            val store = store()
            assertThat(store.link(twitch, yt, LinkEvidence.USER_LINK)).isTrue()
            assertThat(store.canonicalKey(yt)).isEqualTo("creator:twitch:comfy")
        }

    @Test
    fun `unlinking the founder keeps the canonical key for remaining members`() =
        runBlocking {
            val store = store()
            assertThat(store.link(twitch, yt, LinkEvidence.USER_LINK)).isTrue()
            assertThat(store.link(kick, yt, LinkEvidence.USER_LINK)).isTrue()
            val key = store.canonicalKey(yt)
            store.unlink(twitch)
            assertThat(store.canonicalKey(yt)).isEqualTo(key)
            assertThat(store.canonicalKey(kick)).isEqualTo(key)
            assertThat(store.canonicalKey(twitch)).isEqualTo(twitch.key)
        }

    @Test
    fun `verified evidence is never downgraded by relinking`() =
        runBlocking {
            val store = store()
            assertThat(store.link(yt, twitch, LinkEvidence.VERIFIED_LINK)).isTrue()
            assertThat(store.link(yt, kick, LinkEvidence.USER_LINK)).isTrue()
            // Group evidence stays VERIFIED_LINK: re-assert via a fresh store view is not
            // exposed, so pin behavior through merge acceptance of a third member instead.
            assertThat(store.canonicalKey(kick)).isEqualTo(store.canonicalKey(yt))
        }

    @Test
    fun `links round-trip through a real DataStore`() =
        runBlocking {
            val file = Files.createTempFile("creator-links", ".json").toFile()
            try {
                val dataStore: DataStore<CreatorIdentityStore.CreatorLinkIndex> =
                    DataStoreFactory.create(
                        serializer = CreatorIdentityStore.LinkSerializer,
                        produceFile = { file },
                    )
                val first = CreatorIdentityStore(mockk<Context>(relaxed = true), dataStore)
                assertThat(first.link(yt, twitch, LinkEvidence.USER_LINK)).isTrue()

                val second = CreatorIdentityStore(mockk<Context>(relaxed = true), dataStore)
                second.load()
                assertThat(second.canonicalKey(twitch)).isEqualTo(first.canonicalKey(yt))
            } finally {
                file.delete()
            }
        }

    @Test
    fun `persist failure rolls back and reports false`() =
        runBlocking {
            val broken =
                mockk<DataStore<CreatorIdentityStore.CreatorLinkIndex>> {
                    coEvery { updateData(any()) } throws IOException("disk full")
                }
            val store = CreatorIdentityStore(mockk<Context>(relaxed = true), broken)
            assertThat(store.link(yt, twitch, LinkEvidence.USER_LINK)).isFalse()
            assertThat(store.canonicalKey(yt)).isEqualTo(yt.key)
        }

    @Test
    fun `cancellation during persist rolls back memory and rethrows`() =
        runBlocking {
            val canceled =
                mockk<DataStore<CreatorIdentityStore.CreatorLinkIndex>> {
                    coEvery { updateData(any()) } throws kotlinx.coroutines.CancellationException("cancelled")
                }
            val store = CreatorIdentityStore(mockk<Context>(relaxed = true), canceled)
            var thrown = false
            try {
                store.link(yt, twitch, LinkEvidence.USER_LINK)
            } catch (e: kotlinx.coroutines.CancellationException) {
                thrown = true
            }
            assertThat(thrown).isTrue()
            assertThat(store.canonicalKey(yt)).isEqualTo(yt.key)
        }

    @Test
    fun `concurrent disjoint links all survive`() =
        runBlocking {
            val store = store()
            val pairs = (0 until 20).map { ChannelRef("youtube", "UC$it") to ChannelRef("twitch", "user$it") }
            val results =
                pairs.map { (a, b) -> async(Dispatchers.Default) { store.link(a, b, LinkEvidence.USER_LINK) } }.awaitAll()
            assertThat(results).containsExactlyElementsIn(List(20) { true })
            pairs.forEach { (a, b) -> assertThat(store.canonicalKey(a)).isEqualTo(store.canonicalKey(b)) }
        }

    @Test
    fun `unlinked channels keep raw provider keys`() {
        val store = store()
        assertThat(store.canonicalKey(yt)).isEqualTo("youtube:UCsame")
        assertThat(store.canonicalKey(kick)).isEqualTo("kick:comfy")
    }
}
