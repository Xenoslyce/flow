package io.github.aedev.flow.player.radio

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.music.station.StationParams
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow

/** Where a radio song came from, for [RadioScoreboard]. */
enum class RadioSource {
    YOUTUBE_MUSIC,

    /** A YouTube Music radio song Flow's taste moved up the list. */
    YOUTUBE_MUSIC_RAISED,
    STATION,
    YOUTUBE_VIDEO,
    FILES,
    SOUNDCLOUD,
    BANDCAMP,
    LISTENING,
}

/** One source's record: songs played through and songs skipped, faded with time. */
data class RadioScore(
    val source: RadioSource,
    val played: Double,
    val skipped: Double,
) {
    val songs: Double get() = played + skipped
    val skipRate: Double get() = if (songs > 0) skipped / songs else 0.0
}

/**
 * Fork (Dec 27): how each radio source does with the listener, so Ultra is judged by the listener's own skips against
 * YouTube Music's radio alone. Every finished radio song counts as played or skipped under the source that brought it:
 * YouTube Music's radio in its own order, a YouTube Music song Flow's taste moved up, the station, and each other source.
 * A source whose songs are skipped clearly more often than YouTube Music's own gets half its dial while that lasts, and
 * Flow's taste stops reordering YouTube Music's radio if the songs it moves up do worse; the dials themselves never
 * change. Counts fade by half every two weeks, so a source that lost gets tried again.
 */
