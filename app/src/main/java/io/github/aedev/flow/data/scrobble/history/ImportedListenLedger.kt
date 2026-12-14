package io.github.aedev.flow.data.scrobble.history

import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.local.entity.ImportedListenEntity

/**
 * Pure ledger conversions (ULTRA-044): kept listens/likes become rows at import time; removal
 * rebuilds fingerprints and replay inputs from the surviving rows. Referral fields are absent
 * on purpose: without a recorded referral no causal claim can be drawn later.
 */
internal object ImportedListenLedger {
    const val KIND_LISTEN = "LISTEN"
    const val KIND_LIKE = "LIKE"

    fun listenRows(
        batchId: String,
        listens: List<ImportedListen>,
    ): List<ImportedListenEntity> =
        listens.map { listen ->
            ImportedListenEntity(
                batchId = batchId,
                source = listen.source.name,
                kind = KIND_LISTEN,
                artist = listen.artist,
                title = listen.title,
                atMs = listen.atMs,
                videoId = listen.videoId,
                artistId = listen.artistId,
                // Imports replay at BACKFILL_UNKNOWN_PROGRESS (HistoryLearning.playsOf); record
                // the applied percent so removal rebuilds byte-identical milestones.
                pctPermille = (io.github.aedev.flow.data.recommendation.music.MusicBrainParams.BACKFILL_UNKNOWN_PROGRESS * 1000).toInt(),
            )
        }

    fun likeRows(
        batchId: String,
        likes: List<ImportedLike>,
    ): List<ImportedListenEntity> =
        likes.map { like ->
            ImportedListenEntity(
                batchId = batchId,
                source = like.source.name,
                kind = KIND_LIKE,
                artist = like.artist,
                title = like.title,
                atMs = like.atMs,
                videoId = like.videoId,
                artistId = like.artistId,
            )
        }

    fun toListen(entity: ImportedListenEntity): ImportedListen =
        ImportedListen(
            artist = entity.artist,
            title = entity.title,
            atMs = entity.atMs,
            source = runCatching { HistorySource.valueOf(entity.source) }.getOrDefault(HistorySource.LASTFM),
            videoId = entity.videoId,
            artistId = entity.artistId,
        )

    fun toLike(entity: ImportedListenEntity): ImportedLike =
        ImportedLike(
            artist = entity.artist,
            title = entity.title,
            atMs = entity.atMs,
            source = runCatching { HistorySource.valueOf(entity.source) }.getOrDefault(HistorySource.LASTFM),
            videoId = entity.videoId,
            artistId = entity.artistId,
        )

    fun listensOf(events: List<ImportedListenEntity>): List<ImportedListen> = events.filter { it.kind == KIND_LISTEN }.map(::toListen)

    fun likesOf(events: List<ImportedListenEntity>): List<ImportedLike> = events.filter { it.kind == KIND_LIKE }.map(::toLike)

    /** Fingerprints rebuilt from surviving IMPORTED listen rows; native rows never fingerprint. */
    fun fingerprintsOf(events: List<ImportedListenEntity>): ListenFingerprints {
        val listens =
            listensOf(events.filter { it.source != io.github.aedev.flow.data.recommendation.music.NativeListenLedger.NATIVE_SOURCE })
        if (listens.isEmpty()) return ListenFingerprints()
        val keys = listens.map { HistoryKeys.trackKey(it.artist, it.title) }
        return ListenFingerprints().plus(keys, listens)
    }
}

internal suspend fun ImportedListenDao.hasAnyRows(): Boolean = batchSummaries().isNotEmpty()
