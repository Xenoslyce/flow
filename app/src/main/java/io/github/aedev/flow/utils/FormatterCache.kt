package io.github.aedev.flow.utils

import java.util.Locale

/**
 * One value per locale and style, built on first use and again only when one of them differs.
 *
 * The values it holds, formatters among them, are immutable, but the map is not concurrent, so
 * access is serialised. A bounded least-recently-used set keeps a run that walks many styles and
 * languages from growing it without limit.
 */
internal class FormatterCache<T : Any>(
    private val capacity: Int,
    private val create: (Locale, Int) -> T,
) {
    private class Key(
        val locale: Locale,
        val style: Int,
    ) {
        override fun equals(other: Any?): Boolean = other is Key && other.locale == locale && other.style == style

        override fun hashCode(): Int = 31 * locale.hashCode() + style
    }

    private val entries =
        object : LinkedHashMap<Key, T>(capacity, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, T>?): Boolean = size > capacity
        }

    @Synchronized
    fun get(
        locale: Locale,
        style: Int = 0,
    ): T = entries.getOrPut(Key(locale, style)) { create(locale, style) }
}