@Singleton
class RadioScoreboard
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val scores = HashMap<RadioSource, Tally>()
        private val raised = LinkedHashSet<String>()
        private val _board = MutableStateFlow<List<RadioScore>>(emptyList())
        private var saving: Job? = null

        @Volatile private var loaded = false

        /** Every source with a record, YouTube Music's radio first. */
        val board: StateFlow<List<RadioScore>> = _board.asStateFlow()

        private val file: File get() = ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, FILE_NAME)

        /** Of YouTube Music's radio [page], the songs Flow's taste put [RAISE_GAP] or more places earlier in [ordered]. */
        fun raised(
            page: List<RadioPick>,
            ordered: List<RadioPick>,
        ) {
            val was = page.withIndex().associate { it.value.track.videoId to it.index }
            val up = ordered.withIndex().filter { (at, pick) -> (was[pick.track.videoId] ?: at) - at >= RAISE_GAP }
            synchronized(raised) {
                up.forEach { raised += it.value.track.videoId }
                while (raised.size > RAISED_KEPT) raised.remove(raised.first())
            }
        }

        /** A radio song [track] that [why] brought ended at [playedFraction]: played or skipped. */
        fun record(
            why: RadioWhy?,
            track: MusicTrack,
            playedFraction: Double,
        ) {
            if (why == null || playedFraction < MIS_TAP) return
            val source = sourceOf(why, track.videoId)
            val skipped = playedFraction < StationParams.SKIP_THRESHOLD
            val now = System.currentTimeMillis()
            synchronized(scores) {
                load()
                scores.getOrPut(source) { Tally() }.add(skipped, now)
                publishLocked(now)
            }
            save()
        }

        private fun sourceOf(
            why: RadioWhy,
            videoId: String,
        ): RadioSource =
            when (why.lane) {
                RadioLane.YOUTUBE_MUSIC -> {
                    when {
                        why.signal == RadioSignal.STATION -> RadioSource.STATION
                        synchronized(raised) { videoId in raised } -> RadioSource.YOUTUBE_MUSIC_RAISED
                        else -> RadioSource.YOUTUBE_MUSIC
                    }
                }

                RadioLane.YOUTUBE_VIDEO -> {
                    RadioSource.YOUTUBE_VIDEO
                }

                RadioLane.FILES -> {
                    RadioSource.FILES
                }

                RadioLane.SOUNDCLOUD -> {
                    RadioSource.SOUNDCLOUD
                }

                RadioLane.BANDCAMP -> {
                    RadioSource.BANDCAMP
                }

                RadioLane.LISTENING -> {
                    RadioSource.LISTENING
                }
            }

        /** [dials] as the radio applies them now: a source that loses to YouTube Music's radio gets half its dial. */
        fun weigh(dials: RadioShares): RadioShares {
            val board = current()
            return RadioLane.entries.filter { it != RadioLane.YOUTUBE_MUSIC }.fold(dials) { out, lane ->
                if (loses(board, source(lane))) out.with(lane, dials.of(lane) / 2) else out
            }
        }

        /** Whether the YouTube Music songs Flow's taste moved up are skipped clearly more than the ones it left in place. */
        fun raisingLoses(): Boolean = loses(current(), RadioSource.YOUTUBE_MUSIC_RAISED)

        private fun source(lane: RadioLane): RadioSource = RadioSource.valueOf(lane.name)

        private fun current(): Map<RadioSource, RadioScore> =
            synchronized(scores) {
                load()
                _board.value.associateBy { it.source }
            }

        private fun publishLocked(now: Long) {
            _board.value = scores.map { (source, tally) -> tally.score(source, now) }.sortedBy { it.source.ordinal }
        }

        /** Must hold [scores]. */
        private fun load() {
            if (loaded) return
            loaded = true
            try {
                if (file.exists()) DataInputStream(file.inputStream().buffered()).use(::read)
            } catch (e: IOException) {
                Log.w(TAG, "Radio scores not read: ${e.message}")
            }
            publishLocked(System.currentTimeMillis())
        }

        private fun read(input: DataInputStream) {
            if (input.readInt() != MAGIC) return
            repeat(input.readInt()) {
                val name = input.readUTF()
                val tally = Tally(input.readDouble(), input.readDouble(), input.readLong())
                RadioSource.entries.firstOrNull { it.name == name }?.let { scores[it] = tally }
            }
        }

        private fun save() {
            saving?.cancel()
            saving =
                scope.launch(Dispatchers.IO) {
                    delay(SAVE_DELAY_MS)
                    val copy = synchronized(scores) { scores.mapValues { it.value.copy() } }
                    try {
                        file.parentFile?.mkdirs()
                        val temp = File(file.path + ".tmp")
                        DataOutputStream(temp.outputStream().buffered()).use { out ->
                            out.writeInt(MAGIC)
                            out.writeInt(copy.size)
                            copy.forEach { (source, tally) ->
                                out.writeUTF(source.name)
                                out.writeDouble(tally.played)
                                out.writeDouble(tally.skipped)
                                out.writeLong(tally.at)
                            }
                        }
                        if (!temp.renameTo(file)) temp.copyTo(file, overwrite = true).also { temp.delete() }
                    } catch (e: IOException) {
                        Log.w(TAG, "Radio scores not saved: ${e.message}")
                    }
                }
        }

        /** Played and skipped counts as of [at], fading by half every [HALF_LIFE_MS]. */
        private data class Tally(
            var played: Double = 0.0,
            var skipped: Double = 0.0,
            var at: Long = 0L,
        ) {
            fun add(
                skip: Boolean,
                now: Long,
            ) {
                fade(now)
                if (skip) skipped += 1.0 else played += 1.0
            }

            fun score(
                source: RadioSource,
                now: Long,
            ): RadioScore {
                val keep = kept(now)
                return RadioScore(source, played * keep, skipped * keep)
            }

            private fun fade(now: Long) {
                val keep = kept(now)
                played *= keep
                skipped *= keep
                at = now
            }

            private fun kept(now: Long): Double = if (at <= 0L || now <= at) 1.0 else 0.5.pow((now - at).toDouble() / HALF_LIFE_MS)
        }

        companion object {
            /** Fewer songs than this on either side and nothing is judged. */
            const val MIN_SONGS = 20.0

            /** How much more often a source's songs must be skipped than YouTube Music's own to lose. */
            const val MARGIN = 0.1

            /** Whether [source] loses to YouTube Music's radio on [board]. */
            internal fun loses(
                board: Map<RadioSource, RadioScore>,
                source: RadioSource,
            ): Boolean {
                val youTube = board[RadioSource.YOUTUBE_MUSIC]?.takeIf { it.songs >= MIN_SONGS } ?: return false
                val other = board[source]?.takeIf { it.songs >= MIN_SONGS } ?: return false
                return other.skipRate > youTube.skipRate + MARGIN
            }

            private const val TAG = "RadioScoreboard"
            private const val FILE_NAME = "radio_scores_v1.bin"
            private const val MAGIC = 0x52534331
            private const val RAISE_GAP = 3
            private const val RAISED_KEPT = 2_000
            private const val MIS_TAP = 0.02
            private const val SAVE_DELAY_MS = 5_000L
            private const val HALF_LIFE_MS = 14L * 24 * 60 * 60 * 1000
        }
    }
