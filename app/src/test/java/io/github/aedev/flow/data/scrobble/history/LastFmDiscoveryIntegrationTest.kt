/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.scrobble.history

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.ImportedTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrain
import io.github.aedev.flow.data.recommendation.music.MusicBrainDiscovery
import io.github.aedev.flow.data.recommendation.music.MusicBrainImport
import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import io.github.aedev.flow.data.recommendation.music.MusicBrainStorage
import io.github.aedev.flow.data.recommendation.music.MusicTrackHistory
import io.github.aedev.flow.data.recommendation.music.toMusicBrain
import kotlinx.serialization.json.Json
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

/**
 * Last.fm exports have no video ids and are matched through search on the device. This drives
 * synthetic Last.fm files through the production reader, dedupe, aggregation, matching and
 * detached-brain merge, then through both history discovery selectors without network or Android.
 */
class LastFmDiscoveryIntegrationTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val old = Instant.parse("2020-01-10T20:00:00Z").toEpochMilli()
    private val headerlessDate =
        DateTimeFormatter
            .ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC)

    private data class Learned(
        val brain: MusicBrain,
        val history: DedupedHistory,
        val candidates: List<SongCandidate>,
        val tracks: List<ImportedTrack>,
    )

    private fun readLastFm(vararg files: Pair<String, String>): HistoryBatch {
        val batch = HistoryBatch()
        val reader = LastFmHistoryReader(batch)
        files.forEach { (name, content) -> reader.read(name, content.toByteArray().inputStream()) }
        reader.finish()
        return batch
    }

    /** Mirrors ListeningHistoryImport.learn and findSongs without the engine, ledger or network. */
    private fun learnLastFm(
        batch: HistoryBatch,
        matches: Map<String, FoundSong?>,
        base: MusicBrain = MusicBrain(),
        earlier: ListenFingerprints = ListenFingerprints(),
        nowMs: Long = now,
    ): Learned {
        val cache = HistoryKeyCache()
        val history = HistoryDedupe.dedupe(batch.listens, earlier, OwnPlays.NONE, nowMs, cache)
        val imported = MusicBrainImport.replay(HistoryLearning.plays(history), nowMs)
        MusicBrainImport.addTracks(imported, HistoryLearning.knownTracks(history))
        for (like in batch.likes) {
            MusicBrainImport.markLiked(
                imported,
                HistoryLearning.engineArtistKey(like.artist, like.artistId),
                HistoryKeys.displayArtist(like.artist),
            )
        }
        val candidates = HistoryLearning.songCandidates(history, batch.likes, cache)
        val found = candidates.map { matches[it.title] }
        val tracks = HistoryLearning.tracks(candidates, found)
        candidates.zip(found).forEach { (candidate, song) ->
            if (song?.artistId != null && HistoryLearning.sameSong(candidate, song)) {
                val from = HistoryLearning.engineArtistKey(candidate.artist, null)
                MusicBrainImport.rekeyArtist(imported, from, song.artistId, song.artistName)
            }
        }
        MusicBrainImport.addTracks(imported, tracks)
        MusicBrainImport.mergeInto(base, imported, nowMs)
        return Learned(base, history, candidates, tracks)
    }

    private fun found(
        trackId: String,
        title: String,
        artist: String = "Favourite",
        artistId: String? = "UCfav",
    ) = FoundSong(trackId, title, artistId, artist, "thumb")

    private fun csvScrobbles(
        artist: String,
        title: String,
        stamps: List<Long>,
    ): String =
        buildString {
            appendLine("uts,utc_time,artist,artist_mbid,album,album_mbid,track,track_mbid")
            stamps.forEach { at ->
                appendLine("\"${at / 1000}\",\"ignored\",\"$artist\",\"\",\"Record\",\"\",\"$title\",\"\"")
            }
        }

    private fun jsonScrobbles(
        artist: String,
        title: String,
        stamps: List<Long>,
        extra: String? = null,
    ): String {
        val rows =
            stamps.map { at ->
                """{"artist":{"#text":"$artist"},"album":{"#text":"Record"},"name":"$title","date":{"uts":"${at / 1000}"}}"""
            } + listOfNotNull(extra)
        return rows.joinToString(prefix = """[{"track":[""", postfix = "]}]", separator = ",")
    }

    private fun jsonLoved(
        artist: String,
        title: String,
        atMs: Long,
    ): String = """{"lovedtracks":{"track":[{"artist":{"name":"$artist"},"album":"","name":"$title","date":{"uts":"${atMs / 1000}"}}]}}"""

    private fun headerlessCsv(
        artist: String,
        title: String,
        stamps: List<Long>,
    ): String =
        stamps.joinToString(separator = "") { at ->
            "$artist,Record,$title,${headerlessDate.format(Instant.ofEpochMilli(at))}\n"
        }

    @Test
    fun `Last fm CSV scrobbles keep historical timestamps into both selectors without count inflation`() {
        val stamps = (0 until 5).map { old + it * 120_000L }
        val csv = csvScrobbles("Favourite", "Old Gem", stamps + (old + 30_000L))
        val batch = readLastFm("scrobbles.csv" to csv)

        assertThat(batch.listens).hasSize(6)
        assertThat(batch.listens.all { it.source == HistorySource.LASTFM && it.videoId == null && it.artistId == null })
            .isTrue()
        assertThat(batch.likes).isEmpty()
        assertThat(batch.unreadable).isEqualTo(0)

        val matches = mapOf("Old Gem" to found("vid-old", "Old Gem"))
        val learned = learnLastFm(batch, matches)
        assertThat(learned.history.listens.map { it.atMs }).isEqualTo(stamps)
        assertThat(learned.history.known).isEqualTo(1)
        assertThat(learned.history.badDates).isEqualTo(0)
        assertThat(learned.tracks.map { it.trackId }).containsExactly("vid-old")

        val brain = learned.brain
        assertThat(brain.trackHistory.keys).containsExactly("vid-old")
        assertThat(brain.trackHistory.getValue("vid-old"))
            .isEqualTo(MusicTrackHistory(5, old, stamps.last(), 5, old))
        assertThat(brain.trackPlays.getValue("vid-old")).isEqualTo(stamps)
        assertThat(brain.trackMeta.getValue("vid-old").title).isEqualTo("Old Gem")
        assertThat(brain.trackMeta.getValue("vid-old").artistKey).isEqualTo("UCfav")
        assertThat(brain.artistAffinity.getValue("UCfav").plays).isEqualTo(5)

        val obsessions = MusicBrainDiscovery.forgottenObsessions(brain, now, 10)
        assertThat(obsessions.map { it.trackId }).containsExactly("vid-old")
        assertThat(obsessions.single().history).isEqualTo(brain.trackHistory.getValue("vid-old"))
        assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(7))).isEqualTo("vid-old")

        val prints = ListenFingerprints().plus(learned.history.keys, learned.history.listens)
        val repeated = learnLastFm(batch, matches, base = brain, earlier = prints)
        assertThat(repeated.history.listens).isEmpty()
        assertThat(repeated.history.known).isEqualTo(6)
        assertThat(brain.trackHistory.getValue("vid-old").plays).isEqualTo(5)
        assertThat(brain.totalPlays).isEqualTo(5)
    }

    @Test
    fun `Last fm JSON scrobbles, JSON loved tracks and headerless CSV keep exact times and loved stays out of plays`() {
        val jsonStamps = (0 until 4).map { old + 40 * day + it * 120_000L }
        val headerlessStamps = (0 until 4).map { old + 200 * day + it * 120_000L }
        val likedAt = old + 10 * day
        val nowPlaying =
            """{"artist":{"#text":"Favourite"},"album":{"#text":"Record"},"name":"Now Playing","@attr":{"nowplaying":"true"}}"""
        val batch =
            readLastFm(
                "scrobbles.json" to jsonScrobbles("Favourite", "Old Gem", jsonStamps, nowPlaying),
                "loved.json" to jsonLoved("Favourite", "Loved Gem", likedAt),
                "old-export.csv" to headerlessCsv("Second Artist", "Other Gem", headerlessStamps),
            )

        assertThat(batch.listens).hasSize(8)
        assertThat(batch.listens.all { it.source == HistorySource.LASTFM && it.videoId == null }).isTrue()
        assertThat(batch.listens.filter { it.title == "Old Gem" }.map { it.atMs }).isEqualTo(jsonStamps)
        assertThat(batch.listens.filter { it.title == "Other Gem" }.map { it.atMs }).isEqualTo(headerlessStamps)
        assertThat(batch.likes.single().source).isEqualTo(HistorySource.LASTFM)
        assertThat(batch.likes.single().title).isEqualTo("Loved Gem")
        assertThat(batch.likes.single().atMs).isEqualTo(likedAt)
        assertThat(batch.unreadable).isEqualTo(0)

        val learned =
            learnLastFm(
                batch,
                mapOf(
                    "Old Gem" to found("vid-old", "Old Gem"),
                    "Loved Gem" to found("vid-loved", "Loved Gem"),
                    "Other Gem" to found("vid-other", "Other Gem", artist = "Second Artist", artistId = "UCsecond"),
                ),
            )
        val brain = learned.brain
        assertThat(brain.trackHistory.keys).containsExactly("vid-old", "vid-other")
        assertThat(brain.trackMeta.keys).containsExactly("vid-old", "vid-other")
        assertThat(brain.trackPlays.keys).containsExactly("vid-old", "vid-other")
        assertThat(brain.trackHistory.getValue("vid-old").plays).isEqualTo(4)
        assertThat(brain.trackHistory.getValue("vid-old").lastPlayedMs).isEqualTo(jsonStamps.last())
        assertThat(brain.trackHistory.getValue("vid-other").plays).isEqualTo(4)
        assertThat(brain.trackHistory.getValue("vid-other").lastPlayedMs).isEqualTo(headerlessStamps.last())
        assertThat(brain.artistAffinity.getValue("UCfav").plays).isEqualTo(4)
        assertThat(brain.artistAffinity.getValue("UCfav").liked).isTrue()
        assertThat(brain.artistAffinity.getValue("UCsecond").plays).isEqualTo(4)

        assertThat(MusicBrainDiscovery.forgottenObsessions(brain, now, 10).map { it.trackId })
            .containsExactly("vid-old", "vid-other")
        assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(4)))
            .isIn(listOf("vid-old", "vid-other"))
    }

    @Test
    fun `Last fm top artist payloads are not listening history and invent no tracks`() {
        val batch =
            readLastFm(
                "top_artists.json" to
                    """{"topartists":{"artist":[{"name":"Favourite","playcount":"100","@attr":{"rank":"1"}}]}}""",
            )

        assertThat(batch.listens).isEmpty()
        assertThat(batch.likes).isEmpty()
        assertThat(batch.unreadable).isEqualTo(1)

        val brain = learnLastFm(batch, emptyMap()).brain
        assertThat(brain.trackHistory).isEmpty()
        assertThat(brain.trackMeta).isEmpty()
        assertThat(MusicBrainDiscovery.forgottenObsessions(brain, now, 10)).isEmpty()
        assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(1))).isNull()
    }

    @Test
    fun `same top artists with different historic Last fm tracks select different tracks`() {
        val stamps = (0 until 5).map { old + 150 * day + it * 120_000L }
        val a =
            learnLastFm(
                readLastFm("a.csv" to csvScrobbles("Favourite", "Historic A", stamps)),
                mapOf("Historic A" to found("vid-a", "Historic A")),
            )
        val b =
            learnLastFm(
                readLastFm("b.csv" to csvScrobbles("Favourite", "Historic B", stamps)),
                mapOf("Historic B" to found("vid-b", "Historic B")),
            )

        assertThat(a.brain.topArtists(5)).isEqualTo(b.brain.topArtists(5))
        assertThat(
            a.brain.artistAffinity
                .getValue("UCfav")
                .plays,
        ).isEqualTo(5)
        assertThat(
            b.brain.artistAffinity
                .getValue("UCfav")
                .plays,
        ).isEqualTo(5)
        assertThat(MusicBrainDiscovery.forgottenObsessions(a.brain, now, 10).map { it.trackId })
            .containsExactly("vid-a")
        assertThat(MusicBrainDiscovery.forgottenObsessions(b.brain, now, 10).map { it.trackId })
            .containsExactly("vid-b")
        assertThat(MusicBrainDiscovery.surprisePick(a.brain, now, emptySet(), Random(3))).isEqualTo("vid-a")
        assertThat(MusicBrainDiscovery.surprisePick(b.brain, now, emptySet(), Random(3))).isEqualTo("vid-b")
    }

    @Test
    fun `unmatched Last fm candidates add no fake ids and do not inflate a matched track`() {
        val ghostStamps = (0 until 5).map { old + 100 * day + it * 120_000L }
        val mismatchStamps = (0 until 3).map { old + 100 * day + it * 120_000L }
        val oldStamps = (0 until 4).map { old + 300 * day + it * 120_000L }
        val batch =
            readLastFm(
                "ghost.csv" to csvScrobbles("Favourite", "Ghost Song", ghostStamps),
                "mismatch.csv" to csvScrobbles("Favourite", "Mismatch Song", mismatchStamps),
                "old.csv" to csvScrobbles("Favourite", "Old Gem", oldStamps),
            )

        val learned =
            learnLastFm(
                batch,
                mapOf(
                    "Ghost Song" to null,
                    "Mismatch Song" to found("vid-wrong", "Different Title"),
                    "Old Gem" to found("vid-old", "Old Gem"),
                ),
            )
        val brain = learned.brain

        assertThat(learned.tracks.map { it.trackId }).containsExactly("vid-old")
        assertThat(brain.trackHistory.keys).containsExactly("vid-old")
        assertThat(brain.trackMeta.keys).containsExactly("vid-old")
        assertThat(brain.trackPlays.keys).containsExactly("vid-old")
        assertThat(brain.trackHistory.getValue("vid-old").plays).isEqualTo(4)
        assertThat(brain.trackPlays.getValue("vid-old")).hasSize(4)
        assertThat(brain.artistAffinity.getValue("UCfav").plays).isEqualTo(12)
        assertThat(MusicBrainDiscovery.forgottenObsessions(brain, now, 10).map { it.trackId })
            .containsExactly("vid-old")
        assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(2))).isEqualTo("vid-old")
    }

    @Test
    fun `recent Last fm plays stay out of forgotten obsessions and the fresh surprise pool`() {
        val oldStamps = (0 until 5).map { old + 50 * day + it * 120_000L }
        val recentStamps = (0 until 6).map { now - day + it * 120_000L }
        val recentMatches = mapOf("Recent Spin" to found("vid-recent", "Recent Spin"))
        val learned =
            learnLastFm(
                readLastFm(
                    "old.csv" to csvScrobbles("Favourite", "Old Gem", oldStamps),
                    "recent.csv" to csvScrobbles("Favourite", "Recent Spin", recentStamps),
                ),
                mapOf("Old Gem" to found("vid-old", "Old Gem")) + recentMatches,
            )
        val brain = learned.brain

        assertThat(brain.trackHistory.getValue("vid-old").plays).isEqualTo(5)
        assertThat(brain.trackHistory.getValue("vid-recent").plays).isEqualTo(6)
        assertThat(brain.trackHistory.getValue("vid-recent").lastPlayedMs).isEqualTo(recentStamps.last())
        assertThat(MusicBrainDiscovery.forgottenObsessions(brain, now, 10).map { it.trackId })
            .containsExactly("vid-old")
        for (seed in 1..6) {
            assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(seed))).isEqualTo("vid-old")
        }

        val recentOnly =
            learnLastFm(
                readLastFm("recent.csv" to csvScrobbles("Favourite", "Recent Spin", recentStamps)),
                recentMatches,
            ).brain
        assertThat(MusicBrainDiscovery.forgottenObsessions(recentOnly, now, 10)).isEmpty()
        assertThat(MusicBrainDiscovery.surprisePick(recentOnly, now, emptySet(), Random(1))).isEqualTo("vid-recent")
    }

    @Test
    fun `pre feature Last fm brain without track history keeps ring fallback for both selectors`() {
        val stamps = (0 until MusicBrainParams.TRACK_RING).map { old + it * 120_000L }
        val legacyJson =
            """
            {
              "schemaVersion": ${MusicBrainParams.SCHEMA_VERSION},
              "artistAffinity": {
                "UCfav": {"plays": 25, "score": 0.9, "lastPlayed": ${stamps.last()}, "liked": false, "display": "Favourite"}
              },
              "trackPlays": {"vid-old": [${stamps.joinToString(",")}]},
              "trackMeta": {
                "vid-old": {"title": "Old Gem", "artist": "Favourite", "artistKey": "UCfav", "thumbnail": "thumb"}
              },
              "totalPlays": 25
            }
            """.trimIndent()
        val brain =
            Json { ignoreUnknownKeys = true }
                .decodeFromString<MusicBrainStorage.SerializableMusicBrain>(legacyJson)
                .toMusicBrain()

        assertThat(brain.trackHistory).isEmpty()
        assertThat(brain.artistAffinity.getValue("UCfav").plays).isEqualTo(25)
        val history = MusicBrainDiscovery.historyOf(brain, "vid-old")
        assertThat(history)
            .isEqualTo(
                MusicTrackHistory(
                    plays = MusicBrainParams.TRACK_RING,
                    firstPlayedMs = old,
                    lastPlayedMs = stamps.last(),
                    burstPlays = MusicBrainParams.TRACK_RING,
                    burstStartMs = old,
                ),
            )
        val obsessions = MusicBrainDiscovery.forgottenObsessions(brain, now, 10)
        assertThat(obsessions.map { it.trackId }).containsExactly("vid-old")
        assertThat(obsessions.single().history).isEqualTo(history)
        assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(5))).isEqualTo("vid-old")
    }
}
