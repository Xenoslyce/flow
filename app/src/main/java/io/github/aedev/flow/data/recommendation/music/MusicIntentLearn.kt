package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds

/**
 * Fork (Milestone 2, A8): what a deliberate player action teaches. A restart or a replayed part is one more full listen of
 * the song. Play next or Add to queue is a strong yes for the artist and puts the song beside the one playing. Each song,
 * and for queue adds each artist, teaches this once a session, so scrubbing back and forth or queueing a whole album
 * doesn't pile up. A song with no YouTube copy teaches its artist, by name. Runs under the engine's lock.
 */
internal object MusicIntentLearn {
    private val taught = HashMap<String, Long>()

    fun apply(
        brain: MusicBrain,
        intent: PlayerIntent,
        track: MusicTrack,
        nowMs: Long,
    ) {
        val signal = track.toMusicSignal(1.0).let { if (MusicIds.isOffYouTube(track.videoId)) it.copy(trackId = "") else it }
        if (intent is PlayerIntent.Disliked) {
            val ids = listOf(intent.track.videoId, track.videoId).distinct()
            MusicBrainSkips.dislikeSong(brain, ids, signal.artistKey, nowMs, intent.on)
            return
        }
        if (signal.artistKey.isEmpty()) return
        taught.entries.removeIf { nowMs - it.value >= MusicBrainParams.SESSION_GAP_MS }
        when (intent) {
            is PlayerIntent.Replayed -> {
                if (firstTime("replay:${track.videoId}", nowMs)) {
                    MusicBrainLearn.applyMusicSignal(brain, signal, MusicBrainParams.milestones.toList(), nowMs, coArtist = null)
                }
            }

            is PlayerIntent.Queued -> {
                if (firstTime("artist:${signal.artistKey}", nowMs)) leanArtist(brain, signal)
                val after = intent.after?.takeUnless { it.isBlank() || MusicIds.isOffYouTube(it) || it == signal.trackId }
                if (after != null && signal.trackId.isNotEmpty() && firstTime("pair:$after:${signal.trackId}", nowMs)) {
                    val pair = musicPairKey(after, signal.trackId)
                    brain.trackCooc[pair] = (brain.trackCooc[pair] ?: 0.0) + 1.0
                }
            }

            is PlayerIntent.Disliked -> {
                Unit
            }
        }
    }

    private fun firstTime(
        key: String,
        nowMs: Long,
    ): Boolean {
        if (key in taught) return false
        taught[key] = nowMs
        return true
    }

    private fun leanArtist(
        brain: MusicBrain,
        signal: MusicSignal,
    ) {
        val affinity = brain.artistAffinity.getOrPut(signal.artistKey) { MusicAffinity() }
        affinity.score = MusicBrainLearn.ema(affinity.score, MusicBrainLearn.milestoneWeight(1.0), MusicBrainParams.ALPHA_LONG)
        if (signal.artistDisplay.isNotBlank()) affinity.display = signal.artistDisplay
        brain.seenArtists.add(signal.artistKey)
    }
}
