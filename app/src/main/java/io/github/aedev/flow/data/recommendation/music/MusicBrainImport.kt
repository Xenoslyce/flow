package io.github.aedev.flow.data.recommendation.music

import kotlin.math.pow

/** One play from another app's history, keyed the way the engine keys artists. */
internal class ImportedPlay(
    val artistKey: String,
    val artistDisplay: String,
    val atMs: Long,
    val percent: Double,
    val trackId: String = "",
    val title: String = "",
    val thumbnail: String = "",
)

/** A song's latest counted plays as the engine keeps them. */
internal class OwnTrackPlays(
    val trackId: String,
    val title: String,
    val artist: String,
    val stamps: LongArray,
)

/** A song from imported history that YouTube Music knows, with its latest play times, oldest first. */
internal class ImportedTrack(
    val trackId: String,
    val title: String,
    val artistKey: String,
    val artistDisplay: String,
    val thumbnail: String,
    val stamps: List<Long>,
)

/** What one import changed in the engine. */
internal data class MusicImportMerge(
    val newArtists: Int,
    val plays: Int,
    val tracks: Int,
)

/**
 * Fork: teaches the engine listening history from other apps without bending what it knows about now.
 *
 * Old plays can't go through [MusicBrainLearn.applyMusicSignal] on the live brain: each would move an
 * artist's last play back in time and count as rotation today. So the history is replayed, oldest first
 * with its own times, into a separate brain ([replay]), which leaves rotation decayed to what those plays
 * are worth now and co-listening edges from real sessions. [mergeInto] then folds that brain into the
 * live one: plays add up, and an imported score only counts at its age's weight, so years-old favourites
 * stay below what is played today. Pure; the engine calls [mergeInto] under its mutex.
 */
internal object MusicBrainImport {
    private const val DAY_MS = 86_400_000L

    /** Plays from the last three months count in full. */
    private const val FULL_WEIGHT_DAYS = 90.0

    /** Past that, the weight above the floor halves each year. */
    private const val WEIGHT_HALF_LIFE_DAYS = 365.0
    private const val WEIGHT_FLOOR = 0.5

    /** A brain holding only [plays], replayed in the order given (oldest first), with rotation decayed to [nowMs]. */
    fun replay(
        plays: Iterable<ImportedPlay>,
        nowMs: Long,
    ): MusicBrain {
        val brain = MusicBrain()
        var lastCounted: Pair<String, Long>? = null
        for (play in plays) {
            if (play.artistKey.isEmpty()) continue
            val crossed = MusicBrainLearn.newlyCrossed(0.0, play.percent.coerceIn(0.0, 1.0))
            if (crossed.isEmpty()) continue
            val coArtist =
                lastCounted
                    ?.takeIf { play.atMs - it.second < MusicBrainParams.SESSION_GAP_MS && it.first != play.artistKey }
                    ?.first
            val signal =
                MusicSignal(
                    trackId = play.trackId,
                    artistKey = play.artistKey,
                    artistDisplay = play.artistDisplay,
                    percentPlayed = play.percent,
                    title = play.title,
                    thumbnail = play.thumbnail,
                )
            if (MusicBrainLearn.applyMusicSignal(brain, signal, crossed, play.atMs, coArtist)) lastCounted = play.artistKey to play.atMs
        }
        MusicBrainLearn.decayRotationIfDue(brain, nowMs)
        return brain
    }

    /** Adds songs with their play times, keeping each one's latest [MusicBrainParams.TRACK_RING]. */
    fun addTracks(
        brain: MusicBrain,
        tracks: List<ImportedTrack>,
    ) {
        for (track in tracks) {
            if (track.trackId.isEmpty() || track.stamps.isEmpty()) continue
            val ring = brain.trackPlays.getOrPut(track.trackId) { ArrayList(MusicBrainParams.TRACK_RING) }
            val merged = (ring + track.stamps).distinct().sorted().takeLast(MusicBrainParams.TRACK_RING)
            ring.clear()
            ring.addAll(merged)
            if (track.title.isNotBlank()) {
                brain.trackMeta[track.trackId] =
                    MusicTrackMeta(
                        title = track.title,
                        artist = track.artistDisplay.ifBlank { track.artistKey },
                        artistKey = track.artistKey,
                        thumbnail = track.thumbnail,
                    )
            }
        }
    }

