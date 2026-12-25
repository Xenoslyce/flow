/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.music.identity.SongIdentity
import java.util.Calendar
import java.util.EnumMap

/*
 * MusicBrain — the local music taste model
 *
 * Deliberately the OPPOSITE of the video engine on every axis that matters:
 * entities (artist/track/genre) instead of title tokens, relistening REWARDED
 * instead of gated, coherence instead of diversity. This package must never
 * touch the video engine (enforced by MusicBrainLeakGuardTest).
 */

/** Long-term per-artist taste. Mutable on purpose: learning updates it in place under the engine mutex. */
class MusicAffinity(
    var plays: Int = 0,
    var score: Double = 0.0,
    var lastPlayed: Long = 0L,
    var liked: Boolean = false,
    /** Human-readable name, needed because id-keyed entries are opaque browseIds (stats/recap). */
    var display: String = "",
)

/** Display metadata kept locally so On Repeat renders with zero network calls. */
data class MusicTrackMeta(
    val title: String,
    val artist: String,
    val artistKey: String,
    val thumbnail: String,
    val album: String = "",
    val albumId: String = "",
    val year: Int = 0,
)

/**
 * Imported listening history for one matched track beyond the latest [MusicBrainParams.TRACK_RING]
 * timestamps: the whole count, its first and last dated plays, and the busiest burst of plays inside
 * [MusicBrainParams.HISTORY_BURST_WINDOW_MS]. Device-local; timestamps are only kept when the import
 * had them, so a missing date stays 0 instead of being invented.
 */
data class MusicTrackHistory(
    val plays: Int = 0,
    val firstPlayedMs: Long = 0L,
    val lastPlayedMs: Long = 0L,
    val burstPlays: Int = 0,
    val burstStartMs: Long = 0L,
)

/** Hour-of-day × weekday/weekend bucket. Wire names must match the desktop sync format exactly. */
enum class MusicTimeBucket(
    val wireName: String,
) {
    WEEKDAY_MORNING("WeekdayMorning"),
    WEEKDAY_AFTERNOON("WeekdayAfternoon"),
    WEEKDAY_EVENING("WeekdayEvening"),
    WEEKDAY_NIGHT("WeekdayNight"),
    WEEKEND_MORNING("WeekendMorning"),
    WEEKEND_AFTERNOON("WeekendAfternoon"),
    WEEKEND_EVENING("WeekendEvening"),
    WEEKEND_NIGHT("WeekendNight"),
    ;

    companion object {
        fun fromParts(
            hour: Int,
            isWeekend: Boolean,
        ): MusicTimeBucket {
            val slot =
                when (hour) {
                    in 6..11 -> 0
                    in 12..17 -> 1
                    in 18..23 -> 2
                    else -> 3
                }
            return entries[if (isWeekend) 4 + slot else slot]
        }

        /** Buckets use LOCAL time, matching the desktop engine. */
        fun fromTimestamp(timestampMs: Long): MusicTimeBucket {
            val cal = Calendar.getInstance().apply { timeInMillis = timestampMs }
            val day = cal.get(Calendar.DAY_OF_WEEK)
            val isWeekend = day == Calendar.SATURDAY || day == Calendar.SUNDAY
            return fromParts(cal.get(Calendar.HOUR_OF_DAY), isWeekend)
        }

        fun fromWire(name: String): MusicTimeBucket? = entries.firstOrNull { it.wireName == name }
    }
}

/**
 * How one candidate sits against the learned profile. KNOWN is a familiar artist,
 * FRESH is a new artist that still touches the taste graph, WILD is a new artist
 * with no edge to anything the listener plays.
 */
enum class MusicPickKind { KNOWN, FRESH, WILD }

/** The listener's blend: how much of the next hour is new, and how far it may wander. */
data class MusicBlend(
    val discovery: Double,
    val wild: Double,
)

/** One observed listen (or explicit like) flowing into the brain. */
data class MusicSignal(
    val trackId: String,
    val artistKey: String,
    val artistDisplay: String,
    val genre: String? = null,
    val percentPlayed: Double,
    val isExplicitLike: Boolean = false,
    val title: String = "",
    val thumbnail: String = "",
    val album: String = "",
    val albumId: String = "",
    val year: Int = 0,
)

/**
 * The resident music taste state. One small JSON blob (< ~0.5 MB at every cap),
 * persisted whole via [MusicBrainStorage]. All mutation happens in
 * MusicBrainLearn functions under the engine mutex.
 */
class MusicBrain {
    val artistAffinity: MutableMap<String, MusicAffinity> = HashMap()
    val genreAffinity: MutableMap<String, Double> = HashMap()

