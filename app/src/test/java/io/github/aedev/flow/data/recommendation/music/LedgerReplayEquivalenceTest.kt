package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.local.entity.ImportedListenEntity
import io.github.aedev.flow.data.scrobble.history.ImportOperationPayload
import io.github.aedev.flow.data.scrobble.history.ImportPlayPayload
import io.github.aedev.flow.data.scrobble.history.ImportStepPayload
import io.github.aedev.flow.data.scrobble.history.ImportTrackPayload
import org.junit.Test

/**
 * ULTRA-044 golden equivalence (Astra §3): the generation writer's replay must reproduce live
 * import learning exactly by running the same detached-brain reducer and merge, including old
 * listen age weighting, overlapping merges, likes, alias rekeys and track metadata.
 */
class LedgerReplayEquivalenceTest {
    private val now = 1_800_000_000_000L
    private val oldAt = now - 500L * 86_400_000L
    private val recentAt = now - 3L * 86_400_000L

    private fun play(
        artist: String,
        artistKey: String = "name:${artist.lowercase()}",
        atMs: Long,
        percent: Double = 0.6,
        trackId: String = "",
        title: String = "",
    ) = ImportPlayPayload(
        artistKey = artistKey,
        artistDisplay = artist,
        atMs = atMs,
        percent = percent,
        trackId = trackId,
        title = title,
    )

    private fun payloadA() =
        ImportOperationPayload(
            replayNowMs = now,
            mergeNowMs = now + 1_000L,
            listens = listOf(play("Alpha", atMs = oldAt), play("Alpha", atMs = oldAt + 600_000L)),
            steps =
                listOf(
                    ImportStepPayload(kind = ImportStepPayload.KIND_LIKE, artistKey = "name:alpha", display = "Alpha"),
                    ImportStepPayload(kind = ImportStepPayload.KIND_REKEY, from = "name:alpha", to = "UCalpha", display = "Alpha"),
                    ImportStepPayload(
                        kind = ImportStepPayload.KIND_TRACKS,
                        tracks =
                            listOf(
                                ImportTrackPayload(
                                    trackId = "v1",
                                    title = "Song One",
                                    artistKey = "UCalpha",
                                    artistDisplay = "Alpha",
                                    thumbnail = "thumb",
                                    stamps = listOf(oldAt, oldAt + 600_000L),
                                ),
                            ),
                    ),
                ),
        )

    private fun payloadB() =
        ImportOperationPayload(
            replayNowMs = now + 5_000L,
            mergeNowMs = now + 6_000L,
            listens = listOf(play("Alpha", atMs = oldAt), play("Beta", atMs = recentAt)),
            steps =
                listOf(
                    ImportStepPayload(kind = ImportStepPayload.KIND_LIKE, artistKey = "name:beta", display = "Beta"),
                    ImportStepPayload(kind = ImportStepPayload.KIND_REKEY, from = "name:beta", to = "UCbeta", display = "Beta"),
                ),
        )

    private fun payloadC() =
        ImportOperationPayload(
            replayNowMs = now + 9_000L,
            mergeNowMs = now + 10_000L,
            listens = emptyList(),
            steps = listOf(ImportStepPayload(kind = ImportStepPayload.KIND_LIKE, artistKey = "name:gamma", display = "Gamma")),
        )

    /** Independent transcription of ListeningHistoryImport.learn's reducer calls. */
    private fun liveLearn(
        base: MusicBrain,
        payload: ImportOperationPayload,
    ) {
        val detached =
            MusicBrainImport.replay(
                payload.listens.map {
                    ImportedPlay(
                        artistKey = it.artistKey,
                        artistDisplay = it.artistDisplay,
                        atMs = it.atMs,
                        percent = it.percent,
                        trackId = it.trackId,
                        title = it.title,
                        thumbnail = it.thumbnail,
                    )
                },
                payload.replayNowMs,
            )
        for (step in payload.steps) {
            when (step.kind) {
                ImportStepPayload.KIND_LIKE -> {
                    MusicBrainImport.markLiked(detached, step.artistKey.orEmpty(), step.display.orEmpty())
                }

                ImportStepPayload.KIND_REKEY -> {
                    MusicBrainImport.rekeyArtist(detached, step.from.orEmpty(), step.to.orEmpty(), step.display.orEmpty())
                }

                ImportStepPayload.KIND_TRACKS -> {
                    MusicBrainImport.addTracks(
                        detached,
                        step.tracks.map {
                            ImportedTrack(it.trackId, it.title, it.artistKey, it.artistDisplay, it.thumbnail, it.stamps)
                        },
                    )
                }
            }
        }
        MusicBrainImport.mergeInto(base, detached, payload.mergeNowMs)
    }

    private fun baseWithNativePlay(): MusicBrain {
        val base = MusicBrain()
        val crossed = MusicBrainLearn.newlyCrossed(0.0, 1.0)
        MusicBrainLearn.applyMusicSignal(
            base,
            MusicSignal(
                trackId = "native1",
                artistKey = "UCnative",
                artistDisplay = "Native Artist",
                percentPlayed = 1.0,
                title = "Native Song",
            ),
            crossed,
            now - 2L * 86_400_000L,
            coArtist = null,
        )
        return base
    }

