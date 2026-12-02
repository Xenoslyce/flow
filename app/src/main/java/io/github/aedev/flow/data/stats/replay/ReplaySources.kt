package io.github.aedev.flow.data.stats.replay

import io.github.aedev.flow.data.local.entity.RecognitionHistoryEntity
import io.github.aedev.flow.data.recommendation.music.MusicStatsStorage
import io.github.aedev.flow.data.recommendation.music.MusicTasteProfile
import io.github.aedev.flow.data.scrobble.ScrobbleEntry
import io.github.aedev.flow.data.scrobble.history.HistorySource
import io.github.aedev.flow.data.scrobble.history.ImportedListen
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
        source = ReplayListenSource.RECOGNITION,
        videoId = youtubeVideoId.orEmpty(),
    )

internal fun ImportedListen.toReplayListen(): ReplayListen =
    ReplayListen(
        artist = artist,
        title = title,
        atMs = atMs,
        source =
            when (source) {
                HistorySource.LASTFM -> ReplayListenSource.LASTFM
                HistorySource.YOUTUBE_MUSIC -> ReplayListenSource.YOUTUBE_MUSIC
            },
        videoId = videoId.orEmpty(),
        artistId = artistId.orEmpty(),
    )

internal fun ScrobbleEntry.toReplayListen(): ReplayListen =
    ReplayListen(
        artist = artist,
        title = title,
        atMs = timestampSec * 1_000L,
        source = ReplayListenSource.SCROBBLE,
        videoId = videoId,
    )
