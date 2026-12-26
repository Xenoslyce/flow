package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NativeAttributeQuotesTest {
    private val alt = Regex("""\balt\s*=\s*$QUOTED_ATTRIBUTE_VALUE""", RegexOption.IGNORE_CASE)

    private fun altOf(html: String): String? = alt.find(html)?.groupValues?.get(1)

    @Test
    fun `an apostrophe inside a double quoted value stays in`() {
        assertThat(altOf("""<img alt="Don't Look Up" src="x.jpg">""")).isEqualTo("Don't Look Up")
    }

    @Test
    fun `a value that starts with an apostrophe still matches`() {
        assertThat(altOf("""<img alt="'Til Death">""")).isEqualTo("'Til Death")
    }

    @Test
    fun `a single quoted value keeps its double quotes`() {
        assertThat(altOf("""<img alt='He said "hi"'>""")).isEqualTo("He said \"hi\"")
    }
}