    /** ACT-R base-level history: play timestamps (ms), oldest→newest, ring of [MusicBrainParams.TRACK_RING]. */
    val trackPlays: MutableMap<String, MutableList<Long>> = HashMap()
    val trackMeta: MutableMap<String, MusicTrackMeta> = HashMap()

    /** Imported history summaries, kept for imported tracks even after their latest timestamps age out. */
    val trackHistory: MutableMap<String, MusicTrackHistory> = HashMap()

    /**
     * Fork (#65): what a history-only song is called. [trackMeta] goes with a song's ring when the ring is pruned, which is exactly
     * when a dormant favourite needs its name; this keeps it for as long as its [trackHistory] entry lasts.
     */
    val historyMeta: MutableMap<String, MusicTrackMeta> = HashMap()

    /** Medium-term "into it lately" overlay, decayed daily. */
    val recentRotation: MutableMap<String, Double> = HashMap()

    /** Single-user session co-occurrence graph, keyed by [musicPairKey]. Pure user co-listening. */
    val artistCooc: MutableMap<String, Double> = HashMap()

    /**
     * Passive artist graph from YouTube's "fans also like": artistKey → related
     * artist browseIds, newest fetch wins. Separate from [artistCooc], which is
     * the user's own co-listening — this is platform knowledge, cached for lanes
     * and future mixes.
     */
    val artistRelated: MutableMap<String, MutableList<String>> = HashMap()

    /**
     * Track-level co-listening: the same single-user session graph as [artistCooc],
     * at song resolution. This is what a "song radio" needs, and what mixes use to
     * stay on one sound instead of one artist.
     */
    val trackCooc: MutableMap<String, Double> = HashMap()

    /**
     * Directed session transitions, keyed [musicTransitionKey] from the previous
     * counted track to the next. A first-order stand-in for the sequence models the
     * large services train, built from the same session chain as [trackCooc].
     */
    val trackTransitions: MutableMap<String, Double> = HashMap()

    /** Album keys with counted plays, so a record the user actually finishes can lead. */
    val albumAffinity: MutableMap<String, Double> = HashMap()

    /** Track id -> epoch ms it is rested until. A skip says "not this one for a while". */
    val restedTracks: MutableMap<String, Long> = HashMap()

    /** Artist -> skip timestamps (ms), ring of [MusicBrainParams.ARTIST_SKIP_RING]. */
    val artistSkipEvents: MutableMap<String, MutableList<Long>> = HashMap()

    /** Lane (ranking surface) that served a skip, decayed daily. Blames the shelf, not the artist. */
    val laneMiss: MutableMap<String, Double> = HashMap()

    val timeBuckets: MutableMap<MusicTimeBucket, MutableMap<String, Double>> = EnumMap(MusicTimeBucket::class.java)
    val seenArtists: MutableSet<String> = HashSet()

    /** Reversible cooldown: artistKey → dislike timestamp (ms). A counted listen forgives it. */
    val dislikedArtists: MutableMap<String, Long> = HashMap()

    /** Permanent denylist. Affinity/history is preserved so an unblock warms back up naturally. */
    val blockedArtists: MutableSet<String> = HashSet()

    var discoveryAppetite: Double = MusicBrainParams.DISCOVERY_NEUTRAL

    /**
     * User blend, 0..1. [MusicBrainParams.BLEND_AUTO] keeps the learned appetite,
     * so a brain that never touched the controls ranks exactly as it did before.
     */
    var blendDiscovery: Double = MusicBrainParams.BLEND_AUTO
    var blendWild: Double = MusicBrainParams.BLEND_DEFAULT_WILD

    var totalPlays: Int = 0

    /**
     * Consecutive skips while radio was the serving lane. Ephemeral on purpose: it is session
     * steering, not taste, and must not survive a restart as a permanent verdict.
     */
    var radioSkipStreak: Int = 0
    var lastSkippedArtistKey: String = ""

    var lastRotationDecay: Long = 0L
    var schemaVersion: Int = MusicBrainParams.SCHEMA_VERSION

    /** Device-local: one-time warm start from existing history has run. Never synced. */
    var backfilled: Boolean = false

    fun isArtistBlocked(key: String): Boolean = key.isNotEmpty() && key in blockedArtists

    fun topArtists(n: Int): List<Pair<String, Double>> =
        artistAffinity.entries
            .sortedByDescending { it.value.score }
            .take(n)
            .map { it.key to it.value.score }
}

/**
 * Identity is load-bearing: every map in the brain is keyed by this. Prefer the
 * YouTube Music browseId (case preserved); fall back to the display name folded
 * the way [SongIdentity.nameKey] folds it, so accented and " - Topic" spellings
 * of one id-less artist share a key instead of splitting learned taste.
 */
