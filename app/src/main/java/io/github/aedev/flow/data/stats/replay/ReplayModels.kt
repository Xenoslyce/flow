package io.github.aedev.flow.data.stats.replay

import io.github.aedev.flow.data.stats.RecapPeriod
import java.time.LocalDate
import java.time.YearMonth

/** What one ranked row in a replay represents. */
enum class ReplayItemKind { TRACK, ARTIST, GENRE, OTHER }

/**
 * One ranked row. [id] is the source key (video id, artist key or genre name), [detail] is a
 * secondary line such as the artist of a track, and [imageUrl] is a local/network URL if one exists.
 */
data class ReplayItem(
    val id: String,
    val name: String,
    val count: Int,
    val detail: String = "",
    val imageUrl: String = "",
    val kind: ReplayItemKind = ReplayItemKind.OTHER,
)

/** One listening month, copied from the ledger so the fold never touches mutable engine state. */
data class ReplayMonth(
    val plays: Int = 0,
    val sessions: Int = 0,
    val listenedMs: Long = 0L,
    val artistPlays: Map<String, Int> = emptyMap(),
    val artistNames: Map<String, String> = emptyMap(),
    val trackPlays: Map<String, Int> = emptyMap(),
    val trackTitles: Map<String, String> = emptyMap(),
    val genrePlays: Map<String, Int> = emptyMap(),
    val discoveredArtists: Set<String> = emptySet(),
    val dayPlays: Map<Int, Int> = emptyMap(),
    val hourPlays: Map<Int, Int> = emptyMap(),
    val dayMs: Map<Int, Long> = emptyMap(),
    val trackArt: Map<String, String> = emptyMap(),
    val artistArt: Map<String, String> = emptyMap(),
    val trackArtists: Map<String, String> = emptyMap(),
    val trackSongs: Map<String, String> = emptyMap(),
)

enum class ReplayMaturity { COLD, WARMING, MATURE }

/** An all-time taste value: [score] is brain affinity, [plays] its counted plays when known. */
data class ReplayAffinity(
    val key: String,
    val name: String,
    val score: Double,
    val plays: Int = 0,
)

/** The brain's weekday/weekend × time-of-day buckets and the hours each one covers. */
enum class ReplayTimeBucket(
    val wireName: String,
    val hours: IntRange,
    val weekend: Boolean,
) {
    WEEKDAY_MORNING("WeekdayMorning", 6..11, false),
    WEEKDAY_AFTERNOON("WeekdayAfternoon", 12..17, false),
    WEEKDAY_EVENING("WeekdayEvening", 18..23, false),
    WEEKDAY_NIGHT("WeekdayNight", 0..5, false),
    WEEKEND_MORNING("WeekendMorning", 6..11, true),
    WEEKEND_AFTERNOON("WeekendAfternoon", 12..17, true),
    WEEKEND_EVENING("WeekendEvening", 18..23, true),
    WEEKEND_NIGHT("WeekendNight", 0..5, true),
    ;

    companion object {
        /** Wire names are part of the brain's persisted format, so match them exactly. */
        fun fromWire(name: String): ReplayTimeBucket? = entries.firstOrNull { it.wireName == name }
    }
}

data class ReplayTimeBucketCount(
    val bucket: ReplayTimeBucket,
    val plays: Int,
    val topGenres: List<String> = emptyList(),
)

/** The brain's all-time taste view, used for maturity and as context beside the period's counts. */
data class ReplayTaste(
    val artists: List<ReplayAffinity> = emptyList(),
    val genres: List<ReplayAffinity> = emptyList(),
    val timeOfDay: List<ReplayTimeBucketCount> = emptyList(),
    val maturity: ReplayMaturity = ReplayMaturity.COLD,
    val totalPlays: Int = 0,
    val discoveryAppetite: Double = 0.0,
)

/** A dated song identification. It is not a play, so it never counts toward the play totals. */
data class ReplayListen(
    val artist: String,
    val title: String,
    val atMs: Long,
    val videoId: String = "",
)

/** Everything the fold needs, copied once by the caller. No Android, Room or network types. */
data class ReplayInput(
    val months: Map<String, ReplayMonth> = emptyMap(),
    val taste: ReplayTaste = ReplayTaste(),
    val recognitions: List<ReplayListen> = emptyList(),
)

/**
 * When the period's listening happened. The ledger keeps hour-of-day and weekday counts as separate
 * totals, never as joint timestamps, so they are shown as two charts rather than a made-up grid.
 */
data class ReplayRhythm(
    /** Counted plays per hour of day, 0..23. */
    val hourPlays: List<Int>,
    /** Counted plays per weekday, Monday first. */
    val weekdayPlays: List<Int>,
    /** Counted plays per calendar day. */
    val dailyPlays: Map<LocalDate, Int>,
    /** Listening time per calendar day, including days that only have a play count. */
    val dailyMs: Map<LocalDate, Long>,
    val peakHour: Int?,
    val peakWeekday: Int?,
) {
    companion object {
        const val DAYS = 7
        const val HOURS = 24

        val Empty =
            ReplayRhythm(
                hourPlays = List(HOURS) { 0 },
                weekdayPlays = List(DAYS) { 0 },
                dailyPlays = emptyMap(),
                dailyMs = emptyMap(),
                peakHour = null,
                peakWeekday = null,
            )
    }
}

data class ReplaySummary(
    val plays: Int,
    val sessions: Int,
    val listenedMs: Long,
    val distinctTracks: Int,
    val distinctArtists: Int,
    val activeDays: Int,
    val longestStreak: Int,
    val recognitions: Int,
    /** The previous period's listening time, or null when there is nothing to compare with. */
    val previousListenedMs: Long?,
)

data class ReplayReport(
    val period: RecapPeriod,
    val months: List<YearMonth>,
    val topTracks: List<ReplayItem>,
    val topArtists: List<ReplayItem>,
    val topGenres: List<ReplayItem>,
    val topRecognitions: List<ReplayItem>,
    val rhythm: ReplayRhythm,
    val taste: ReplayTaste,
    val summary: ReplaySummary,
) {
    val isEmpty: Boolean
        get() =
            summary.plays == 0 &&
                summary.listenedMs == 0L &&
                summary.recognitions == 0
}
