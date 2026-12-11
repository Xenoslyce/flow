package io.github.aedev.flow.data.music.identity

/**
 * Per-song counts where one song's plays may sit under several ids: a YouTube Music song, a
 * SoundCloud or Bandcamp track and a file on the device are one row when their song keys
 * ([SongIdentity.titleKey], stored when the play was recorded) match and their credits share an
 * artist. A row keeps the id [preferred] picks (YouTube, so it opens and shows artwork), then the
 * most played. Ids with no stored key stay as they are.
 *
 * Keys are computed once per play, so a fold is hashing and a few credit checks, never title parsing.
 */
object SongPlays {
    fun fold(
        counts: Map<String, Int>,
        songKey: (String) -> String?,
        artist: (String) -> String?,
        preferred: (String) -> Boolean = { true },
    ): Map<String, Int> {
        if (counts.size < 2) return counts
        val byKey = HashMap<String, MutableList<String>>()
        for (id in counts.keys) {
            val key = songKey(id)?.takeIf(String::isNotEmpty) ?: continue
            if (artist(id).isNullOrBlank()) continue
            byKey.getOrPut(key) { ArrayList(1) }.add(id)
        }
        if (byKey.values.none { it.size > 1 }) return counts
        val folded = LinkedHashMap<String, Int>(counts)
        val credits = HashMap<String, Set<String>>()

        fun creditsOf(id: String) = credits.getOrPut(artist(id).orEmpty(), { SongIdentity.credits(artist(id).orEmpty()) })
        for (ids in byKey.values) {
            if (ids.size < 2) continue
            val songs = ArrayList<MutableList<String>>()
            for (id in ids) {
                val credit = creditsOf(id)
                val song = songs.firstOrNull { song -> song.any { other -> creditsOf(other).any(credit::contains) } }
                if (song != null) song.add(id) else songs.add(mutableListOf(id))
            }
            for (song in songs) {
                if (song.size < 2) continue
                val keep = song.maxWith(compareBy<String> { preferred(it) }.thenBy { counts[it] ?: 0 })
                val total = song.sumOf { counts[it] ?: 0 }
                song.forEach(folded::remove)
                folded[keep] = total
            }
        }
        return folded
    }
}
