package io.github.aedev.flow.data.recommendation.music

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.local.entity.ImportedListenEntity
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongMemory
import io.github.aedev.flow.data.scrobble.history.ListenFingerprintStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The learning ledger's native side (ULTRA-044 v2): every event the music brain actually
 * applies — counted listens, applied skip verdicts, explicit likes — lands here in apply
 * order, so removing an imported batch can rebuild exactly (base snapshot + replay of all
 * surviving events, native included) instead of rolling native learning back.
 */
@Singleton
class NativeListenLedger
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val dao: ImportedListenDao,
        private val nextSongs: NextSongMemory,
    ) {
        private val prints = ListenFingerprintStore(context)

        suspend fun isEmpty(): Boolean = dao.countAll() == 0

        suspend fun saveBaseSnapshot(bytes: ByteArray) = prints.saveBaseSnapshot(bytes)

        suspend fun baseSnapshot(): ByteArray? = prints.baseSnapshot()

        suspend fun record(event: ImportedListenEntity) {
            dao.insertAll(listOf(event))
            if (event.kind == KIND_LISTEN) nextSongs.onListen(event.artist, event.title, event.atMs)
        }

        companion object {
            const val NATIVE_BATCH = "native"
            const val NATIVE_SOURCE = "NATIVE"
            const val KIND_LISTEN = "LISTEN"
            const val KIND_LIKE = "LIKE"
            const val KIND_SKIP = "SKIP"
        }
    }
