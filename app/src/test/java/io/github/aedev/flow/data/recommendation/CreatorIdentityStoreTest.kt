package io.github.aedev.flow.data.recommendation

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * ULTRA-054 (V07): identical display names across providers must never merge profiles;
 * only verified or user-confirmed links may.
 */
class CreatorIdentityStoreTest {
    private fun store() = CreatorIdentityStore(mockk<Context>(relaxed = true))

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
    fun `unlinked channels keep raw provider keys`() {
        val store = store()
        assertThat(store.canonicalKey(yt)).isEqualTo("youtube:UCsame")
        assertThat(store.canonicalKey(kick)).isEqualTo("kick:comfy")
    }
}