fun musicArtistKey(
    artistId: String?,
    artistName: String?,
): String {
    val id = artistId?.trim().orEmpty()
    if (id.isNotEmpty()) return id
    return SongIdentity.nameKey(artistName.orEmpty())
}

/** The listener's blend, or null when the learned appetite should decide. */
fun MusicBrain.userBlend(): MusicBlend? =
    if (blendDiscovery < 0.0) {
        null
    } else {
        MusicBlend(
            discovery = blendDiscovery.coerceIn(0.0, 1.0),
            wild = blendWild.coerceIn(0.0, 1.0),
        )
    }

/** Name keys are force-lowercased, so any uppercase implies a routable browseId. */
fun isIdKeyedArtist(key: String): Boolean = key.startsWith("UC") || key.any { it in 'A'..'Z' }

/** Stable unordered pair key for the co-occurrence graph. */
fun musicPairKey(
    a: String,
    b: String,
): String = if (a <= b) "$a|$b" else "$b|$a"

/** Directed pair key: [to] played immediately after [from] in a session. */
fun musicTransitionKey(
    from: String,
    to: String,
): String = "$from|$to"

/** Album identity: browseId when known (case preserved), lowercased release title otherwise. */
fun musicAlbumKey(
    albumId: String?,
    album: String?,
): String {
    val id = albumId?.trim().orEmpty()
    if (id.isNotEmpty()) return id
    return album?.trim().orEmpty().lowercase()
}

/**
 * Every constant, mirroring the desktop values verbatim.
 * They are tuned as a set — retune only with MusicBenchmark deltas in hand.
 */
object MusicBrainParams {
    const val SCHEMA_VERSION = 2

    // Learning
    val milestones = doubleArrayOf(0.15, 0.50, 0.90)
    const val COUNT_MILESTONE = 0.50
    const val SESSION_GAP_MS = 1_800_000L
    const val ALPHA_LONG = 0.15
    const val ALPHA_MED = 0.35
    const val ROTATION_DECAY_PER_DAY = 0.85
    const val ROTATION_PRUNE_FLOOR = 0.02
    const val LIKE_SCORE_FLOOR = 0.8
    const val DISLIKE_SCORE_FACTOR = 0.5
    const val DISCOVERY_NEUTRAL = 0.30

    /** Blend controls: a negative discovery value means Auto, the learned appetite. */
    const val BLEND_AUTO = -1.0
    const val BLEND_DEFAULT_WILD = 0.35
    const val APPETITE_REGRESS = 0.02
    const val APPETITE_NOVEL_BONUS = 0.03
    const val APPETITE_DISLIKE_NUDGE = 0.03
    const val APPETITE_MIN = 0.05
    const val APPETITE_MAX = 0.95

    // Model caps: (max trigger, keep)
    const val ARTIST_AFFINITY_MAX = 600
    const val ARTIST_AFFINITY_KEEP = 500
    const val TRACK_PLAYS_MAX = 400
    const val TRACK_PLAYS_KEEP = 350
    const val TRACK_RING = 8
    const val TRACK_HISTORY_MAX = 1000
    const val TRACK_HISTORY_KEEP = 800
    const val TRACK_COOC_MAX = 2000
    const val TRACK_COOC_KEEP = 1500
    const val TRACK_TRANSITIONS_MAX = 2000
    const val TRACK_TRANSITIONS_KEEP = 1500
    const val ALBUM_AFFINITY_MAX = 300
    const val ALBUM_AFFINITY_KEEP = 250
    const val RESTED_TRACKS_MAX = 400
    const val RESTED_TRACKS_KEEP = 350
    const val ARTIST_SKIP_EVENTS_MAX = 300
    const val ARTIST_SKIP_EVENTS_KEEP = 250
    const val ARTIST_SKIP_RING = 6
    const val LANE_MISS_MAX = 40
    const val LANE_MISS_KEEP = 30
    const val RECENT_ROTATION_MAX = 400
    const val RECENT_ROTATION_KEEP = 300
    const val ARTIST_COOC_MAX = 2000
    const val ARTIST_COOC_KEEP = 1500
    const val ARTIST_RELATED_MAX = 300
    const val ARTIST_RELATED_KEEP = 250
    const val ARTIST_RELATED_EDGES = 10
    const val GENRE_AFFINITY_MAX = 200
    const val SEEN_ARTISTS_MAX = 3000
    const val SEEN_ARTISTS_KEEP = 2500
    const val DISLIKED_MAX = 200
    const val BLOCKED_MAX = 1000

