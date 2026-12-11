package io.github.aedev.flow.data.stats.replay

import io.github.aedev.flow.data.local.entity.RecognitionHistoryEntity
import io.github.aedev.flow.data.recommendation.music.MusicStatsStorage
import io.github.aedev.flow.data.recommendation.music.MusicTasteProfile
import io.github.aedev.flow.data.stats.RecapAggregates

/** Copying functions from the app's source types into the Android-free replay models. */

internal fun MusicStatsStorage.SerializableStats.toReplayMonths(): Map<String, ReplayMonth> =
    months.mapValues { (_, month) ->
        ReplayMonth(
            plays = month.plays,
            sessions = month.sessions,
            listenedMs = month.listenedMs,
            artistPlays = month.artistPlays,
            artistNames = month.artistNames,
            trackPlays = month.trackPlays,
            trackTitles = month.trackTitles,
            genrePlays = month.genrePlays,
            discoveredArtists = month.discoveredArtists.toSet(),
            dayPlays = month.dayPlays,
            hourPlays = month.hourPlays,
            dayMs = RecapAggregates.musicDayMs(month),
            trackArt = month.trackArt,
            artistArt = month.artistArt,
            trackArtists = month.trackArtists,
            trackSongs = month.trackSongs,
        )
    }

internal fun MusicTasteProfile.toReplayTaste(): ReplayTaste =
    ReplayTaste(
        artists =
            topArtists.map { artist ->
                ReplayAffinity(key = artist.key, name = artist.name, score = artist.score, plays = artist.plays)
            },
        genres =
            topGenres.map { (name, score) ->
                ReplayAffinity(key = name, name = name, score = score)
            },
        timeOfDay =
            timeOfDay.mapNotNull { bucket ->
                ReplayTimeBucket.fromWire(bucket.bucket.wireName)?.let { slot ->
                    ReplayTimeBucketCount(bucket = slot, plays = bucket.plays, topGenres = bucket.topGenres)
                }
            },
        maturity =
            when (maturity) {
                "cold_start" -> ReplayMaturity.COLD
                "warming" -> ReplayMaturity.WARMING
                else -> ReplayMaturity.MATURE
            },
        totalPlays = totalPlays,
        discoveryAppetite = discoveryAppetite,
    )

internal fun RecognitionHistoryEntity.toReplayListen(): ReplayListen =
    ReplayListen(
        artist = artist,
        title = title,
        atMs = recognizedAt,
        videoId = youtubeVideoId.orEmpty(),
    )
