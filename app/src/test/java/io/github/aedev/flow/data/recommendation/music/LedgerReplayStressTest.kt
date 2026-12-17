package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.local.entity.ImportedListenEntity
import io.github.aedev.flow.data.scrobble.history.ImportOperationPayload
import io.github.aedev.flow.data.scrobble.history.ImportPlayPayload
import org.junit.Test

/**
 * Local ULTRA-044 synthetic stress verification (2026-12-17): deterministic duplicate import
 * batches, duplicate ledger rows for one batch, overlapping native events, and an out-of-order
 * native session boundaries. Metrics are wall time and approximate heap delta.
 */
class LedgerReplayStressTest {
    private val now = 1_800_000_000_000L

    private fun play(
        artist: String,
        artistKey: String,
        atMs: Long,
        trackId: String,
        percent: Double = 0.6,
    ) = ImportPlayPayload(
        artistKey = artistKey,
        artistDisplay = artist,
        atMs = atMs,
        percent = percent,
        trackId = trackId,
        title = "Song $trackId",
    )

    private fun payload(
        index: Int,
        listens: List<ImportPlayPayload>,
    ) = ImportOperationPayload(
        replayNowMs = now + index * 500L,
        mergeNowMs = now + index * 1_000L,
        listens = listens,
    )

    private fun operation(
        batchId: String,
        payload: ImportOperationPayload,
        sequence: Long = 1L,
    ) = ImportLedgerOperationEntity(
        batchId = batchId,
        sequence = sequence,
        schemaVersion = ImportOperationPayload.CURRENT_VERSION,
        replayNowMs = payload.replayNowMs,
        mergeNowMs = payload.mergeNowMs,
        payloadJson = payload.encode(),
        committedAtMs = payload.mergeNowMs,
    )

    private fun nativeListen(
        id: Long,
        artist: String,
        artistKey: String,
        trackId: String,
        atMs: Long,
    ) = ImportedListenEntity(
        id = id,
        batchId = NativeListenLedger.NATIVE_BATCH,
        source = NativeListenLedger.NATIVE_SOURCE,
        kind = NativeListenLedger.KIND_LISTEN,
        artist = artist,
        title = "Song $trackId",
        atMs = atMs,
        videoId = trackId,
        artistKey = artistKey,
        pctPermille = 1000,
    )

    private fun directImports(
        base: MusicBrain,
        payloads: List<ImportOperationPayload>,
    ): MusicBrain {
        for (payload in payloads) {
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
            MusicBrainImport.mergeInto(base, detached, payload.mergeNowMs)
        }
        return base
    }

