package io.github.aedev.flow.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.Locale

class FormatterCacheTest {
    @Test
    fun `each locale and style is built once`() {
        var built = 0
        val cache =
            FormatterCache<Int>(16) { _, _ ->
                built += 1
                built
            }

        assertSame(cache.get(Locale.US), cache.get(Locale.US))
        assertEquals(1, built)

        cache.get(Locale.US, style = 1)
        assertEquals(2, built)

        cache.get(Locale.GERMANY)
        assertEquals(3, built)

        cache.get(Locale.US, style = 1)
        assertEquals(3, built)
    }

    @Test
    fun `equal locales share one entry`() {
        var built = 0
        val cache =
            FormatterCache<Int>(16) { _, _ ->
                built += 1
                built
            }

        cache.get(Locale.forLanguageTag("en-US"))
        cache.get(Locale.forLanguageTag("en-US"))

        assertEquals(1, built)
    }

    @Test
    fun `more styles than it holds rebuild the oldest`() {
        var built = 0
        val cache =
            FormatterCache<Int>(2) { _, _ ->
                built += 1
                built
            }

        cache.get(Locale.US, style = 0)
        cache.get(Locale.US, style = 1)
        cache.get(Locale.US, style = 2)
        assertEquals(3, built)

        cache.get(Locale.US, style = 0)
        assertEquals(4, built)

        cache.get(Locale.US, style = 2)
        assertEquals(4, built)
    }
}
