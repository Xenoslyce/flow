package io.github.aedev.flow.data.recommendation.meaning

import java.text.Normalizer

/**
 * Fork (Milestone 2): the meaning model's tokenizer, as Hugging Face's BERT tokenizer does it for this model:
 * clean the text, space out CJK characters, drop accents, lowercase, split on spaces and punctuation, then cut each
 * word into the longest pieces the vocabulary knows ("##" marks a piece inside a word). A word it can't cut is
 * unknown and left out, as Model2Vec leaves it out.
 */
internal class MeaningTokenizer(
    private val vocab: Map<String, Int>,
) {
    /** The vocabulary ids of [text], unknown words left out. */
    fun ids(text: String): IntArray {
        val out = ArrayList<Int>()
        for (word in words(normalize(text))) pieces(word, out)
        return out.toIntArray()
    }

    private fun pieces(
        word: String,
        out: MutableList<Int>,
    ) {
        val points = word.codePoints().toArray()
        if (points.size > MAX_WORD_CHARS) return
        val found = ArrayList<Int>()
        var start = 0
        while (start < points.size) {
            var end = points.size
            var id: Int? = null
            while (start < end) {
                val piece = String(points, start, end - start)
                id = vocab[if (start > 0) "##$piece" else piece]
                if (id != null) break
                end--
            }
            if (id == null) return
            found += id
            start = end
        }
        out += found
    }

    companion object {
        private const val MAX_WORD_CHARS = 100

        /** BertNormalizer with clean_text, handle_chinese_chars, strip_accents (following lowercase) and lowercase. */
        fun normalize(text: String): String {
            val cleaned = StringBuilder(text.length)
            text.codePoints().forEach { cp ->
                when {
                    cp == 0 || cp == 0xFFFD || isOther(cp) -> Unit
                    isWhitespace(cp) -> cleaned.append(' ')
                    isCjk(cp) -> cleaned.append(' ').appendCodePoint(cp).append(' ')
                    else -> cleaned.appendCodePoint(cp)
                }
            }
            val decomposed = Normalizer.normalize(cleaned, Normalizer.Form.NFD)
            val out = StringBuilder(decomposed.length)
            decomposed.codePoints().forEach { cp ->
                if (Character.getType(cp) != Character.NON_SPACING_MARK.toInt()) out.appendCodePoint(Character.toLowerCase(cp))
            }
            return out.toString()
        }

        /** BertPreTokenizer: words split on whitespace, each punctuation mark a word of its own. */
        fun words(text: String): List<String> {
            val words = ArrayList<String>()
            val current = StringBuilder()
            text.codePoints().forEach { cp ->
                when {
                    isWhitespace(cp) -> {
                        if (current.isNotEmpty()) words += current.toString()
                        current.setLength(0)
                    }

                    isPunctuation(cp) -> {
                        if (current.isNotEmpty()) words += current.toString()
                        current.setLength(0)
                        words += String(Character.toChars(cp))
                    }

                    else -> {
                        current.appendCodePoint(cp)
                    }
                }
            }
            if (current.isNotEmpty()) words += current.toString()
            return words
        }

        private fun isWhitespace(cp: Int) =
            cp == ' '.code || cp == '\t'.code || cp == '\n'.code || cp == '\r'.code ||
                Character.getType(cp) == Character.SPACE_SEPARATOR.toInt()

        private fun isOther(cp: Int): Boolean {
            if (cp == '\t'.code || cp == '\n'.code || cp == '\r'.code) return false
            return when (Character.getType(cp)) {
                Character.CONTROL.toInt(), Character.FORMAT.toInt(), Character.SURROGATE.toInt(),
                Character.PRIVATE_USE.toInt(), Character.UNASSIGNED.toInt(),
                -> true

                else -> false
            }
        }

        private fun isPunctuation(cp: Int): Boolean {
            if (cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126) return true
            return when (Character.getType(cp)) {
                Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(),
                Character.FINAL_QUOTE_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
                Character.OTHER_PUNCTUATION.toInt(), Character.START_PUNCTUATION.toInt(),
                -> true

                else -> false
            }
        }

        private fun isCjk(cp: Int) =
            cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF || cp in 0x20000..0x2A6DF || cp in 0x2A700..0x2B73F ||
                cp in 0x2B740..0x2B81F || cp in 0x2B820..0x2CEAF || cp in 0xF900..0xFAFF || cp in 0x2F800..0x2FA1F
    }
}