    private fun summary(brain: MusicBrain): String =
        "total=${brain.totalPlays};artists=${brain.artistAffinity.toSortedMap().entries.joinToString(
            ",",
        ) { "${it.key}=${it.value.plays}/${it.value.score.toRawBits()}/${it.value.lastPlayed}/${it.value.liked}" }};" +
            "tracks=${brain.trackPlays.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value.size}" }};" +
            "cooc=${brain.artistCooc.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value.toRawBits()}" }};" +
            "transitions=${brain.trackTransitions.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value.toRawBits()}" }};" +
            "rotation=${brain.recentRotation.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value.toRawBits()}" }}"

    private inline fun measured(
        label: String,
        block: () -> Unit,
    ) {
        System.gc()
        val heapBefore = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        val started = System.nanoTime()
        block()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
        System.gc()
        val heapAfter = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        println("STRESS[$label] elapsedMs=${"%.2f".format(elapsedMs)} heapDeltaBytes=${heapAfter - heapBefore}")
    }

    @Test
    fun `duplicate and overlapping import batches replay deterministically with measured counts`() {
        val batches = 200
        val listensPerBatch = 500
        val payloads =
            List(batches) { b ->
                payload(
                    b,
                    List(listensPerBatch) { i ->
                        val k = b * listensPerBatch + i
                        // Deliberate duplicates: only 12 artists, 30 tracks and a 120-entry time cycle.
                        play(
                            artist = "Artist ${k % 12}",
                            artistKey = "UCa${k % 12}",
                            atMs = now - (k % 120) * 86_400_000L,
                            trackId = "v${k % 30}",
                        )
                    },
                )
            }
        assertThat(payloads.flatMap { it.listens }).hasSize(batches * listensPerBatch)

        lateinit var replayed: MusicBrain
        lateinit var direct: MusicBrain
        measured("dup-imports-batches=$batches-listens=${batches * listensPerBatch}") {
            replayed = LedgerReplay.replayImports(MusicBrain(), payloads)
            direct = directImports(MusicBrain(), payloads)
        }
        val first = summary(replayed)
        val second = summary(LedgerReplay.replayImports(MusicBrain(), payloads))
        println("STRESS[dup-imports-state] $first")

        assertThat(first).isEqualTo(summary(direct))
        assertThat(second).isEqualTo(first)
        assertThat(replayed.totalPlays).isGreaterThan(0)
        assertThat(replayed.artistAffinity.keys).containsExactlyElementsIn((0 until 12).map { "UCa$it" })
        assertThat(replayed.trackPlays.keys).containsExactlyElementsIn((0 until 30).map { "v$it" })
    }

    @Test
    fun `duplicate ledger rows for one batch apply that import operation once`() {
        val payload = payload(1, listOf(play("Artist", "UCa", now - 1_000L, "v1"), play("Artist", "UCa", now - 2_000L, "v2")))
        val operations = listOf(operation("dup-batch", payload))
        val single =
            listOf(
                ImportedListenEntity(
                    id = 1,
                    batchId = "dup-batch",
                    source = "LASTFM",
                    kind = "LISTEN",
                    artist = "Artist",
                    title = "Song v1",
                    atMs = now,
                    pctPermille = 600,
                ),
            )
        val rows = 20_000
        val duplicateRows =
            List(rows) { index ->
                single.single().copy(id = index + 1L, title = "row $index")
            }

        lateinit var once: MusicBrain
        lateinit var many: MusicBrain
        measured("dup-ledger-rows=$rows") {
            once = LedgerReplay.replayLedger(MusicBrain(), single, operations)
            many = LedgerReplay.replayLedger(MusicBrain(), duplicateRows, operations)
        }
        println("STRESS[dup-ledger-state] once=${summary(once)} many=${summary(many)}")

        assertThat(summary(many)).isEqualTo(summary(once))
        assertThat(many.totalPlays).isEqualTo(once.totalPlays)
        assertThat(many.artistAffinity["UCa"]?.plays).isEqualTo(once.artistAffinity["UCa"]?.plays)
    }

    @Test
    fun `overlapping native events and imports replay deterministically with measured counts`() {
        val events = ArrayList<ImportedListenEntity>()
        var id = 1L
        repeat(2_000) { i ->
            events += nativeListen(id++, "A${i % 8}", "UCa${i % 8}", "t${i % 12}", now + i * 10_000L)
        }
        val payload = payload(7, List(1_000) { i -> play("Imp ${i % 5}", "UCi${i % 5}", now - (i % 90) * 86_400_000L, "ti${i % 10}") })
        val importRows =
            List(50) { i ->
                ImportedListenEntity(
                    id = id + i,
                    batchId = "overlap-batch",
                    source = "LASTFM",
                    kind = "LISTEN",
                    artist = "Imp",
                    title = "Imported",
                    atMs =
                        now - i * 1_000L,
                    pctPermille = 600,
                )
            }
        id += 50
        events += importRows
        repeat(2_000) { i ->
            events += nativeListen(id++, "A${(i + 3) % 8}", "UCa${(i + 3) % 8}", "t${(i + 5) % 12}", now + (2_000 + i) * 10_000L)
        }
        val operations = listOf(operation("overlap-batch", payload, sequence = 1L))

        lateinit var replayed: MusicBrain
        measured("overlap-events=${events.size}-import-listens=${payload.listens.size}") {
            replayed = LedgerReplay.replayLedger(MusicBrain(), events, operations)
        }
        val first = summary(replayed)
        val second = summary(LedgerReplay.replayLedger(MusicBrain(), events, operations))
        println("STRESS[overlap-state] $first")

        assertThat(second).isEqualTo(first)
        assertThat(replayed.totalPlays).isGreaterThan(0)
        assertThat(replayed.trackPlays.keys).containsAtLeast("t0", "t11", "ti0")
    }

    @Test
    fun `older native event replayed after newer one does not invent co-occurrence`() {
        val newer = nativeListen(1, "Newer Artist", "UCnewer", "newer-track", now)
        val older = nativeListen(2, "Older Artist", "UColder", "older-track", now - 60_000_000L)

        val brain = LedgerReplay.replayLedger(MusicBrain(), listOf(newer, older), emptyList())

        println(
            "STRESS[out-of-order-native] plays=${brain.totalPlays} artistCooc=${brain.artistCooc} " +
                "trackCooc=${brain.trackCooc} transitions=${brain.trackTransitions}",
        )
        assertThat(brain.totalPlays).isEqualTo(2)
        assertThat(brain.artistCooc).isEmpty()
        assertThat(brain.trackCooc).isEmpty()
        assertThat(brain.trackTransitions).isEmpty()
    }

    @Test
    fun `negative one millisecond gap does not link sessions`() {
        val later = nativeListen(1, "Later Artist", "UClater", "later-track", now)
        val oneMsOlder = nativeListen(2, "Earlier Artist", "UCearlier", "earlier-track", now - 1L)

        val brain = LedgerReplay.replayLedger(MusicBrain(), listOf(later, oneMsOlder), emptyList())

        assertThat(brain.totalPlays).isEqualTo(2)
        assertThat(brain.artistCooc).isEmpty()
        assertThat(brain.trackCooc).isEmpty()
        assertThat(brain.trackTransitions).isEmpty()
    }

    @Test
    fun `same-time native events remain one session`() {
        val first = nativeListen(1, "First Artist", "UCfirst", "first-track", now)
        val second = nativeListen(2, "Second Artist", "UCsecond", "second-track", now)

        val brain = LedgerReplay.replayLedger(MusicBrain(), listOf(first, second), emptyList())

        assertThat(brain.totalPlays).isEqualTo(2)
        assertThat(brain.artistCooc).isNotEmpty()
        assertThat(brain.trackCooc).isNotEmpty()
        assertThat(brain.trackTransitions).isNotEmpty()
    }

    @Test
    fun `session gap boundary links just inside and splits exactly at the gap`() {
        val gap = MusicBrainParams.SESSION_GAP_MS
        val inside =
            LedgerReplay.replayLedger(
                MusicBrain(),
                listOf(
                    nativeListen(1, "First Artist", "UCfirst", "first-track", now),
                    nativeListen(2, "Next Artist", "UCnext", "next-track", now + gap - 1L),
                ),
                emptyList(),
            )
        val boundary =
            LedgerReplay.replayLedger(
                MusicBrain(),
                listOf(
                    nativeListen(1, "First Artist", "UCfirst", "first-track", now),
                    nativeListen(2, "Next Artist", "UCnext", "next-track", now + gap),
                ),
                emptyList(),
            )

        assertThat(inside.totalPlays).isEqualTo(2)
        assertThat(inside.artistCooc).isNotEmpty()
        assertThat(inside.trackCooc).isNotEmpty()
        assertThat(inside.trackTransitions).isNotEmpty()
        assertThat(boundary.totalPlays).isEqualTo(2)
        assertThat(boundary.artistCooc).isEmpty()
        assertThat(boundary.trackCooc).isEmpty()
        assertThat(boundary.trackTransitions).isEmpty()
    }
}