    /** A loved song's artist starts where a liked song would put them, as the engine does for a like. */
    fun markLiked(
        brain: MusicBrain,
        artistKey: String,
        display: String,
    ) {
        if (artistKey.isEmpty()) return
        val affinity = brain.artistAffinity.getOrPut(artistKey) { MusicAffinity() }
        affinity.liked = true
        affinity.score = maxOf(affinity.score, MusicBrainParams.LIKE_SCORE_FLOOR)
        if (affinity.display.isBlank() && display.isNotBlank()) affinity.display = display
        brain.seenArtists.add(artistKey)
    }

    /**
     * Moves everything learned under [from] to [to], for an artist that turned out to have a YouTube Music
     * id, or two keys found to be one artist.
     */
    fun rekeyArtist(
        brain: MusicBrain,
        from: String,
        to: String,
        display: String,
    ) {
        if (from.isEmpty() || to.isEmpty() || from == to) return
        brain.artistAffinity.remove(from)?.let { old ->
            val target = brain.artistAffinity.getOrPut(to) { MusicAffinity() }
            target.plays += old.plays
            target.score = maxOf(target.score, old.score)
            target.lastPlayed = maxOf(target.lastPlayed, old.lastPlayed)
            target.liked = target.liked || old.liked
            if (target.display.isBlank()) target.display = display.ifBlank { old.display }
        }
        brain.recentRotation.remove(from)?.let { old -> brain.recentRotation[to] = maxOf(brain.recentRotation[to] ?: 0.0, old) }
        if (brain.seenArtists.remove(from)) brain.seenArtists.add(to)
        if (brain.blockedArtists.remove(from)) brain.blockedArtists.add(to)
        brain.dislikedArtists.remove(from)?.let { ts -> brain.dislikedArtists[to] = maxOf(brain.dislikedArtists[to] ?: 0L, ts) }
        brain.trackMeta.entries.forEach { entry ->
            if (entry.value.artistKey == from) entry.setValue(entry.value.copy(artistKey = to))
        }
        val edges = brain.artistCooc.entries.mapNotNull { (key, weight) -> otherSide(key, from)?.let { it to weight } }
        for ((other, weight) in edges) {
            brain.artistCooc.remove(musicPairKey(from, other))
            if (other == to) continue
            val key = musicPairKey(to, other)
            brain.artistCooc[key] = (brain.artistCooc[key] ?: 0.0) + weight
        }
    }

    /** The other artist of a co-listening edge that has [artist] on one side; null when it doesn't. */
    private fun otherSide(
        pairKey: String,
        artist: String,
    ): String? {
        if (pairKey.startsWith("$artist|")) {
            val other = pairKey.substring(artist.length + 1)
            if (musicPairKey(artist, other) == pairKey) return other
        }
        if (pairKey.endsWith("|$artist")) {
            val other = pairKey.substring(0, pairKey.length - artist.length - 1)
            if (musicPairKey(artist, other) == pairKey) return other
        }
        return null
    }

    /** How much an imported score counts after [ageMs] without a play. */
    fun ageWeight(ageMs: Long): Double {
        val days = ageMs.coerceAtLeast(0L).toDouble() / DAY_MS
        if (days <= FULL_WEIGHT_DAYS) return 1.0
        return WEIGHT_FLOOR + (1.0 - WEIGHT_FLOOR) * 0.5.pow((days - FULL_WEIGHT_DAYS) / WEIGHT_HALF_LIFE_DAYS)
    }