    @Test
    fun `no-op import replay reproduces live learning exactly`() {
        val payloads = listOf(payloadA(), payloadB(), payloadC())

        val live = baseWithNativePlay()
        for (payload in payloads) liveLearn(live, payload)

        val replay = LedgerReplay.replayImports(baseWithNativePlay(), payloads)

        assertThat(canonical(replay)).isEqualTo(canonical(live))
        assertThat(replay.totalPlays).isEqualTo(live.totalPlays)
    }

    @Test
    fun `removing batch B replays A and C exactly like a clean run without B`() {
        val a = payloadA()
        val b = payloadB()
        val c = payloadC()

        val liveWithB = baseWithNativePlay()
        liveLearn(liveWithB, a)
        liveLearn(liveWithB, b)
        liveLearn(liveWithB, c)

        val cleanWithoutB = baseWithNativePlay()
        liveLearn(cleanWithoutB, a)
        liveLearn(cleanWithoutB, c)

        val rebuilt = LedgerReplay.replayImports(baseWithNativePlay(), listOf(a, c))

        assertThat(canonical(rebuilt)).isEqualTo(canonical(cleanWithoutB))
        assertThat(canonical(liveWithB)).isNotEqualTo(canonical(cleanWithoutB))
    }

    @Test
    fun `replayLedger interleaves native events and import operations in apply order`() {
        val a = payloadA()
        val b = payloadB()
        val native1At = now - 2L * MusicBrainParams.SESSION_GAP_MS
        val native2At = now + 20L * MusicBrainParams.SESSION_GAP_MS
        val native1 =
            ImportedListenEntity(
                id = 1,
                batchId = NativeListenLedger.NATIVE_BATCH,
                source = NativeListenLedger.NATIVE_SOURCE,
                kind = NativeListenLedger.KIND_LISTEN,
                artist = "Native One",
                title = "First",
                atMs = native1At,
                videoId = "n1",
                artistKey = "UCnative1",
                pctPermille = 1000,
            )
        val native2 =
            native1.copy(
                id = 4,
                artist = "Native Two",
                title = "Second",
                atMs = native2At,
                videoId = "n2",
                artistKey = "UCnative2",
            )
        val aRows =
            listOf(
                importedRow(2, "batch-a", "Alpha", "Song One", oldAt),
                importedRow(3, "batch-a", "Alpha", "Song One", oldAt + 600_000L),
            )
        val bRows = listOf(importedRow(5, "batch-b", "Beta", "Song B", recentAt))
        val events = (aRows + bRows + listOf(native1, native2)).sortedBy { it.id }
        val operations =
            listOf(
                operation("batch-a", 1, a),
                operation("batch-b", 2, b),
            )

        val expected = baseWithNativePlay()
        applyNativeDirect(expected, native1)
        liveLearn(expected, a)
        applyNativeDirect(expected, native2)
        liveLearn(expected, b)

        val replay = LedgerReplay.replayLedger(baseWithNativePlay(), events, operations)

        assertThat(canonical(replay)).isEqualTo(canonical(expected))
    }