    // Ranking
    const val ACT_DECAY = 0.5
    const val ACT_DT_FLOOR_HOURS = 0.05

    /** Plausible release years; anything else is a parse accident, not an era. */
    const val YEAR_MIN = 1900
    const val YEAR_MAX = 2100

    /** Discovery favours newer releases on this half-life; an unknown year sits at the midpoint. */
    const val RECENCY_HALF_LIFE_YEARS = 15.0
    const val RECENCY_UNKNOWN = 0.5

    // Skip verdicts: a skip is evidence about a lane, a song or an artist, never all three.

    /** Evidence weight n/(n+k) over counted artist plays: one listen cannot outweigh a profile. */
    const val SKIP_EVIDENCE_K = 4.0

    /** A song skipped after this many counted plays is tired, not disliked. */
    const val FATIGUE_MIN_PLAYS = 3

    /** An explicit "not interested" retires the song itself, like Pandora's thumb-down ban. */
    const val NOT_INTERESTED_REST_MS = 30L * 24 * 60 * 60 * 1000
    const val SKIP_REST_SHORT_MS = 7L * 24 * 60 * 60 * 1000
    const val SKIP_REST_LONG_MS = 14L * 24 * 60 * 60 * 1000

    /** Three deliberate skips of one artist in a month is the point where a cooldown is fair. */
    const val AVERSION_SKIPS = 3
    const val AVERSION_WINDOW_MS = 30L * 24 * 60 * 60 * 1000

    /** Below this many counted plays a skip is too weak to ever cool the artist down. */
    const val AVERSION_MIN_PLAYS = 6

    /** A lane keeps at most this much accumulated miss weight; it fades, it never disappears. */
    const val LANE_MISS_CAP = 0.6

    /** A generated shelf never leads with a song heard this recently. On Repeat is exempt. */
    const val SESSION_REPEAT_WINDOW_MS = 90L * 60 * 1000

    /** Reach only breaks ties inside the wild bucket, so a curveball is unknown, not noise. */
    const val WILD_REACH_WEIGHT = 0.10
    const val REACH_REFERENCE_VIEWS = 100_000_000.0

    // Discovery guardrails, matching Tidal's published discovery-mix rules.

    /** Familiar artists may fill at most this share of a discovery shelf. */
    const val DISCOVER_FAMILIAR_SHARE = 0.20

    /** A song played this often inside the window is not a discovery any more. */
    const val REPEAT_TRACK_WINDOW_MS = 12L * 24 * 60 * 60 * 1000
    const val REPEAT_TRACK_PLAYS = 2

    /** Nor is an artist the listener has leaned on this heavily in the last six weeks. */
    const val REPEAT_ARTIST_WINDOW_MS = 42L * 24 * 60 * 60 * 1000
    const val REPEAT_ARTIST_PLAYS = 3

    // Local shelves (Rediscover / time-of-day rotation)
    const val REDISCOVER_MIN_PLAYS = 3
    const val REDISCOVER_MIN_SCORE = 0.25
    const val REDISCOVER_STALE_MS = 21L * 24 * 60 * 60 * 1000
    const val HISTORY_BURST_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
    const val HISTORY_OBSESSION_MIN_PLAYS = 4
    const val HISTORY_OBSESSION_STALE_MS = REDISCOVER_STALE_MS
    const val SURPRISE_RECENT_MS = 2L * 24 * 60 * 60 * 1000
    const val SURPRISE_POOL = 8
    const val TIME_BUCKET_MIN_PLAYS = 2
    const val DISLIKE_COOLDOWN_MS = 14L * 24 * 60 * 60 * 1000
    const val DISLIKE_COOLDOWN_MULTIPLIER = 0.1
    const val MAX_CONSECUTIVE_ARTIST = 2

    /** Radio is a station, not an album: back-to-back same-artist reads as a bug there. */
    const val RADIO_MAX_CONSECUTIVE_ARTIST = 1

    /** A skip streak opens the station up, the way SoundCloud widens after repeated skips. */
    const val RADIO_SKIP_STREAK_CAP = 3
    const val RADIO_SKIP_NOVELTY_STEP = 0.06
    const val COOC_ANCHOR_ARTISTS = 12
    const val CONTEXT_CONFIDENCE_K = 8.0
    const val ADJACENT_GENRE_THRESHOLD = 0.1
    const val NOVELTY_MIN = 0.05
    const val NOVELTY_MAX = 0.95

    // Backfill
    const val BACKFILL_MAX_ROWS = 3000
    const val BACKFILL_UNKNOWN_PROGRESS = 0.6
}
