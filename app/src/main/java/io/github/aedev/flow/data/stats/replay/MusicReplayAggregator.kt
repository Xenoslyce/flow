package io.github.aedev.flow.data.stats.replay

import io.github.aedev.flow.data.music.identity.SongPlays
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.stats.LedgerTime
import io.github.aedev.flow.data.stats.RecapPeriod
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Pure fold of the listening ledger, the brain's taste view and dated listens into one replay page.
 * No I/O, no Android types and no mutable input state: the caller copies sources once and may call
 * this again for any period on the same snapshot.
 */
object MusicReplayAggregator {
    const val TOP_LIMIT = 10

    /** Months that hold ledger data, newest first. */
    fun availableMonths(input: ReplayInput): List<YearMonth> =
        input.months.keys
            .mapNotNull(LedgerTime::parseMonth)
            .distinct()
            .sortedDescending()

    fun aggregate(
        period: RecapPeriod,
        input: ReplayInput,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ReplayReport {
        val months =
            input.months
                .mapNotNull { (key, month) -> LedgerTime.parseMonth(key)?.takeIf(period::contains)?.let { it to month } }
                .sortedBy { it.first }

        val artistNames = HashMap<String, String>()
        val artistArt = HashMap<String, String>()
        val trackTitles = HashMap<String, String>()
        val trackArt = HashMap<String, String>()
        val trackArtists = HashMap<String, String>()
        val trackSongs = HashMap<String, String>()
        months.forEach { (_, month) ->
            artistNames.putAll(month.artistNames)
            artistArt.putAll(month.artistArt)
            trackTitles.putAll(month.trackTitles)
            trackArt.putAll(month.trackArt)
            trackArtists.putAll(month.trackArtists)
            trackSongs.putAll(month.trackSongs)
        }

        val trackCounts = HashMap<String, Int>()
        val artistCounts = HashMap<String, Int>()
        val genreCounts = HashMap<String, Int>()
        months.forEach { (_, month) ->
            month.trackPlays.forEach { (id, count) -> trackCounts[id] = (trackCounts[id] ?: 0) + count }
            month.artistPlays.forEach { (key, count) -> artistCounts[key] = (artistCounts[key] ?: 0) + count }
            month.genrePlays.forEach { (name, count) -> genreCounts[name] = (genreCounts[name] ?: 0) + count }
        }

        val recognitions = input.recognitions.filter { listen -> listen.month(zone)?.let(period::contains) == true }

        // Fork: one song played as a video, an upload and a file is one song in the count as in the list.
        val songCounts = SongPlays.fold(trackCounts, trackSongs::get, trackArtists::get) { !MusicIds.isOffYouTube(it) }
        val topTracks =
            songCounts.ranked(TOP_LIMIT) { id, count ->
                ReplayItem(
                    id = id,
                    name = trackTitles[id].orEmpty().ifBlank { id },
                    count = count,
                    imageUrl = trackArt[id].orEmpty(),
                    kind = ReplayItemKind.TRACK,
                )
            }
        val topArtists =
            artistCounts.ranked(TOP_LIMIT) { key, count ->
                ReplayItem(
                    id = key,
                    name = artistNames[key].orEmpty().ifBlank { key },
                    count = count,
                    imageUrl = artistArt[key].orEmpty(),
                    kind = ReplayItemKind.ARTIST,
                )
            }
        val topGenres =
            genreCounts.ranked(TOP_LIMIT) { name, count ->
                ReplayItem(id = name, name = name, count = count, kind = ReplayItemKind.GENRE)
            }
        val recognitionCounts = HashMap<String, Int>()
        val recognitionNames = HashMap<String, Pair<String, String>>()
        recognitions.forEach { listen ->
            val key = listen.trackKey()
            recognitionCounts[key] = (recognitionCounts[key] ?: 0) + 1
            recognitionNames.putIfAbsent(key, listen.title to listen.artist)
        }
        val topRecognitions =
            recognitionCounts.ranked(TOP_LIMIT) { key, count ->
                ReplayItem(
                    id = key,
                    name = recognitionNames[key]?.first.orEmpty().ifBlank { key },
                    count = count,
                    detail = recognitionNames[key]?.second.orEmpty(),
                    kind = ReplayItemKind.TRACK,
                )
            }

        val rhythm = rhythm(months)
        val listenedDays =
            (rhythm.dailyPlays.keys + rhythm.dailyMs.keys).filter { day ->
                (rhythm.dailyPlays[day] ?: 0) > 0 || (rhythm.dailyMs[day] ?: 0L) > 0L
            }
        val previous = period.previous()
        val previousMs =
            previous?.let { prev ->
                val totals =
                    input.months.mapNotNull { (key, month) ->
                        LedgerTime.parseMonth(key)?.takeIf(prev::contains)?.let { month.listenedMs }
                    }
                totals.takeIf { it.isNotEmpty() }?.sum()
            }
        val summary =
            ReplaySummary(
                plays = months.sumOf { it.second.plays },
                sessions = months.sumOf { it.second.sessions },
                listenedMs = months.sumOf { it.second.listenedMs },
                distinctTracks = songCounts.size,
                distinctArtists = artistCounts.size,
                activeDays = listenedDays.size,
                longestStreak = longestStreak(listenedDays),
                recognitions = recognitions.size,
                previousListenedMs = previousMs,
            )
        return ReplayReport(
            period = period,
            months = months.map { it.first },
            topTracks = topTracks,
            topArtists = topArtists,
            topGenres = topGenres,
            topRecognitions = topRecognitions,
            rhythm = rhythm,
            taste = input.taste,
            summary = summary,
        )
    }

    private fun ReplayListen.month(zone: ZoneId): YearMonth? =
        runCatching { YearMonth.from(Instant.ofEpochMilli(atMs).atZone(zone)) }.getOrNull()

    private fun ReplayListen.artistKey(): String = artist.trim().lowercase()

    private fun ReplayListen.trackKey(): String = videoId.takeIf { it.isNotBlank() } ?: "${artistKey()}|${title.trim().lowercase()}"

    /** Hour and weekday totals exactly as the ledger counted them, plus the per-day series. */
    private fun rhythm(months: List<Pair<YearMonth, ReplayMonth>>): ReplayRhythm {
        val hourCounts = IntArray(ReplayRhythm.HOURS)
        val weekdayCounts = IntArray(ReplayRhythm.DAYS)
        val dailyPlays = HashMap<LocalDate, Int>()
        val dailyMs = HashMap<LocalDate, Long>()
        months.forEach { (month, record) ->
            record.hourPlays.forEach { (hour, count) ->
                if (hour in hourCounts.indices) hourCounts[hour] += count
            }
            record.dayPlays.forEach { (day, count) ->
                val date = month.atDayOrNull(day) ?: return@forEach
                dailyPlays[date] = (dailyPlays[date] ?: 0) + count
                weekdayCounts[date.dayOfWeek.value - 1] += count
            }
            record.dayMs.forEach { (day, ms) ->
                val date = month.atDayOrNull(day) ?: return@forEach
                dailyMs[date] = (dailyMs[date] ?: 0L) + ms
            }
        }
        return ReplayRhythm(
            hourPlays = hourCounts.toList(),
            weekdayPlays = weekdayCounts.toList(),
            dailyPlays = dailyPlays,
            dailyMs = dailyMs,
            peakHour = hourCounts.indices.maxByOrNull { hourCounts[it] }.takeIf { hourCounts.sum() > 0 },
            peakWeekday = weekdayCounts.indices.maxByOrNull { weekdayCounts[it] }.takeIf { weekdayCounts.sum() > 0 },
        )
    }

    private fun YearMonth.atDayOrNull(day: Int): LocalDate? = if (isValidDay(day)) atDay(day) else null

    private fun longestStreak(days: Collection<LocalDate>): Int {
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (day in days.sorted()) {
            run = if (previous != null && previous.plusDays(1) == day) run + 1 else 1
            best = maxOf(best, run)
            previous = day
        }
        return best
    }

    private fun Map<String, Int>.ranked(
        limit: Int,
        item: (String, Int) -> ReplayItem,
    ): List<ReplayItem> =
        entries
            .asSequence()
            .filter { it.value > 0 }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limit)
            .map { item(it.key, it.value) }
            .toList()
}