    /**
     * Folds [imported] into [live]. Live plays win where the two disagree on what is recent; a blocked or
     * cooling-down artist only gains plays, never score or a like; the live discovery appetite stays, since
     * an import is not new listening.
     */
    fun mergeInto(
        live: MusicBrain,
        imported: MusicBrain,
        nowMs: Long,
    ): MusicImportMerge {
        foldMatchingKeys(live, imported)

        var newArtists = 0
        for ((key, from) in imported.artistAffinity) {
            val scaled = from.score * ageWeight(nowMs - from.lastPlayed)
            val held = key in live.blockedArtists || key in live.dislikedArtists
            val target = live.artistAffinity[key]
            if (target == null) {
                newArtists++
                live.artistAffinity[key] =
                    MusicAffinity(
                        plays = from.plays,
                        score =
                            if (held) {
                                0.0
                            } else if (from.liked) {
                                maxOf(scaled, MusicBrainParams.LIKE_SCORE_FLOOR)
                            } else {
                                scaled
                            },
                        lastPlayed = from.lastPlayed,
                        liked = from.liked && !held,
                        display = from.display,
                    )
                continue
            }
            target.plays += from.plays
            target.lastPlayed = maxOf(target.lastPlayed, from.lastPlayed)
            if (target.display.isBlank()) target.display = from.display
            if (held) continue
            target.score = maxOf(target.score, scaled)
            if (from.liked) {
                target.liked = true
                target.score = maxOf(target.score, MusicBrainParams.LIKE_SCORE_FLOOR)
            }
        }

        val newTracks =
            imported.trackPlays.keys
                .filterNot { it in live.trackPlays }
                .toSet()
        for ((trackId, stamps) in imported.trackPlays) {
            val ring = live.trackPlays.getOrPut(trackId) { ArrayList(MusicBrainParams.TRACK_RING) }
            val merged = (ring + stamps).distinct().sorted().takeLast(MusicBrainParams.TRACK_RING)
            ring.clear()
            ring.addAll(merged)
        }
        imported.trackMeta.forEach { (trackId, meta) -> live.trackMeta.putIfAbsent(trackId, meta) }
        imported.recentRotation.forEach { (key, value) -> live.recentRotation[key] = maxOf(live.recentRotation[key] ?: 0.0, value) }
        imported.artistCooc.forEach { (key, value) -> live.artistCooc[key] = (live.artistCooc[key] ?: 0.0) + value }
        live.seenArtists.addAll(imported.seenArtists)
        live.totalPlays += imported.totalPlays
        MusicBrainLearn.prune(live)
        return MusicImportMerge(newArtists = newArtists, plays = imported.totalPlays, tracks = newTracks.count { it in live.trackPlays })
    }

    /**
     * The same artist can be keyed by name in one brain and by YouTube Music id in the other. The live
     * brain's id wins for an imported name; a live name gives way to an imported id, as a live play does.
     */
    private fun foldMatchingKeys(
        live: MusicBrain,
        imported: MusicBrain,
    ) {
        val liveIdByName = HashMap<String, Pair<String, String>>()
        for ((key, affinity) in live.artistAffinity) {
            val name = affinity.display.trim().lowercase()
            if (isIdKeyedArtist(key) && name.isNotEmpty()) liveIdByName.putIfAbsent(name, key to affinity.display)
        }
        for (key in imported.artistAffinity.keys.toList()) {
            if (isIdKeyedArtist(key)) continue
            liveIdByName[key]?.let { (id, display) -> rekeyArtist(imported, key, id, display) }
        }
        for ((key, affinity) in imported.artistAffinity.entries.toList()) {
            if (!isIdKeyedArtist(key)) continue
            val name = affinity.display.trim().lowercase()
            if (name.isNotEmpty() && name != key && name in live.artistAffinity) rekeyArtist(live, name, key, affinity.display)
        }
    }
}
