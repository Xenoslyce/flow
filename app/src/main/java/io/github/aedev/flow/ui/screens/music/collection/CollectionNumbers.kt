package io.github.aedev.flow.ui.screens.music.collection

/**
 * Each row's number in a collection: its place in the whole ordered list, counted from 1. A search
 * narrows the rows, not the numbers, so a match keeps the number it has in the full list. Keys are
 * the collection's stable row keys, which are unique; if one repeated, its first place would win.
 */
internal class CollectionNumbers private constructor(
    private val positions: Map<String, Int>,
    /** The largest number any row shows, so the number column is sized once for every row. */
    val largest: Int,
) {
    fun of(key: String): Int? = positions[key]

    companion object {
        val Empty = CollectionNumbers(emptyMap(), 0)

        fun of(orderedKeys: List<String>): CollectionNumbers {
            val positions = HashMap<String, Int>(orderedKeys.size)
            orderedKeys.forEachIndexed { index, key -> positions.putIfAbsent(key, index + 1) }
            return CollectionNumbers(positions, orderedKeys.size)
        }
    }
}
