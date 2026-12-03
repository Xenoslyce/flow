package io.github.aedev.flow.data.stats.replay

import io.github.aedev.flow.data.stats.LedgerTime
import io.github.aedev.flow.data.stats.RecapPeriod
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure fold of the listening ledger, the brain's taste view and dated listens into one replay page.
 * No I/O, no Android types and no mutable input state: the caller copies sources once and may call
 * this again for any period on the same snapshot.
 */
object MusicReplayAggregator {
    const val TOP_LIMIT = 10

    private const val MIN_TRAITS = 20
    private const val NIGHT_SHARE = 0.30
    private const val WEEKEND_SHARE = 0.45
    private const val LOYAL_SHARE = 0.30
    private const val LOYAL_MIN_PLAYS = 10
    private val NightHours = setOf(22, 23, 0, 1, 2, 3)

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
        months.forEach { (_, month) ->
            artistNames.putAll(month.artistNames)
            artistArt.putAll(month.artistArt)
            trackTitles.putAll(month.trackTitles)
            trackArt.putAll(month.trackArt)
        }

        val trackCounts = HashMap<String, Int>()
        val trackArtists = HashMap<String, String>()
        val artistCounts = HashMap<String, Int>()
        val genreCounts = HashMap<String, Int>()
        months.forEach { (_, month) ->
            month.trackPlays.forEach { (id, count) -> trackCounts[id] = (trackCounts[id] ?: 0) + count }
            month.artistPlays.forEach { (key, count) -> artistCounts[key] = (artistCounts[key] ?: 0) + count }
            month.genrePlays.forEach { (name, count) -> genreCounts[name] = (genreCounts[name] ?: 0) + count }
        }

        val dated = input.listens.mapNotNull { listen -> listen.month(zone)?.let { listen to it } }.filter { period.contains(it.second) }
        val recognitions = dated.filter { (listen, _) -> listen.source == ReplayListenSource.RECOGNITION }.map { it.first }
        val imported =
            dated.filter { (listen, _) -> listen.source != ReplayListenSource.RECOGNITION }.map { it.first }

        // Imported listens are plays Flow did not count itself; an identification is not a play.
        imported.forEach { listen ->
            val artist = listen.artistKey()
            val track = listen.trackKey()
            artistCounts[artist] = (artistCounts[artist] ?: 0) + 1
            trackCounts[track] = (trackCounts[track] ?: 0) + 1
            artistNames.putIfAbsent(artist, listen.artist)
            trackTitles.putIfAbsent(track, listen.title)
            if (listen.artist.isNotBlank()) trackArtists.putIfAbsent(track, listen.artist)
        }

