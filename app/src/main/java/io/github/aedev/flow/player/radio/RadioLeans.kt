package io.github.aedev.flow.player.radio

import android.util.Log
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.primaryArtistKey
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import io.github.aedev.flow.player.MusicRadioPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fork: leans the radio toward a song the listener chose themself, queued with Play next or Add to
 * queue or played again. Each source on the radio dials is asked for songs like it, as for a new
 * radio, and [RadioBlend] mixes them by the dials; the few that come back ([RadioLeaning.PICKS])
 * play right after the song, each saying why, and the radio's own waiting picks move back behind
 * them. A newer lean replaces one still on its way, and the same song twice in a row leans once.
 */
internal class RadioLeans(
    private val scope: CoroutineScope,
    private val feed: YouTubeRadioFeed,
    private val lanes: RadioLanes,
    private val brain: MusicBrainEngine,
    private val radio: Radio,
) {
    /** What a lean needs from the radio playing. */
    interface Radio {
        /** Whether the radio follows the queue now: never while it is off, on repeat or shuffled, or a station. */
        fun follows(): Boolean

        /** The radio dials as they apply now. */
        val shares: RadioShares

        /** The songs the radio already served, by song. */
        val served: Set<String>

        /** Changes with every new radio, so a lean for the last one is dropped. */
        val generation: Long

        /** [picks] from [lane] in the radio's own order, less the songs Flow hides from radio. */
        suspend fun order(
            lane: RadioLane,
            picks: List<RadioPick>,
        ): List<RadioPick>

        /** Main thread: [tracks] go ahead of the radio's waiting picks after the song [anchorId]. */
        fun lead(
            tracks: List<MusicTrack>,
            anchorId: String,
        )
    }

    private var job: Job? = null
    private var lastSongId: String? = null

    /** A new radio: nothing leans on the last one's songs. */
    fun reset() {
        job?.cancel()
        lastSongId = null
    }

    /** Main thread. */
    fun lean(lean: RadioLean) {
        if (!radio.follows() || lean.track.videoId == lastSongId) return
        lastSongId = lean.track.videoId
        job?.cancel()
        val generation = radio.generation
        job =
            scope.launch {
                try {
                    val picks = withContext(Dispatchers.IO) { picks(lean) }
                    if (picks.isEmpty()) return@launch
                    val reasons = withContext(Dispatchers.IO) { brain.radioReasons(picks, lean.track) }
                    if (generation != radio.generation || !radio.follows()) return@launch
                    radio.lead(picks.map { it.track }, lean.track.videoId)
                    EnhancedMusicPlayerManager.addRadioReasons(reasons)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Radio couldn't lean on a song: ${e.message}")
                }
            }
    }

    private suspend fun picks(lean: RadioLean): List<RadioPick> =
        coroutineScope {
            val shares = radio.shares
            val seed = lean.track
            val youTubeId = seed.videoId.takeUnless(MusicIds::isOffYouTube)
            val found =
                shares.active
                    .map { lane ->
                        async {
                            val picks =
                                withTimeoutOrNull(WAIT_MS) {
                                    if (lane == RadioLane.YOUTUBE_MUSIC) {
                                        // The same fan-edit rule as the main radio's YouTube Music page (RadioEdits.page).
                                        RadioEdits
                                            .page(feed.around(seed, radio.served), seed.title)
                                            .map { RadioPick(it, RadioWhy(lane, RadioSignal.RADIO, seed.title)) }
                                    } else {
                                        lanes.fetch(lane, seed, youTubeId, FETCH)
                                    }
                                }.orEmpty()
                            lane to radio.order(lane, picks)
                        }
                    }.awaitAll()
                    .toMap()
            val songKey = MusicRadioPlanner.keyOf(seed)
            val queued = EnhancedMusicPlayerManager.queue.value.mapTo(HashSet(), MusicRadioPlanner::keyOf)
            // One song per artist among the picks, and none by the song's own artist, so a lean never plays
            // one artist four times running (YouTube Music's page, the files and a same-artist search agree).
            val artists = hashSetOf(seed.primaryArtistKey())
            val skip = { track: MusicTrack -> MusicRadioPlanner.keyOf(track).let { it == songKey || it in queued || it in radio.served } }
            // Fork: the artist cap runs on the mixed picks; inside skip, which the blend asks twice per pick, it dropped them all.
            val picks =
                RadioBlend
                    .mix(found, shares, RadioLeaning.PICKS * 2, skip)
                    .picks
                    .filter { artists.add(it.track.primaryArtistKey()) }
                    .take(RadioLeaning.PICKS)
            RadioLeaning.marked(picks, lean)
        }

    private companion object {
        const val TAG = "RadioLeans"
        const val FETCH = 8
        const val WAIT_MS = 6_000L
    }
}