    @Test
    fun `replayLedger fails closed on missing or unsupported payloads`() {
        val event = importedRow(1, "batch-a", "Alpha", "Song One", oldAt)

        val missing = runCatching { LedgerReplay.replayLedger(MusicBrain(), listOf(event), emptyList()) }
        assertThat(missing.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)

        val unsupported =
            operation(
                "batch-a",
                1,
                payloadA(),
            ).copy(payloadJson = """{"version":99,"replayNowMs":1,"mergeNowMs":1,"listens":[]}""")
        val bad = runCatching { LedgerReplay.replayLedger(MusicBrain(), listOf(event), listOf(unsupported)) }
        assertThat(bad.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `payload codec round trips and rejects unknown versions`() {
        val payload = payloadA()
        val encoded = payload.encode()

        assertThat(ImportOperationPayload.decode(encoded)).isEqualTo(payload)
        assertThat(ImportOperationPayload.decode("not json")).isNull()
        assertThat(ImportOperationPayload.decode(encoded.replace("\"version\":1", "\"version\":2"))).isNull()
    }

    private fun importedRow(
        id: Long,
        batchId: String,
        artist: String,
        title: String,
        atMs: Long,
    ) = ImportedListenEntity(
        id = id,
        batchId = batchId,
        source = "LASTFM",
        kind = "LISTEN",
        artist = artist,
        title = title,
        atMs = atMs,
        pctPermille = (MusicBrainParams.BACKFILL_UNKNOWN_PROGRESS * 1000).toInt(),
    )

    private fun operation(
        batchId: String,
        sequence: Long,
        payload: ImportOperationPayload,
    ) = ImportLedgerOperationEntity(
        batchId = batchId,
        sequence = sequence,
        schemaVersion = ImportOperationPayload.CURRENT_VERSION,
        replayNowMs = payload.replayNowMs,
        mergeNowMs = payload.mergeNowMs,
        payloadJson = payload.encode(),
        committedAtMs = payload.mergeNowMs,
    )

    private fun applyNativeDirect(
        brain: MusicBrain,
        event: ImportedListenEntity,
    ) {
        val pct = event.pctPermille / 1000.0
        val crossed = MusicBrainLearn.newlyCrossed(0.0, pct)
        MusicBrainLearn.applyMusicSignal(
            brain,
            MusicSignal(
                trackId = event.videoId.orEmpty(),
                artistKey = event.artistKey.orEmpty(),
                artistDisplay = event.artist,
                percentPlayed = pct,
                title = event.title,
            ),
            crossed,
            event.atMs,
            coArtist = null,
        )
    }

    /** Exact semantic state with doubles as raw bits so any drift fails the comparison. */
    private fun canonical(brain: MusicBrain): String =
        buildString {
            append("totalPlays=").append(brain.totalPlays).append('\n')
            append("schema=").append(brain.schemaVersion).append('\n')
            append("appetite=").append(brain.discoveryAppetite.toRawBits()).append('\n')
            append("blend=")
                .append(brain.blendDiscovery.toRawBits())
                .append(',')
                .append(brain.blendWild.toRawBits())
                .append('\n')
            append("lastDecay=").append(brain.lastRotationDecay).append('\n')
            append("backfilled=").append(brain.backfilled).append('\n')
            brain.artistAffinity.toSortedMap().forEach { (key, value) ->
                append("artist|")
                    .append(key)
                    .append('|')
                    .append(value.plays)
                    .append('|')
                    .append(value.score.toRawBits())
                    .append('|')
                    .append(value.lastPlayed)
                    .append('|')
                    .append(value.liked)
                    .append('|')
                    .append(value.display)
                    .append('\n')
            }
            brain.genreAffinity.toSortedMap().forEach { (key, value) ->
                append("genre|")
                    .append(key)
                    .append('|')
                    .append(value.toRawBits())
                    .append('\n')
            }
            brain.trackPlays.toSortedMap().forEach { (key, value) ->
                append("trackPlays|")
                    .append(key)
                    .append('|')
                    .append(value.joinToString(","))
                    .append('\n')
            }
            brain.trackMeta.toSortedMap().forEach { (key, value) ->
                append("trackMeta|")
                    .append(key)
                    .append('|')
                    .append(value.title)
                    .append('|')
                    .append(value.artist)
                    .append('|')
                    .append(value.artistKey)
                    .append('|')
                    .append(value.thumbnail)
                    .append('|')
                    .append(value.album)
                    .append('|')
                    .append(value.albumId)
                    .append('|')
                    .append(value.year)
                    .append('\n')
            }
            brain.recentRotation.toSortedMap().forEach { (key, value) ->
                append("rotation|")
                    .append(key)
                    .append('|')
                    .append(value.toRawBits())
                    .append('\n')
            }
            brain.artistCooc.toSortedMap().forEach { (key, value) ->
                append("artistCooc|")
                    .append(key)
                    .append('|')
                    .append(value.toRawBits())
                    .append('\n')
            }
            brain.artistRelated.toSortedMap().forEach { (key, value) ->
                append("related|")
                    .append(key)
                    .append('|')
                    .append(value.joinToString(","))
                    .append('\n')
            }
            brain.trackCooc.toSortedMap().forEach { (key, value) ->
                append("trackCooc|")
                    .append(key)
                    .append('|')
                    .append(value.toRawBits())
                    .append('\n')
            }
            brain.trackTransitions.toSortedMap().forEach { (key, value) ->
                append("transition|")
                    .append(key)
                    .append('|')
                    .append(value.toRawBits())
                    .append('\n')
            }
            brain.albumAffinity.toSortedMap().forEach { (key, value) ->
                append("album|")
                    .append(key)
                    .append('|')
                    .append(value.toRawBits())
                    .append('\n')
            }
            brain.restedTracks.toSortedMap().forEach { (key, value) ->
                append("rested|")
                    .append(key)
                    .append('|')
                    .append(value)
                    .append('\n')
            }
            brain.artistSkipEvents.toSortedMap().forEach { (key, value) ->
                append("skip|")
                    .append(key)
                    .append('|')
                    .append(value.joinToString(","))
                    .append('\n')
            }
            brain.laneMiss.toSortedMap().forEach { (key, value) ->
                append("laneMiss|")
                    .append(key)
                    .append('|')
                    .append(value.toRawBits())
                    .append('\n')
            }
            brain.timeBuckets.toSortedMap().forEach { (bucket, values) ->
                append("bucket|").append(bucket.name).append('|')
                values.toSortedMap().forEach { (key, value) -> append(key).append('=').append(value.toRawBits()).append(';') }
                append('\n')
            }
            append("seen=").append(brain.seenArtists.sorted().joinToString(",")).append('\n')
            append(
                "disliked=",
            ).append(
                brain.dislikedArtists
                    .toSortedMap()
                    .entries
                    .joinToString(",") { "${it.key}=${it.value}" },
            ).append('\n')
            append("blocked=").append(brain.blockedArtists.sorted().joinToString(",")).append('\n')
        }
}