        val topTracks =
            trackCounts.ranked(TOP_LIMIT) { id, count ->
                ReplayItem(
                    id = id,
                    name = trackTitles[id].orEmpty().ifBlank { id },
                    count = count,
                    detail = trackArtists[id].orEmpty(),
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

        val heatmap = heatmap(months)
        val activeDays =
            (heatmap.dailyPlays.keys + heatmap.dailyMs.keys).count { day ->
                (heatmap.dailyPlays[day] ?: 0) > 0 || (heatmap.dailyMs[day] ?: 0L) > 0L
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
                distinctTracks = trackCounts.size,
                distinctArtists = artistCounts.size,
                activeDays = activeDays,
                longestStreak = longestStreak(heatmap.dailyPlays.keys + heatmap.dailyMs.keys),
                recognitions = recognitions.size,
                importedListens = imported.size,
                previousListenedMs = previousMs,
            )
        val cards =
            cards(
                plays = summary.plays,
                listenedMs = summary.listenedMs,
                activeDays = activeDays,
                streak = summary.longestStreak,
                topTracks = topTracks,
                topArtists = topArtists,
                topGenres = topGenres,
                heatmap = heatmap,
                discoveries = months.flatMap { it.second.discoveredArtists }.toSet().size,
                maturity = input.taste.maturity,
                recognitions = summary.recognitions,
                imported = summary.importedListens,
                previousMs = previousMs,
            )
        return ReplayReport(
            period = period,
            months = months.map { it.first },
            topTracks = topTracks,
            topArtists = topArtists,
            topGenres = topGenres,
            topRecognitions = topRecognitions,
            heatmap = heatmap,
            taste = input.taste,
            summary = summary,
            cards = cards,
        )
    }

    private fun ReplayListen.month(zone: ZoneId): YearMonth? =
        runCatching { YearMonth.from(Instant.ofEpochMilli(atMs).atZone(zone)) }.getOrNull()

    private fun ReplayListen.artistKey(): String = artistId.takeIf { it.isNotBlank() } ?: artist.trim().lowercase()

    private fun ReplayListen.trackKey(): String = videoId.takeIf { it.isNotBlank() } ?: "${artistKey()}|${title.trim().lowercase()}"

    /**
     * The ledger keeps weekday and hour counts as separate marginals, not joint timestamps, so a
     * grid cell is their product divided by the period's plays. The marginals themselves are exact.
     */
    private fun heatmap(months: List<Pair<YearMonth, ReplayMonth>>): ReplayHeatmap {
        val hourCounts = IntArray(ReplayHeatmap.HOURS)
        val weekdayCounts = IntArray(ReplayHeatmap.DAYS)
        val weekdayMs = LongArray(ReplayHeatmap.DAYS)
        val dailyPlays = HashMap<LocalDate, Int>()
        val dailyMs = HashMap<LocalDate, Long>()
        var plays = 0
        var listenedMs = 0L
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
                weekdayMs[date.dayOfWeek.value - 1] += ms
            }
            plays += record.plays
            listenedMs += record.listenedMs
        }
        val hourTotal = hourCounts.sum()
        val cells =
            (0 until ReplayHeatmap.DAYS).flatMap { weekday ->
                (0 until ReplayHeatmap.HOURS).map { hour ->
                    val share =
                        if (plays > 0 && hourTotal > 0) hourCounts[hour].toDouble() / hourTotal else 1.0 / ReplayHeatmap.HOURS
                    ReplayHeatCell(
                        weekday = weekday,
                        hour = hour,
                        plays = (weekdayCounts[weekday] * share).roundToInt(),
                        listenedMs = (weekdayMs[weekday] * share).roundToLong(),
                    )
                }
            }
        return ReplayHeatmap(
            cells = cells,
            hourPlays = hourCounts.toList(),
            weekdayPlays = weekdayCounts.toList(),
            dailyPlays = dailyPlays,
            dailyMs = dailyMs,
            peakHour = hourCounts.indices.maxByOrNull { hourCounts[it] }.takeIf { hourTotal > 0 },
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

    private fun cards(
        plays: Int,
        listenedMs: Long,
        activeDays: Int,
        streak: Int,
        topTracks: List<ReplayItem>,
        topArtists: List<ReplayItem>,
        topGenres: List<ReplayItem>,
        heatmap: ReplayHeatmap,
        discoveries: Int,
        maturity: ReplayMaturity,
        recognitions: Int,
        imported: Int,
        previousMs: Long?,
    ): List<ReplayCard> {
        val cards = ArrayList<ReplayCard>(16)
        topTracks.firstOrNull()?.let { item ->
            cards +=
                ReplayCard(
                    kind = ReplayCardKind.TOP_TRACK,
                    id = item.id,
                    name = item.name,
                    detail = item.detail,
                    imageUrl = item.imageUrl,
                    count = item.count,
                )
        }
        topArtists.firstOrNull()?.let { item ->
            cards +=
                ReplayCard(
                    kind = ReplayCardKind.TOP_ARTIST,
                    id = item.id,
                    name = item.name,
                    imageUrl = item.imageUrl,
                    count = item.count,
                )
        }
        topGenres.firstOrNull()?.let { item ->
            cards += ReplayCard(kind = ReplayCardKind.TOP_GENRE, id = item.id, name = item.name, count = item.count)
        }
        if (plays > 0) cards += ReplayCard(kind = ReplayCardKind.TOTAL_PLAYS, count = plays)
        if (listenedMs > 0L) cards += ReplayCard(kind = ReplayCardKind.TOTAL_TIME, valueMs = listenedMs)
        if (activeDays > 0) cards += ReplayCard(kind = ReplayCardKind.ACTIVE_DAYS, count = activeDays)
        if (streak > 1) cards += ReplayCard(kind = ReplayCardKind.STREAK, count = streak)
        heatmap.peakHour?.let { hour ->
            val total = heatmap.hourPlays.sum()
            cards +=
                ReplayCard(
                    kind = ReplayCardKind.PEAK_HOUR,
                    count = hour,
                    ratio = if (total > 0) heatmap.hourPlays[hour].toDouble() / total else 0.0,
                )
        }
        if (discoveries > 0) cards += ReplayCard(kind = ReplayCardKind.DISCOVERIES, count = discoveries)
        if (plays > 0 || listenedMs > 0L) cards += ReplayCard(kind = ReplayCardKind.MATURITY, name = maturity.name)
        if (recognitions > 0) cards += ReplayCard(kind = ReplayCardKind.RECOGNITIONS, count = recognitions)
        if (imported > 0) cards += ReplayCard(kind = ReplayCardKind.IMPORTED_LISTENS, count = imported)
        previousMs?.takeIf { it > 0L }?.let { previous ->
            cards +=
                ReplayCard(
                    kind = ReplayCardKind.COMPARISON,
                    ratio = (listenedMs - previous).toDouble() / previous,
                )
        }

        val events = heatmap.hourPlays.sum()
        if (events >= MIN_TRAITS) {
            val night = NightHours.sumOf { heatmap.hourPlays[it] }.toDouble() / events
            if (night >= NIGHT_SHARE) cards += ReplayCard(kind = ReplayCardKind.NIGHT_OWL, ratio = night)
            val weekdayTotal = heatmap.weekdayPlays.sum()
            val weekend = (heatmap.weekdayPlays[5] + heatmap.weekdayPlays[6]).toDouble() / weekdayTotal.coerceAtLeast(1)
            if (weekend >= WEEKEND_SHARE) cards += ReplayCard(kind = ReplayCardKind.WEEKEND_LISTENER, ratio = weekend)
        }
        val top = topArtists.firstOrNull()
        if (plays >= LOYAL_MIN_PLAYS && top != null && top.count.toDouble() / plays >= LOYAL_SHARE) {
            cards +=
                ReplayCard(
                    kind = ReplayCardKind.LOYAL,
                    id = top.id,
                    name = top.name,
                    imageUrl = top.imageUrl,
                    ratio = top.count.toDouble() / plays,
                )
        }
        return cards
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
