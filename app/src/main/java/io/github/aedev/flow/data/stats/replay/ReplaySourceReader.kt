package io.github.aedev.flow.data.stats.replay

import io.github.aedev.flow.data.recognition.RecognitionHistoryRepository
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicStatsStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin on-demand reader for the replay fold: one copy of the ledger, the taste view and recognition
 * history, with no hot collectors and no work at construction time.
 */
@Singleton
class ReplaySourceReader
    @Inject
    constructor(
        private val musicBrain: MusicBrainEngine,
        private val recognitionHistory: RecognitionHistoryRepository,
    ) {
        /** [additionalListens] carries imported or scrobbled listens the caller already holds. */
        suspend fun snapshot(additionalListens: List<ReplayListen> = emptyList()): ReplayInput =
            withContext(Dispatchers.Default) {
                val stats = runCatching { musicBrain.listeningStats() }.getOrDefault(MusicStatsStorage.SerializableStats())
                val taste = runCatching { musicBrain.tasteProfile().toReplayTaste() }.getOrDefault(ReplayTaste())
                val recognized =
                    runCatching { recognitionHistory.history.first() }
                        .getOrDefault(emptyList())
                        .map { it.toReplayListen() }
                ReplayInput(
                    months = stats.toReplayMonths(),
                    taste = taste,
                    listens = recognized + additionalListens,
                )
            }
    }
