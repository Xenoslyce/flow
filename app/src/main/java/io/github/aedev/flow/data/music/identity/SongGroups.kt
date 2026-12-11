package io.github.aedev.flow.data.music.identity

/** Rows about songs, such as song recognitions, gathered so each song is one group. */
object SongGroups {
    /**
     * [rows] split into songs, in the order each song first appears: two rows are one song when
     * they share an id from [ids] (a Shazam track id, an ISRC) or are one [SongIdentity] song.
     * Every group keeps its rows' order.
     */
    fun <T> of(
        rows: List<T>,
        title: (T) -> String,
        artist: (T) -> String,
        ids: (T) -> List<String?> = { emptyList() },
    ): List<List<T>> {
        val groups = ArrayList<MutableList<T>>()
        val byId = HashMap<String, Int>()
        val byTitle = HashMap<String, MutableList<Pair<Set<String>, Int>>>()
        for (row in rows) {
            val rowIds = ids(row).mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
            val key = SongIdentity.titleKey(title(row), artist(row))
            val credits = SongIdentity.credits(artist(row))
            val sameTitle = byTitle.getOrPut(key) { ArrayList(1) }
            val index =
                rowIds.firstNotNullOfOrNull(byId::get)
                    ?: sameTitle.firstOrNull { (other, _) -> credits.any(other::contains) }?.second
                    ?: groups.size.also { groups.add(ArrayList(1)) }
            groups[index].add(row)
            rowIds.forEach { byId.putIfAbsent(it, index) }
            if (credits.isNotEmpty() && sameTitle.none { it.second == index && it.first == credits }) sameTitle.add(credits to index)
        }
        return groups
    }
}
