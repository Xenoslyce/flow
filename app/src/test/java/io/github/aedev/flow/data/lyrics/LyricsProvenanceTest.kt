package io.github.aedev.flow.data.lyrics

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Cached lyrics carry their provenance (ULTRA-048): disabling a provider must be able to find
 * and purge its copies, hand-picked copies are exempt, and a provider save without provenance
 * clears stale attribution instead of inheriting it.
 */
class LyricsProvenanceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context by lazy { mockk<Context> { every { filesDir } returns folder.root } }
    private val entries = listOf(LyricsEntry(1L, "words"))

    private fun provenance(provider: String) = LyricsProvenance(provider, "LINE", fetchedAtMs = 42L)

    @Test
    fun `saved provenance reads back`() =
        runTest {
            LyricsCacheManager.saveLyrics(context, "v", entries, provenance("LRCLIB"))

            assertThat(LyricsCacheManager.lyricsProvenance(context, "v")).isEqualTo(provenance("LRCLIB"))
        }

    @Test
    fun `purge removes only the disabled provider's copies`() =
        runTest {
            LyricsCacheManager.saveLyrics(context, "a", entries, provenance("LRCLIB"))
            LyricsCacheManager.saveLyrics(context, "b", entries, provenance("BetterLyrics"))
            LyricsCacheManager.saveManualLyrics(context, "c", entries)

            val purged = LyricsCacheManager.purgeByProvider(context, "LRCLIB")

            assertThat(purged).containsExactly("a")
            assertThat(LyricsCacheManager.getLyrics(context, "a")).isNull()
            assertThat(LyricsCacheManager.getLyrics(context, "b")).isNotNull()
            assertThat(LyricsCacheManager.getLyrics(context, "c")).isNotNull()
            assertThat(LyricsCacheManager.lyricsProvenance(context, "c")?.provider).isEqualTo("manual")
        }

    @Test
    fun `a save without provenance clears stale attribution`() =
        runTest {
            LyricsCacheManager.saveLyrics(context, "v", entries, provenance("LRCLIB"))

            LyricsCacheManager.saveLyrics(context, "v", entries)

            assertThat(LyricsCacheManager.lyricsProvenance(context, "v")).isNull()
        }

    @Test
    fun `delete removes lyrics provenance and manual mark but keeps the sync offset`() =
        runTest {
            LyricsCacheManager.saveManualLyrics(context, "v", entries)
            LyricsCacheManager.saveSyncOffset(context, "v", 250L)

            LyricsCacheManager.deleteLyrics(context, "v")

            assertThat(LyricsCacheManager.getLyrics(context, "v")).isNull()
            assertThat(LyricsCacheManager.lyricsProvenance(context, "v")).isNull()
            assertThat(LyricsCacheManager.isManual(context, "v")).isFalse()
            assertThat(File(folder.root, "lyrics/v.offset").exists()).isTrue()
            assertThat(LyricsCacheManager.syncOffset(context, "v")).isEqualTo(250L)
        }

    @Test
    fun `evict also drops provenance`() =
        runTest {
            LyricsCacheManager.saveLyrics(context, "v", entries, provenance("LRCLIB"))

            LyricsCacheManager.evictLyrics(context, "v")

            assertThat(LyricsCacheManager.lyricsProvenance(context, "v")).isNull()
        }
}
