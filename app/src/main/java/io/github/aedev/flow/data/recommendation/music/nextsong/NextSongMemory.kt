package io.github.aedev.flow.data.recommendation.music.nextsong

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.music.MusicBrainParams
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Milestone 2, A9): keeps the owner's next-song model. It trains on the phone from every listen in the ledger, only
 * while nothing plays, stopping the moment music starts, and again once [RETRAIN_LISTENS] new listens pile up. It feeds
 * radio only if it beat "what came right after this song" on a replay of the owner's own later plays. Nothing leaves the
 * device: the model is a file in the profile's private storage.
 */
@Singleton
class NextSongMemory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val ledger: ImportedListenDao,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        @Volatile private var model: NextSongModel? = null

        @Volatile private var fittedAt = -1

        @Volatile private var verdict: NextSongVerdict? = null
        private val listens = AtomicInteger(0)
        private val recentKeys = ArrayDeque<Long>()
        private val recentArtists = ArrayDeque<Long>()
        private val recentAt = ArrayDeque<Long>()
        private val started = AtomicBoolean(false)
        private var fitting: Job? = null

        private val file get() = ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, FILE_NAME)

        /** What the model expects after this session's plays and [anchorKey], the song that just played. */
        internal fun view(
            anchorKey: String,
            nowMs: Long,
        ): NextSongView {
            start()
            val current = model ?: return NextSongView.NONE
            val (songs, artists) = sessionKeys(anchorKey, nowMs)
            return current.view(songs, artists, NextSongTime.bucket(nowMs, ZoneId.systemDefault()))
        }

        /** The last training's verdict, for settings; null until the first training. */
        internal suspend fun verdict(): NextSongVerdict? {
            start()
            return verdict ?: withContext(Dispatchers.IO) { runCatching { NextSongFile.read(file)?.first }.getOrNull() }
        }

        /** A listen the music brain just counted. */
        fun onListen(
            artist: String,
            title: String,
            atMs: Long,
        ) {
            if (artist.isBlank() || title.isBlank()) return
            val key = HistoryKeys.hash(HistoryKeys.trackKey(artist, title))
            synchronized(recentKeys) {
                if (recentKeys.lastOrNull() != key) {
                    recentKeys.addLast(key)
                    recentArtists.addLast(HistoryKeys.hash(HistoryKeys.artistKey(artist)))
                    recentAt.addLast(atMs)
                } else {
                    recentAt[recentAt.size - 1] = atMs
                }
                while (recentKeys.size > NextSongNet.WINDOW) {
                    recentKeys.removeFirst()
                    recentArtists.removeFirst()
                    recentAt.removeFirst()
                }
            }
            listens.incrementAndGet()
            if (due()) fitWhenQuiet()
        }

        /** Plays landed in bulk, as after an import: count again and retrain if enough are new. */
        fun refresh() {
            if (!started.get()) return start()
            scope.launch(Dispatchers.IO) {
                listens.set(ledger.countListens())
                if (due()) fitWhenQuiet()
            }
        }

        private fun start() {
            if (!started.compareAndSet(false, true)) return
            scope.launch(Dispatchers.IO) {
                try {
                    NextSongFile.read(file)?.let { (saved, savedModel) ->
                        verdict = saved
                        fittedAt = saved.listens
                        model = savedModel
                    }
                    ledger.latestListens(NextSongNet.WINDOW).asReversed().forEach { onListen(it.artist, it.title, it.atMs) }
                    listens.set(ledger.countListens())
                    if (due()) fitWhenQuiet()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Next-song model not loaded", e)
                }
            }
        }

        private fun due(): Boolean {
            val count = listens.get()
            return count >= MIN_LISTENS && (fittedAt < 0 || count - fittedAt >= RETRAIN_LISTENS)
        }

        /** This session's plays and their artists, oldest first, ending with [anchorKey] when it isn't the last play already. */
        private fun sessionKeys(
            anchorKey: String,
            nowMs: Long,
        ): Pair<LongArray, LongArray> {
            val keys = ArrayList<Long>()
            val artists = ArrayList<Long>()
            synchronized(recentKeys) {
                var later = nowMs
                for (i in recentKeys.indices.reversed()) {
                    if (later - recentAt[i] > MusicBrainParams.SESSION_GAP_MS) break
                    keys += recentKeys[i]
                    artists += recentArtists[i]
                    later = recentAt[i]
                }
            }
            keys.reverse()
            artists.reverse()
            val anchor = anchorKey.takeIf { it.isNotEmpty() }?.let(HistoryKeys::hash)
            if (anchor != null && keys.lastOrNull() != anchor) {
                keys += anchor
                artists += HistoryKeys.hash(anchorKey.substringBefore(KEY_SEPARATOR))
            }
            return keys.toLongArray() to artists.toLongArray()
        }

        @Synchronized
        private fun fitWhenQuiet() {
            if (fitting?.isActive == true) return
            fitting =
                scope.launch(Dispatchers.Default) {
                    while (isActive) {
                        waitForQuiet()
                        if (fit()) break
                    }
                }
        }

        /** Returns once nothing has played for [QUIET_MS]. */
        private suspend fun waitForQuiet() {
            val player = EnhancedMusicPlayerManager.playerState
            while (true) {
                player.first { !it.isPlaying }
                if (withTimeoutOrNull(QUIET_MS) { player.first { it.isPlaying } } == null) return
            }
        }

        /** One training run; false when music started and it stopped, so it waits for the next quiet spell. */
        private suspend fun fit(): Boolean {
            val job = currentCoroutineContext().job
            val count = withContext(Dispatchers.IO) { ledger.countListens() }
            val names = HashMap<Long, NextSongName>()
            val plays = withContext(Dispatchers.IO) { loadPlays(names) }
            val fit =
                try {
                    NextSongTraining(plays).run { job.isActive && !EnhancedMusicPlayerManager.playerState.value.isPlaying }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Next-song model training failed", e)
                    fittedAt = count
                    return true
                } ?: return false
            val replay = fit.replay
            val net = fit.net
            val kept =
                if (replay.wins &&
                    net != null
                ) {
                    NextSongModel(fit.vocab, net, replay.scale, NextSongNames.of(fit.vocab.songs, names))
                } else {
                    null
                }
            val result =
                NextSongVerdict(
                    count,
                    replay.tested,
                    replay.transitionHits,
                    replay.modelHits,
                    on = kept != null,
                    System.currentTimeMillis(),
                )
            withContext(Dispatchers.IO) { runCatching { NextSongFile.write(file, result, kept) } }
            model = kept
            verdict = result
            fittedAt = count
            Log.i(TAG, "next-song model ${if (kept != null) "on" else "off"}: $result")
            return true
        }

        /** Every listen and skip, oldest first; [names] gets each song's newest spelling and any YouTube id it was played as. */
        private suspend fun loadPlays(names: HashMap<Long, NextSongName>): NextSongPlays {
            val builder = NextSongPlays.Builder()
            var offset = 0
            while (true) {
                val rows = ledger.listensAndSkips(PAGE, offset)
                for (row in rows) {
                    if (row.artist.isBlank() || row.title.isBlank()) continue
                    val key = HistoryKeys.hash(HistoryKeys.trackKey(row.artist, row.title))
                    if (row.kind == SKIP) {
                        builder.skip(key, row.atMs)
                    } else {
                        builder.add(key, HistoryKeys.hash(HistoryKeys.artistKey(row.artist)), row.atMs)
                        val id = row.videoId?.takeIf { it.isNotBlank() && !MusicIds.isOffYouTube(it) } ?: names[key]?.videoId
                        names[key] = NextSongName(row.artist, row.title, id)
                    }
                }
                if (rows.size < PAGE) break
                offset += PAGE
            }
            return builder.build()
        }

        private companion object {
            const val TAG = "NextSongMemory"
            const val FILE_NAME = "next_song_model.bin"
            const val PAGE = 20_000
            const val MIN_LISTENS = 1_000
            const val RETRAIN_LISTENS = 300
            const val QUIET_MS = 30_000L
            const val SKIP = "SKIP"

            /** Where [HistoryKeys.trackKey] ends the artist. */
            const val KEY_SEPARATOR = '\u0001'
        }
    }
