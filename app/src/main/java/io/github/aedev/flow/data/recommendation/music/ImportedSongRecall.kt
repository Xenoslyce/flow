package io.github.aedev.flow.data.recommendation.music

import android.util.Log
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongMemory
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongView
import io.github.aedev.flow.data.scrobble.ScrobbleRules
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln
import kotlin.math.pow

/**
 * Fork (Milestone 2, A0): imported plays that never got a YouTube id, kept by artist and title, so a song
 * from any source (YouTube, a local file's tags, SoundCloud, Bandcamp) finds its Last.fm history again
 * when it is ranked. Read-only: nothing is linked into the brain, so a wrong match costs one ranking and
 * never sticks.
 */
internal class ImportedSongIndex private constructor(
    private val songs: LongArray,
    private val stamps: Array<LongArray>,
    private val edges: LongArray,
    private val weights: FloatArray,
) {
    val size: Int get() = songs.size

    /** ACT-R activation of the song's newest imported plays, scored like [MusicBrainRanker.baseLevelActivation]. */
    fun activation(
        key: String,
        nowMs: Long,
    ): Double {
        if (key.isEmpty() || songs.isEmpty()) return 0.0
        val at = songs.binarySearch(HistoryKeys.hash(key))
        if (at < 0) return 0.0
        var sum = 0.0
        for (ts in stamps[at]) {
            val dtHours = ((nowMs - ts) / MS_PER_HOUR).coerceAtLeast(MusicBrainParams.ACT_DT_FLOOR_HOURS)
            sum += dtHours.pow(-MusicBrainParams.ACT_DECAY)
        }
        return if (sum <= 0.0) 0.0 else maxOf(ln(sum), 0.0)
    }

    /** How often [to] came right after [from] in the imported history, squashed like a live transition. */
    fun transition(
        from: String,
        to: String,
    ): Double {
        if (from.isEmpty() || to.isEmpty() || from == to || edges.isEmpty()) return 0.0
        val at = edges.binarySearch(pairHash(from, to))
        return if (at < 0) 0.0 else MusicBrainRanker.squash(weights[at].toDouble())
    }

    /** Takes plays oldest first; a play within a session of the one before it counts as a transition. */
    class Builder {
        private val rings = HashMap<Long, LongArray>()
        private val counts = HashMap<Long, Int>()
        private val pairs = HashMap<Long, Float>()
        private var lastKey = ""
        private var lastAt = 0L

        fun add(
            artist: String,
            title: String,
            atMs: Long,
        ) {
            if (artist.isBlank() || title.isBlank()) return
            val key = HistoryKeys.trackKey(artist, title)
            val song = HistoryKeys.hash(key)
            val n = counts[song] ?: 0
            rings.getOrPut(song) { LongArray(MusicBrainParams.TRACK_RING) }[n % MusicBrainParams.TRACK_RING] = atMs
            counts[song] = n + 1
            if (key != lastKey && lastKey.isNotEmpty() && atMs - lastAt in 1..MusicBrainParams.SESSION_GAP_MS) {
                val pair = pairHash(lastKey, key)
                pairs[pair] = (pairs[pair] ?: 0f) + 1f
            }
            lastKey = key
            lastAt = atMs
        }

        fun build(): ImportedSongIndex {
            val songs = rings.keys.toLongArray().apply { sort() }
            val stamps =
                Array(songs.size) { i ->
                    val ring = rings.getValue(songs[i])
                    ring.copyOf(minOf(counts.getValue(songs[i]), ring.size))
                }
            val edges = pairs.keys.toLongArray().apply { sort() }
            return ImportedSongIndex(songs, stamps, edges, FloatArray(edges.size) { pairs.getValue(edges[it]) })
        }
    }

    companion object {
        val EMPTY = ImportedSongIndex(LongArray(0), emptyArray(), LongArray(0), FloatArray(0))
        private const val MS_PER_HOUR = 3_600_000.0

        private fun pairHash(
            from: String,
            to: String,
        ): Long = HistoryKeys.hash(from + '\u0002' + to)
    }
}

/**
 * What a ranking can recall from imported history: the index, the song that just played by artist and title, and, when it
 * won its replay, the next-song model's read of this session (Milestone 2, A9).
 */
internal class ImportedRecall(
    val index: ImportedSongIndex,
    val anchorKey: String,
    private val next: NextSongView = NextSongView.NONE,
) {
    /** The stronger of "came right after the song that just played" and the model's guess, so the same habit never counts twice. */
    fun transition(songKey: String): Double = maxOf(index.transition(anchorKey, songKey), next.score(songKey))

    companion object {
        val NONE = ImportedRecall(ImportedSongIndex.EMPTY, "")
    }
}

/** Builds the [ImportedSongIndex] from the import ledger, off the main thread, and again after each import. */
@Singleton
class ImportedSongRecall
    @Inject
    constructor(
        private val ledger: ImportedListenDao,
        @ApplicationScope private val scope: CoroutineScope,
        private val nextSongs: NextSongMemory,
    ) {
        @Volatile private var index: ImportedSongIndex? = null
        private val started = AtomicBoolean(false)
        private val building = Mutex()

        /** The ranking's view; the first call starts the build and ranks without it until it lands. */
        internal fun recall(
            brain: MusicBrain,
            anchorId: String?,
        ): ImportedRecall {
            val current = index
            if (current == null) {
                if (started.compareAndSet(false, true)) rebuild()
                return ImportedRecall.NONE
            }
            val anchor = anchorId?.let { brain.trackMeta[it] ?: brain.historyMeta[it] }
            val anchorKey = anchor?.let { HistoryKeys.trackKey(it.artist, it.title) }.orEmpty()
            return ImportedRecall(current, anchorKey, nextSongs.view(anchorKey, System.currentTimeMillis()))
        }

        /** Reads the ledger again; called after an import adds plays. */
        fun rebuild() {
            if (started.get()) nextSongs.refresh()
            started.set(true)
            scope.launch(Dispatchers.IO) {
                building.withLock {
                    try {
                        index = load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Imported song memory not built", e)
                    }
                }
            }
        }

        private suspend fun load(): ImportedSongIndex {
            val builder = ImportedSongIndex.Builder()
            var offset = 0
            while (true) {
                val rows = ledger.textOnlyListens(PAGE, offset)
                rows.forEach { builder.add(it.artist, it.title, it.atMs) }
                if (rows.size < PAGE) break
                offset += PAGE
            }
            return builder.build()
        }

        private companion object {
            const val TAG = "ImportedSongRecall"
            const val PAGE = 20_000
        }
    }

/** The song's artist and title as Flow scrobbles them, so it meets its own Last.fm plays again. */
internal fun MusicTrack.songKey(): String = ScrobbleRules.artistAndTitle(this)?.let { HistoryKeys.trackKey(it.first, it.second) }.orEmpty()

/** One candidate as the ranker reads it. */
internal fun MusicTrack.rankInput(onMissingGenre: () -> Unit): MusicRankInput {
    val genre = MusicBrainRanker.rankGenre(genre)
    if (genre == null) onMissingGenre()
    return MusicRankInput(
        trackId = videoId,
        artistKey = primaryArtistKey(),
        genre = genre,
        albumKey = musicAlbumKey(albumId, album).takeIf { it.isNotEmpty() },
        year = year ?: 0,
        views = views,
        songKey = songKey(),
    )
}
