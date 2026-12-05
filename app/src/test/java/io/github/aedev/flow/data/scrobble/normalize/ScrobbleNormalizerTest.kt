package io.github.aedev.flow.data.scrobble.normalize

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Cases from lastfm-scrobble-rules.md: high-confidence formatting is applied, risky edits are not. */
class ScrobbleNormalizerTest {
    @Test
    fun `youtube upload tags are stripped`() {
        val result =
            ScrobbleNormalizer.normalize(
                artist = "Artist",
                title = "Song (Official Music Video) [HD] (Lyrics)",
            )
        assertThat(result.confidence).isEqualTo(NormalizationConfidence.HIGH)
        assertThat(result.title).isEqualTo("Song")
    }

    @Test
    fun `topic suffix and stray punctuation are cleaned`() {
        val result = ScrobbleNormalizer.normalize(artist = "Artist - Topic", title = "Hellcat;")
        assertThat(result.artist).isEqualTo("Artist")
        assertThat(result.title).isEqualTo("Hellcat")
    }

    @Test
    fun `curly quotes and doubled spaces are straightened`() {
        val result = ScrobbleNormalizer.normalize(artist = "  The   Artist’s ", title = "Don’t  Stop")
        assertThat(result.artist).isEqualTo("The Artist's")
        assertThat(result.title).isEqualTo("Don't Stop")
    }

    @Test
    fun `a view count is not an artist`() {
        val result = ScrobbleNormalizer.normalize(artist = "3.9M views", title = "Song")
        assertThat(result.confidence).isEqualTo(NormalizationConfidence.NONE)
    }

    @Test
    fun `numbered episodes and view-count titles are not songs`() {
        assertThat(ScrobbleNormalizer.normalize(artist = "Some Channel", title = "Episode 12").confidence).isEqualTo(
            NormalizationConfidence.NONE,
        )
        assertThat(
            ScrobbleNormalizer.normalize(artist = "Some Channel", title = "3.9M views - Funny clip").confidence,
        ).isEqualTo(NormalizationConfidence.NONE)
    }

    @Test
    fun `a name on the not-artists list is not scrobbleable`() {
        val lists = ScrobbleLists(notArtists = "Toby Turner\nContent Cop")
        val result = ScrobbleNormalizer.normalize(artist = "Toby Turner", title = "Funny clip", lists = lists)
        assertThat(result.confidence).isEqualTo(NormalizationConfidence.NONE)
    }

    @Test
    fun `a protected artist survives the not-artists list`() {
        val lists = ScrobbleLists(notArtists = "Che", protect = "Che")
        val result = ScrobbleNormalizer.normalize(artist = "Che", title = "Song (Leak)", lists = lists)
        assertThat(result.confidence).isEqualTo(NormalizationConfidence.HIGH)
        assertThat(result.artist).isEqualTo("Che")
    }

    @Test
    fun `a dash upload splits only when the left side is a known name`() {
        val lists = ScrobbleLists(joint = "Simon & Garfunkel")
        val split = ScrobbleNormalizer.normalize(artist = "Uploader", title = "Simon & Garfunkel - The Sound of Silence", lists = lists)
        assertThat(split.artist).isEqualTo("Simon & Garfunkel")
        assertThat(split.title).isEqualTo("The Sound of Silence")

        val kept = ScrobbleNormalizer.normalize(artist = "Uploader", title = "Unknown Person - Song")
        assertThat(kept.title).isEqualTo("Unknown Person - Song")
    }

    @Test
    fun `a dash version suffix becomes brackets instead of an artist split`() {
        val result = ScrobbleNormalizer.normalize(artist = "Artist", title = "Song - Live")
        assertThat(result.artist).isEqualTo("Artist")
        assertThat(result.title).isEqualTo("Song (Live)")
        assertThat(result.reasons.map { it.rule }).contains(NormalizationRule.VERSION_BRACKET)
    }

    @Test
    fun `a feature credit is noticed but left alone`() {
        val result = ScrobbleNormalizer.normalize(artist = "Artist", title = "Song ft. Guest")
        assertThat(result.confidence).isEqualTo(NormalizationConfidence.HIGH)
        assertThat(result.title).isEqualTo("Song ft. Guest")
        assertThat(result.reasons.map { it.rule }).contains(NormalizationRule.MEDIUM_RULE_SKIPPED)
    }

    @Test
    fun `a canon line renames the artist and leaves everyone else alone`() {
        val lists = ScrobbleLists(canon = "Ye => Kanye West\nbad line\nMF DOOM=>MF DOOM")
        val renamed = ScrobbleNormalizer.normalize(artist = "ye", title = "Song", lists = lists)
        assertThat(renamed.artist).isEqualTo("Kanye West")
        assertThat(renamed.confidence).isEqualTo(NormalizationConfidence.HIGH)
        assertThat(renamed.reasons.map { it.rule }).contains(NormalizationRule.CANON_ARTIST)

        val untouched = ScrobbleNormalizer.normalize(artist = "Yeat", title = "Song", lists = lists)
        assertThat(untouched.artist).isEqualTo("Yeat")
        assertThat(untouched.reasons.map { it.rule }).doesNotContain(NormalizationRule.CANON_ARTIST)
    }

    @Test
    fun `a protected artist is never renamed by a canon line`() {
        val lists = ScrobbleLists(protect = "Ye", canon = "Ye => Kanye West")
        val result = ScrobbleNormalizer.normalize(artist = "Ye", title = "Song", lists = lists)
        assertThat(result.artist).isEqualTo("Ye")
        assertThat(result.reasons.map { it.rule }).doesNotContain(NormalizationRule.CANON_ARTIST)
    }

    @Test
    fun `remaster and original mix tags are dropped but a bare remaster stays`() {
        assertThat(ScrobbleNormalizer.normalize(artist = "Artist", title = "Song (2017 Remaster)").title)
            .isEqualTo("Song")
        assertThat(ScrobbleNormalizer.normalize(artist = "Artist", title = "Song - Remastered 2009").title)
            .isEqualTo("Song")
        assertThat(ScrobbleNormalizer.normalize(artist = "Artist", title = "Song (Original Mix)").title)
            .isEqualTo("Song")
        assertThat(ScrobbleNormalizer.normalize(artist = "Artist", title = "Song (Remaster)").title)
            .isEqualTo("Song (Remaster)")
    }

    @Test
    fun `a pipe leak marker becomes a bracket so the leak stays its own song`() {
        val result = ScrobbleNormalizer.normalize(artist = "Artist", title = "Song | NEW LEAK")
        assertThat(result.confidence).isEqualTo(NormalizationConfidence.HIGH)
        assertThat(result.title).isEqualTo("Song (Leak)")
    }

    @Test
    fun `missing metadata is blocked`() {
        assertThat(ScrobbleNormalizer.normalize(artist = " ", title = "Song").confidence).isEqualTo(
            NormalizationConfidence.NONE,
        )
        assertThat(ScrobbleNormalizer.normalize(artist = "Artist", title = " ").confidence).isEqualTo(
            NormalizationConfidence.NONE,
        )
    }
}
