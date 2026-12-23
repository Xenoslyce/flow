package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.local.entity.ImportLedgerOperationEntity
import io.github.aedev.flow.data.local.entity.ImportedListenEntity
import io.github.aedev.flow.data.scrobble.history.ImportOperationPayload
import io.github.aedev.flow.data.scrobble.history.ImportPlayPayload
import io.github.aedev.flow.data.scrobble.history.ImportStepPayload
import io.github.aedev.flow.data.scrobble.history.ImportTrackPayload

/** The last counted session, as the co-occurrence anchor for the next one. */
internal data class CountedSession(
    val artistKey: String,
    val trackId: String,
    val atMs: Long,
)

/**
 * Deterministic ledger replay (ULTRA-044 generation writer): imports replay through the same
 * detached-brain reducer and merge that live learning used, native events replay through the
 * live apply calls, and unsupported or missing payloads fail closed instead of guessing.
 */
internal object LedgerReplay {
    fun detachedImportBrain(payload: ImportOperationPayload): MusicBrain {
        val brain = MusicBrainImport.replay(payload.listens.map(::toPlay), payload.replayNowMs)
        for (step in payload.steps) {
            when (step.kind) {
                ImportStepPayload.KIND_LIKE -> {
                    MusicBrainImport.markLiked(brain, step.artistKey.orEmpty(), step.display.orEmpty())
                }

                ImportStepPayload.KIND_REKEY -> {
                    MusicBrainImport.rekeyArtist(
                        brain,
                        step.from.orEmpty(),
                        step.to.orEmpty(),
                        step.display.orEmpty(),
                    )
                }

                ImportStepPayload.KIND_TRACKS -> {
                    MusicBrainImport.addTracks(brain, step.tracks.map(::toTrack))
                }

                else -> {
                    throw IllegalArgumentException("unsupported import step ${step.kind}")
                }
            }
        }
        return brain
    }

    /** Replays committed import operations in order onto [base], returning the mutated base. */
    fun replayImports(
        base: MusicBrain,
        payloads: List<ImportOperationPayload>,
    ): MusicBrain {
        for (payload in payloads) {
            val imported = detachedImportBrain(payload)
            MusicBrainImport.mergeInto(base, imported, payload.mergeNowMs)
        }
        return base
    }

    /**
     * Replays surviving ledger rows and versioned import operations in apply order. An import
     * batch is applied once, at its first ledger row's position, from its stored payload; native
     * rows replay through the live reducers. Throws when an import batch has no supported payload.
     */
    fun replayLedger(
        base: MusicBrain,
        events: List<ImportedListenEntity>,
        operations: List<ImportLedgerOperationEntity>,
    ): MusicBrain {
        val opsByBatch = operations.associateBy { it.batchId }
        val decoded = HashMap<String, ImportOperationPayload>()

        fun payloadFor(batchId: String): ImportOperationPayload =
            decoded.getOrPut(batchId) {
                val operation =
                    opsByBatch[batchId]
                        ?: throw IllegalStateException("import batch $batchId has no replay operation")
                ImportOperationPayload.decode(operation.payloadJson)
                    ?: throw IllegalStateException("import batch $batchId has an unsupported replay payload")
            }

        var lastCounted: CountedSession? = null
        val appliedBatches = HashSet<String>()
        for (event in events.sortedBy { it.id }) {
            if (event.source == NativeListenLedger.NATIVE_SOURCE && event.batchId == NativeListenLedger.NATIVE_BATCH) {
                lastCounted = applyNativeEvent(base, event, lastCounted)
            } else if (appliedBatches.add(event.batchId)) {
                val payload = payloadFor(event.batchId)
                val imported = detachedImportBrain(payload)
                MusicBrainImport.mergeInto(base, imported, payload.mergeNowMs)
            }
        }
        for (operation in operations.sortedBy { it.sequence }) {
            if (appliedBatches.add(operation.batchId)) {
                val payload = payloadFor(operation.batchId)
                val imported = detachedImportBrain(payload)
                MusicBrainImport.mergeInto(base, imported, payload.mergeNowMs)
            }
        }
        return base
    }

    private fun applyNativeEvent(
        brain: MusicBrain,
        event: ImportedListenEntity,
        previous: CountedSession?,
    ): CountedSession? {
        val artistKey = event.artistKey.orEmpty()
        if (artistKey.isEmpty()) return previous
        val pct = event.pctPermille.coerceIn(0, 1000) / 1000.0
        val signal =
            MusicSignal(
                trackId = event.videoId.orEmpty(),
                artistKey = artistKey,
                artistDisplay = event.artist,
                genre = event.genre,
                percentPlayed = pct,
                isExplicitLike = event.kind == NativeListenLedger.KIND_LIKE,
                title = event.title,
                thumbnail = event.thumbnail.orEmpty(),
                album = event.album.orEmpty(),
            )
        return when (event.kind) {
            NativeListenLedger.KIND_LISTEN -> {
                val crossed = MusicBrainLearn.newlyCrossed(0.0, pct)
                if (crossed.isEmpty()) {
                    previous
                } else {
                    val previousSession =
                        previous?.takeIf {
                            val delta = event.atMs - it.atMs
                            delta >= 0 && delta < MusicBrainParams.SESSION_GAP_MS
                        }
                    val counted =
                        MusicBrainLearn.applyMusicSignal(
                            brain,
                            signal.copy(isExplicitLike = false),
                            crossed,
                            event.atMs,
                            previousSession?.artistKey?.takeIf { it != artistKey },
                            previousSession?.trackId?.takeIf { it != signal.trackId },
                        )
                    if (counted) CountedSession(artistKey, signal.trackId, event.atMs) else previous
                }
            }

            NativeListenLedger.KIND_SKIP -> {
                MusicBrainSkips.apply(brain, signal.trackId, artistKey, pct, lane = null, event.atMs)
                previous
            }

            NativeListenLedger.KIND_LIKE -> {
                if (event.source == NativeListenLedger.NATIVE_SOURCE) {
                    val counted = MusicBrainLearn.applyMusicSignal(brain, signal, emptyList(), event.atMs, coArtist = null)
                    if (counted) CountedSession(artistKey, signal.trackId, event.atMs) else previous
                } else {
                    MusicBrainImport.markLiked(brain, artistKey, event.artist)
                    previous
                }
            }

            else -> {
                previous
            }
        }
    }

    private fun toPlay(payload: ImportPlayPayload) =
        ImportedPlay(
            artistKey = payload.artistKey,
            artistDisplay = payload.artistDisplay,
            atMs = payload.atMs,
            percent = payload.percent,
            trackId = payload.trackId,
            title = payload.title,
            thumbnail = payload.thumbnail,
        )

    private fun toTrack(payload: ImportTrackPayload) =
        ImportedTrack(
            trackId = payload.trackId,
            title = payload.title,
            artistKey = payload.artistKey,
            artistDisplay = payload.artistDisplay,
            thumbnail = payload.thumbnail,
            stamps = payload.stamps,
            history =
                if (payload.historyPlays > 0) {
                    MusicTrackHistory(
                        plays = payload.historyPlays,
                        firstPlayedMs = payload.historyFirstPlayedMs,
                        lastPlayedMs = payload.historyLastPlayedMs,
                        burstPlays = payload.historyBurstPlays,
                        burstStartMs = payload.historyBurstStartMs,
                    )
                } else {
                    null
                },
        )
}
