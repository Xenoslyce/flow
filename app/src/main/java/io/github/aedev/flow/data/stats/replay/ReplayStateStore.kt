package io.github.aedev.flow.data.stats.replay

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Profile-private replay state. A bad or newer document decodes to defaults rather than failing a screen. */
@Singleton
class ReplayStateStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val json =
            Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
            }

        private val store: DataStore<ReplayState> =
            DataStoreFactory.create(
                serializer = ReplayStateSerializer(json),
                corruptionHandler = ReplaceFileCorruptionHandler { ReplayState() },
                produceFile = { ProfileFiles.dataStore(context.applicationContext, StoreScope.PROFILE_PRIVATE, FILE_NAME) },
            )

        val state: Flow<ReplayState> = store.data

        suspend fun current(): ReplayState = withContext(Dispatchers.IO) { store.data.first() }

        suspend fun markBuilt(periodKey: String) =
            withContext(Dispatchers.IO) {
                store.updateData { it.copy(lastPeriodKey = periodKey, lastBuiltAtMs = System.currentTimeMillis()) }
            }

        suspend fun pin(periodKey: String) =
            withContext(Dispatchers.IO) {
                store.updateData { it.copy(pinnedPeriodKey = periodKey) }
            }

        suspend fun markSeen(cardId: String) =
            withContext(Dispatchers.IO) {
                store.updateData { state ->
                    if (cardId in state.seenCards) state else state.copy(seenCards = state.seenCards + cardId)
                }
            }

        suspend fun setDismissed(
            cardId: String,
            dismissed: Boolean,
        ) = withContext(Dispatchers.IO) {
            store.updateData { state ->
                val next = if (dismissed) state.dismissedCards + cardId else state.dismissedCards - cardId
                if (next == state.dismissedCards) state else state.copy(dismissedCards = next)
            }
        }

        suspend fun clear() =
            withContext(Dispatchers.IO) {
                store.updateData { ReplayState() }
            }

        private companion object {
            const val FILE_NAME = "flow_replay_state_v1.json"
        }
    }

private class ReplayStateSerializer(
    private val json: Json,
) : Serializer<ReplayState> {
    override val defaultValue: ReplayState = ReplayState()

    override suspend fun readFrom(input: InputStream): ReplayState =
        runCatching { json.decodeFromString<ReplayState>(input.readBytes().decodeToString()) }
            .getOrNull()
            ?.takeIf { it.schemaVersion <= ReplayState.SCHEMA_VERSION }
            ?: defaultValue

    override suspend fun writeTo(
        t: ReplayState,
        output: OutputStream,
    ) {
        output.write(json.encodeToString(ReplayState.serializer(), t).encodeToByteArray())
    }
}
