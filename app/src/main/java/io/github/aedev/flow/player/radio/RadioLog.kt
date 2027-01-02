package io.github.aedev.flow.player.radio

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.music.ListenEndCause
import io.github.aedev.flow.data.recommendation.music.songKey
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Dec 27): a running log of what each radio decided, kept on the phone so Ultra can be judged against YouTube Music's
 * radio alone. A replay of old listening can't ask YouTube Music what its radio would have played years ago, so each
 * radio's YouTube Music list is written down as it arrives, in YouTube Music's order. Beside it go the songs the radio
 * served (with their source and their place in YouTube Music's list), how many songs the fit check turned away per source,
 * and how each served song ended. One JSON object a line; the newest few megabytes are kept.
 */
@Singleton
class RadioLog
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) {
        private val lines = Channel<String>(Channel.UNLIMITED)
        private val ranks = HashMap<String, Int>()

        @Volatile private var radio = 0L

        private val file: File get() = ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, FILE_NAME)

        init {
            scope.launch(Dispatchers.IO) { for (line in lines) write(line) }
        }

        /** A new radio from [seed]; since Jan 2 with what started it, the seed's own upload and the [dials] it started with. */
        fun began(
            seed: MusicTrack?,
            how: RadioStart,
            dials: RadioShares,
        ) {
            radio = System.currentTimeMillis()
            synchronized(ranks) { ranks.clear() }
            add("start") {
                put("seed", seed?.songKey().orEmpty())
                put("id", seed?.videoId.orEmpty())
                put("how", how.word)
                put("dials", JSONObject(RadioLane.entries.associate { it.name to dials.of(it) }))
            }
        }

        /**
         * Fork (Jan 2): the player moved to the upload [id], which counts as the song [songId] (another when it is the song's
         * video), a new queue when [newQueue]. Every move, the ones too quick to count as a listen included, so a song that
         * comes back right after a skip shows what came between.
         */
        fun moved(
            id: String,
            songId: String,
            newQueue: Boolean,
        ) = add("move") {
            put("id", id)
            if (songId != id) put("song", songId)
            if (newQueue) put("new", true)
        }

        /** A page of YouTube Music's radio, in its own order, before Flow drops or moves anything. */
        fun page(tracks: List<MusicTrack>) {
            if (tracks.isEmpty()) return
            val first =
                synchronized(ranks) {
                    val start = ranks.size
                    tracks.forEach { ranks.putIfAbsent(it.videoId, ranks.size) }
                    start
                }
            add("youtube") {
                put("from", first)
                put("songs", JSONArray(tracks.map { it.songKey() }))
            }
        }

        /**
         * Fork (Jan 2): a page of YouTube Music's radio that came back cold ([ColdRadio]): its first songs, how many of them
         * were warm, and the song near the seed that restarted the radio (none: the page was dropped).
         */
        fun cold(
            tracks: List<MusicTrack>,
            warm: Int,
            anchor: MusicTrack?,
        ) = add("cold") {
            put("songs", JSONArray(tracks.take(ColdRadio.LOOK).map { it.songKey() }))
            put("warm", warm)
            anchor?.let { put("from", it.songKey()) }
        }

        /** What the fit check did to one source's batch: songs kept, songs turned away. */
        fun gated(
            lane: RadioLane,
            kept: Int,
            dropped: Int,
        ) = add("gate") {
            put("lane", lane.name)
            put("kept", kept)
            put("dropped", dropped)
        }

        /** Songs the radio put in its pool, in the pool's order, each with its source and place in YouTube Music's list. */
        fun served(picks: List<RadioPick>) {
            if (picks.isEmpty()) return
            val songs =
                JSONArray(
                    picks.map { pick ->
                        JSONObject()
                            .put("song", pick.track.songKey())
                            .put("lane", pick.why.lane.name)
                            .put("signal", pick.why.signal.name)
                            .put("youtube", synchronized(ranks) { ranks[pick.track.videoId] } ?: JSONObject.NULL)
                    },
                )
            add("served") {
                put("mix", JSONObject(servedMix(picks)))
                put("songs", songs)
            }
        }

        /** How a radio song ended: the share of it heard, and since Jan 2 its upload and whether it ran out or was left. */
        fun ended(
            why: RadioWhy?,
            track: MusicTrack,
            playedFraction: Double,
            cause: ListenEndCause,
        ) {
            if (why == null) return
            add("ended") {
                put("song", track.songKey())
                put("id", track.videoId)
                put("lane", why.lane.name)
                put("heard", playedFraction)
                put("cause", cause.name)
            }
        }

        private fun add(
            kind: String,
            fill: JSONObject.() -> Unit,
        ) {
            val line =
                try {
                    JSONObject()
                        .put("t", kind)
                        .put("at", System.currentTimeMillis())
                        .put("radio", radio)
                        .apply(fill)
                        .toString()
                } catch (e: org.json.JSONException) {
                    return
                }
            lines.trySend(line)
        }

        /** Fork (Dec 28): the log as it stands, older part first, into [out] for the listener to share; false when nothing could be read. */
        fun copyTo(out: OutputStream): Boolean =
            try {
                val parts = listOf(File(file.path + OLD), file).filter(File::isFile)
                parts.forEach { part -> part.inputStream().use { it.copyTo(out) } }
                parts.isNotEmpty()
            } catch (e: IOException) {
                Log.w(TAG, "Radio log not copied: ${e.message}")
                false
            }

        private fun write(line: String) {
            try {
                val target = file
                target.parentFile?.mkdirs()
                if (target.length() > MAX_BYTES) target.renameTo(File(target.path + OLD))
                target.appendText(line + "\n")
            } catch (e: IOException) {
                Log.w(TAG, "Radio log not written: ${e.message}")
            }
        }

        private companion object {
            const val TAG = "RadioLog"
            const val FILE_NAME = "radio_log_v1.jsonl"
            const val OLD = ".old"
            const val MAX_BYTES = 4L * 1024 * 1024
        }
    }

/** Fork (Jan 2): how many of a batch each source brought, a station's own songs apart from YouTube Music's radio. */
internal fun servedMix(picks: List<RadioPick>): Map<String, Int> =
    picks.groupingBy { if (it.why.signal == RadioSignal.STATION) STATION_MIX else it.why.lane.name }.eachCount()

private const val STATION_MIX = "STATION"

/** Fork (Jan 2): what started a radio, as the log names it. */
enum class RadioStart(
    val word: String,
) {
    START_RADIO("start radio"),
    NEW_QUEUE("new queue"),
    QUEUE_END("queue end"),
    STATION("station"),
}
