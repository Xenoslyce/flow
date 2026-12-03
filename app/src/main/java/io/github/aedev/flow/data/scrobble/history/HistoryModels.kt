package io.github.aedev.flow.data.scrobble.history

enum class HistorySource {
    LASTFM,
    YOUTUBE_MUSIC,
}

data class ImportedListen(
    val artist: String,
    val title: String,
    val atMs: Long,
    val source: HistorySource,
    val videoId: String? = null,
    val artistId: String? = null,
)

/** [atMs] is 0 when the export gives no date. */
data class ImportedLike(
    val artist: String,
    val title: String,
    val atMs: Long,
    val source: HistorySource,
    val videoId: String? = null,
    val artistId: String? = null,
)

class HistoryBatch {
    val listens = ArrayList<ImportedListen>()
    val likes = ArrayList<ImportedLike>()

    /** Picked files that held nothing this import understands. */
    var unreadable = 0

    private val pool = HashMap<String, String>()

    // A long history repeats the same names thousands of times; one copy of each saves most of the memory.
    internal fun intern(value: String): String = pool.getOrPut(value) { value }

    internal fun clearPool() = pool.clear()
}
