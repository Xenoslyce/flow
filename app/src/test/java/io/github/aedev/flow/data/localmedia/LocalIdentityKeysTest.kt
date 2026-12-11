package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.utils.foldForSearch
import org.junit.Test
import kotlin.random.Random

/**
 * Local artist and album keys are stored (pinned names), and sort keys order every list, so the
 * fast paths in [localNameKey], [localSortKey] and [isRawLocalIdentifier] have to give exactly what
 * the plain regex versions gave. [Reference] is a frozen copy of those; these tests hold the live
 * functions to it on every character and on generated names.
 */
class LocalIdentityKeysTest {
    @Test
    fun `every character keys and sorts as before`() {
        for (code in 0 until 0x10000) {
            val c = code.toChar()
            for (text in listOf("Ab${c}C 1$c-$c x", "$c", "${c}the $c", "the$c x", "a${c}b", "&$c&", " $c an x$c ")) {
                assertThat(localNameKey(text)).isEqualTo(Reference.nameKey(text))
                assertThat(localSortKey(text)).isEqualTo(Reference.sortKey(text))
            }
            for (text in listOf("stream-1$c", "stream-$c", "copy_a$c", "dQw4w9WgXc$c", "ABcdEFgh_-$c", " $c")) {
                assertThat(isRawLocalIdentifier(text)).isEqualTo(Reference.isRawIdentifier(text))
            }
        }
    }

    @Test
    fun `generated names key and sort as before`() {
        val random = Random(5)
        repeat(50_000) {
            val text = (0 until random.nextInt(8)).joinToString("") { PIECES.random(random) }
            assertThat(localNameKey(text)).isEqualTo(Reference.nameKey(text))
            assertThat(localArtistKey(text)).isEqualTo(Reference.nameKey(localCreditName(text)))
            assertThat(localSortKey(text)).isEqualTo(Reference.sortKey(text))
            assertThat(isRawLocalIdentifier(text)).isEqualTo(Reference.isRawIdentifier(text))
        }
    }

    @Test
    fun `a library's shared keys are the plain keys`() {
        val keys = LocalKeys()
        val random = Random(9)
        repeat(5_000) {
            val text = (0 until random.nextInt(5)).joinToString("") { PIECES.random(random) }
            val folder = "Music/" + PIECES.random(random) + "/"
            assertThat(keys.artist(text)).isEqualTo(localArtistKey(text))
            assertThat(keys.name(text)).isEqualTo(localNameKey(text))
            assertThat(keys.identity(text)).isEqualTo(localIdentityKey(text))
            assertThat(keys.folder(folder)).isEqualTo(localFolderIdentity(folder))
            assertThat(localAlbumIdentity(text, text, folder, keys)).isEqualTo(localAlbumIdentity(text, text, folder))
        }
    }

    private object Reference {
        private val NonWord = Regex("""[^\p{L}\p{N}]+""")
        private val Spaces = Regex("""\s+""")
        private val LeadingPunctuation = Regex("""^[^\p{L}\p{N}]+""")
        private val LeadingArticle = Regex("""^(the|a|an)\s+""")
        private val VideoIdShape = Regex("""[A-Za-z0-9_-]{11}""")
        private val StreamId = Regex("""stream-\d+""", RegexOption.IGNORE_CASE)
        private val CopyId = Regex("""copy_[0-9a-fA-F][0-9a-fA-F-]*""", RegexOption.IGNORE_CASE)

        fun nameKey(name: String): String {
            val folded = name.foldForSearch()
            val words =
                folded
                    .replace("&", " and ")
                    .replace(NonWord, " ")
                    .trim()
                    .replace(Spaces, " ")
            return words.ifEmpty { folded.trim() }
        }

        fun sortKey(value: String): String {
            val folded = value.foldForSearch().trim()
            val withoutPunctuation = folded.replace(LeadingPunctuation, "").ifEmpty { folded }
            return withoutPunctuation.replace(LeadingArticle, "").trim().ifEmpty { withoutPunctuation }
        }

        fun isRawIdentifier(value: String): Boolean {
            val text = value.trim()
            if (text.matches(StreamId) || text.matches(CopyId)) return true
            if (!text.matches(VideoIdShape)) return false
            if (text.any(Char::isDigit)) return true
            val innerCapitals = text.drop(1).count(Char::isUpperCase)
            return innerCapitals >= 2 && text.count(Char::isLowerCase) >= 2
        }
    }

    private companion object {
        val PIECES =
            listOf(
                "The ",
                "the",
                "A ",
                "a",
                "an ",
                "An",
                " ",
                "  ",
                "\t",
                " ",
                "&",
                " & ",
                "-",
                "_",
                ".",
                ",",
                "'",
                "#",
                "!",
                "(",
                ")",
                "[",
                "]",
                "/",
                "Beyoncé",
                "Mötley Crüe",
                "Sigur Rós",
                "ΑΒΓ",
                "東京",
                "İ",
                "ı",
                "ß",
                "Æ",
                "ﬁ",
                "Ⅻ",
                "x́",
                "١٢",
                "½",
                "Max",
                "MAX",
                "2Pac",
                "AC/DC",
                "a-ha",
                "stream-",
                "12",
                "copy_",
                "ab",
                "dQw4w9WgXcQ",
                " - Topic",
                "feat.",
                "Ölü",
                "Đ",
                "ǅ",
                "K",
                "​",
                "",
                "😀",
            )
    }
}
