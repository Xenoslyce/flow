package io.github.aedev.flow.data.scrobble.history

import io.github.aedev.flow.data.recommendation.music.ImportedPlay
import io.github.aedev.flow.data.recommendation.music.ImportedTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import io.github.aedev.flow.data.recommendation.music.MusicTrackHistory
import io.github.aedev.flow.data.recommendation.music.OwnTrackPlays
import io.github.aedev.flow.data.recommendation.music.isIdKeyedArtist
import io.github.aedev.flow.data.recommendation.music.musicArtistKey

/** A YouTube Music song that a search found for an imported one. */
internal class FoundSong(
    val videoId: String,
    val title: String,
    val artistId: String?,
    val artistName: String,
    val thumbnail: String,
)

/** An imported song worth finding on YouTube Music, with its latest play times, oldest first. */
internal class SongCandidate(
    val artist: String,
    val title: String,
    val plays: Int,
    val stamps: List<Long>,
    val history: MusicTrackHistory? = null,
)

/** Turns deduplicated history into what [io.github.aedev.flow.data.recommendation.music.MusicBrainImport] takes. */
internal object HistoryLearning {
    const val TOP_SONGS = 100
    const val LOVED_SONGS = 150
    const val TOP_ARTISTS = 40

    fun engineArtistKey(
        artist: String,
        artistId: String?,
    ): String = musicArtistKey(artistId, HistoryKeys.displayArtist(artist))

    fun plays(history: DedupedHistory): List<ImportedPlay> = playsOf(history.listens)

    fun playsOf(listens: List<ImportedListen>): List<ImportedPlay> =
        listens.map { listen ->
            ImportedPlay(
                artistKey = engineArtistKey(listen.artist, listen.artistId),
                artistDisplay = HistoryKeys.displayArtist(listen.artist),
                atMs = listen.atMs,
                percent = MusicBrainParams.BACKFILL_UNKNOWN_PROGRESS,
                trackId = listen.videoId.orEmpty(),
                title = if (listen.videoId != null) listen.title else "",
            )
        }

    fun ownPlays(
        own: List<OwnTrackPlays>,
        cache: HistoryKeyCache,
    ): OwnPlays {
        val byKey = HashMap<String, LongArray>()
        for (track in own) {
            if (track.title.isBlank() || track.artist.isBlank()) continue
            val key = cache.trackKey(track.artist, track.title)
            byKey[key] = byKey[key]?.plus(track.stamps) ?: track.stamps
        }
        return OwnPlays(own.associate { it.trackId to it.stamps }, byKey)
    }

    /** The most played songs that don't know their video yet, then loved songs that aren't among them. */
    fun songCandidates(
        history: DedupedHistory,
        likes: List<ImportedLike>,
        cache: HistoryKeyCache,
    ): List<SongCandidate> {
        val tallies = LinkedHashMap<String, Tally>()
        history.listens.forEachIndexed { index, listen ->
            if (listen.videoId != null) return@forEachIndexed
            tallies.getOrPut(history.keys[index]) { Tally(listen.artist, listen.title) }.add(listen.atMs)
        }
        val top = tallies.entries.sortedByDescending { it.value.plays }.take(TOP_SONGS)
        val chosen = top.mapTo(LinkedHashSet()) { it.key }
        val loved =
            likes
                .asSequence()
                .filter { it.videoId == null }
                .sortedByDescending { it.atMs }
                .map { cache.trackKey(it.artist, it.title) to it }
                .filter { (key, _) -> chosen.add(key) }
                .take(LOVED_SONGS)
                .map { (key, like) -> tallies[key] ?: Tally(like.artist, like.title) }
                .toList()
        return (top.map { it.value } + loved).map {
            SongCandidate(it.artist, it.title, it.plays, it.stamps.toList(), it.history())
        }
    }

    /** Takeout plays that already name their YouTube video id, with full summaries and latest times. */
    fun knownTracks(history: DedupedHistory): List<ImportedTrack> {
        val tallies = LinkedHashMap<String, Tally>()
        history.listens.forEach { listen ->
            val videoId = listen.videoId ?: return@forEach
            if (videoId.isBlank()) return@forEach
            tallies.getOrPut(videoId) { Tally(listen.artist, listen.title, listen.artistId) }.add(listen.atMs)
        }
        return tallies.map { (videoId, tally) ->
            ImportedTrack(
                trackId = videoId,
                title = tally.title,
                artistKey = engineArtistKey(tally.artist, tally.artistId),
                artistDisplay = HistoryKeys.displayArtist(tally.artist),
                thumbnail = "",
                stamps = tally.stamps.toList(),
                history = tally.history(),
            )
        }
    }

    /** What the searches found, as songs with their play times; a song found under another title is left out. */
    fun tracks(
        candidates: List<SongCandidate>,
        found: List<FoundSong?>,
    ): List<ImportedTrack> =
        candidates.zip(found).mapNotNull { (candidate, song) ->
            if (song == null || !sameSong(candidate, song)) return@mapNotNull null
            ImportedTrack(
                trackId = song.videoId,
                title = song.title,
                artistKey = musicArtistKey(song.artistId, song.artistName),
                artistDisplay = song.artistName,
                thumbnail = song.thumbnail,
                stamps = candidate.stamps,
                history = candidate.history,
            )
        }

    fun sameSong(
        candidate: SongCandidate,
        song: FoundSong,
    ): Boolean = HistoryKeys.titleKey(song.title, song.artistName) == HistoryKeys.titleKey(candidate.title, candidate.artist)

    /** Artists still keyed by name, most played first, for an exact-name search. */
    fun artistCandidates(brain: MusicBrain): List<String> =
        brain.artistAffinity.entries
            .filter { !isIdKeyedArtist(it.key) && it.value.display.isNotBlank() }
            .sortedByDescending { it.value.plays }
            .take(TOP_ARTISTS)
            .map { it.value.display }

    private class Tally(
        val artist: String,
        val title: String,
        val artistId: String? = null,
    ) {
        var plays = 0
        private var firstPlayedMs = Long.MAX_VALUE
        private var lastPlayedMs = 0L
        private var burstPlays = 0
        private var burstStartMs = 0L
        val stamps = ArrayDeque<Long>(MusicBrainParams.TRACK_RING)
        private val burstWindow = ArrayDeque<Long>()

        fun add(atMs: Long) {
            plays++
            if (atMs < firstPlayedMs) firstPlayedMs = atMs
            if (atMs > lastPlayedMs) lastPlayedMs = atMs
            stamps.addLast(atMs)
            if (stamps.size > MusicBrainParams.TRACK_RING) stamps.removeFirst()
            burstWindow.addLast(atMs)
            while (burstWindow.isNotEmpty() && atMs - burstWindow.first() > MusicBrainParams.HISTORY_BURST_WINDOW_MS) {
                burstWindow.removeFirst()
            }
            if (burstWindow.size > burstPlays) {
                burstPlays = burstWindow.size
                burstStartMs = burstWindow.first()
            }
        }

        fun history(): MusicTrackHistory? =
            if (plays <= 0) {
                null
            } else {
                MusicTrackHistory(
                    plays = plays,
                    firstPlayedMs = firstPlayedMs.takeIf { it != Long.MAX_VALUE } ?: 0L,
                    lastPlayedMs = lastPlayedMs,
                    burstPlays = burstPlays,
                    burstStartMs = burstStartMs,
                )
            }
    }
}
