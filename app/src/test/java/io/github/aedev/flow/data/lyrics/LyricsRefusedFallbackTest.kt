package io.github.aedev.flow.data.lyrics

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** An answer the app refuses (its source was switched off mid-run) gives way to the next good one. */
class LyricsRefusedFallbackTest {
    private val line = LyricsReply.Found(LyricsKind.LINE, listOf(LyricsEntry(1L, "line")))
    private val plain = LyricsReply.Found(LyricsKind.PLAIN, listOf(LyricsEntry(0L, "plain")))

    private fun run(
        replies: Map<String, LyricsReply>,
        refused: Set<String>,
        shown: MutableList<String>,
    ) = LyricsProviderRun(
        sources = replies.keys.toList(),
        preferred = "YouTube",
        alreadyShown = null,
        ask = { source ->
            delay(100)
            replies.getValue(source)
        },
        show = { answer -> (answer.source !in refused).also { if (it) shown += answer.source } },
    )

    @Test
    fun `the next line synced answer shows when the preferred one is refused`() =
        runTest {
            val shown = mutableListOf<String>()

            val result = run(mapOf("YouTube" to line, "LrcLib" to line), refused = setOf("YouTube"), shown).run()

            assertThat(shown).containsExactly("LrcLib")
            assertThat(result.best?.source).isEqualTo("LrcLib")
        }

    @Test
    fun `plain lyrics show when the only line synced answer is refused`() =
        runTest {
            val shown = mutableListOf<String>()

            val result = run(mapOf("YouTube" to line, "LrcLib" to plain), refused = setOf("YouTube"), shown).run()

            assertThat(result.best?.source).isEqualTo("LrcLib")
            assertThat(result.everySourceMissed).isFalse()
        }
}
