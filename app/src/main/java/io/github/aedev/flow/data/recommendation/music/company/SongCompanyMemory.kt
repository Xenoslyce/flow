package io.github.aedev.flow.data.recommendation.music.company

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.dao.ImportedListenDao
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Dec 27): keeps [SongCompany] for the profile. It is built on the phone from every listen in the ledger, only
 * while nothing plays, and again once [REBUILD_LISTENS] new listens pile up. Nothing leaves the device: it is a file in
 * the profile's private storage, rebuilt from the ledger whenever it is lost.
 */
@Singleton
class SongCompanyMemory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val ledger: ImportedListenDao,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        @Volatile private var company: SongCompany? = null

        @Volatile private var builtAt = -1

        @Volatile private var checkedAt = System.currentTimeMillis()
        private val started = AtomicBoolean(false)
        private var building: Job? = null

        private val file: File get() = ProfileFiles.file(context, StoreScope.PROFILE_PRIVATE, FILE_NAME)

        /** The index as last built, or null before the first build; asks for a rebuild when enough new listens piled up. */
        internal fun current(): SongCompany? {
            start()
            val now = System.currentTimeMillis()
            if (now - checkedAt > CHECK_MS && started.get()) {
                checkedAt = now
                scope.launch(Dispatchers.IO) { if (ledger.countListens() - builtAt >= REBUILD_LISTENS) buildWhenQuiet() }
            }
            return company
        }

        /** The songs that keep [songKey] company, closest first; empty until the first build. */
        internal fun neighbours(songKey: String): List<Pair<Long, Float>> = neighbours(HistoryKeys.hash(songKey))

        /** [neighbours] for a song key's hash. */
        internal fun neighbours(key: Long): List<Pair<Long, Float>> = current()?.neighbours(key).orEmpty()

        /** Songs from old sittings like [songKeys] (the radio's seed first), likeliest first; empty until the first build. */
        internal fun recall(
            songKeys: List<String>,
            limit: Int,
        ): List<Pair<Long, Float>> {
            val built = current() ?: return emptyList()
            return built.recall(songKeys.filter { it.isNotEmpty() }.map(HistoryKeys::hash).toLongArray(), limit)
        }

        /** How many songs and sittings the last build read, for settings; null before the first. */
        internal fun size(): Pair<Int, Int>? = company?.let { it.songs to it.sittings }

        private fun start() {
            if (!started.compareAndSet(false, true)) return
            scope.launch(Dispatchers.IO) {
                try {
                    if (file.exists()) {
                        DataInputStream(file.inputStream().buffered()).use { input ->
                            builtAt = input.readInt()
                            company = SongCompany.read(input)
                        }
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "Song company not read: ${e.message}")
                }
                if (company == null || ledger.countListens() - builtAt >= REBUILD_LISTENS) buildWhenQuiet()
            }
        }

        @Synchronized
        private fun buildWhenQuiet() {
            if (building?.isActive == true) return
            building =
                scope.launch(Dispatchers.Default) {
                    while (isActive) {
                        waitForQuiet()
                        if (build()) break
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

        /** One build from the whole ledger; false when music started and it stopped, so it waits for the next quiet spell. */
        private suspend fun build(): Boolean {
            try {
                val count = ledger.countListens()
                val builder = SongCompanyBuilder()
                var offset = 0
                while (true) {
                    if (EnhancedMusicPlayerManager.playerState.value.isPlaying) return false
                    val rows = ledger.listensAndSkips(PAGE, offset)
                    rows
                        .filter { it.kind != SKIP && it.artist.isNotBlank() && it.title.isNotBlank() }
                        .forEach {
                            val id = it.videoId?.takeIf { id -> id.isNotBlank() && !MusicIds.isOffYouTube(id) }
                            builder.add(HistoryKeys.hash(HistoryKeys.trackKey(it.artist, it.title)), it.atMs, it.artist, it.title, id)
                        }
                    if (rows.size < PAGE) break
                    offset += PAGE
                }
                val built = builder.build()
                file.parentFile?.mkdirs()
                val temp = File(file.path + ".tmp")
                DataOutputStream(temp.outputStream().buffered()).use { out ->
                    out.writeInt(count)
                    built.write(out)
                }
                if (!temp.renameTo(file)) temp.copyTo(file, overwrite = true).also { temp.delete() }
                company = built
                builtAt = count
                Log.i(TAG, "song company built: ${built.songs} songs, ${built.sittings} sittings")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Song company not built", e)
            }
            return true
        }

        private companion object {
            const val TAG = "SongCompany"
            const val FILE_NAME = "song_company_v1.bin"
            const val PAGE = 20_000
            const val REBUILD_LISTENS = 300
            const val QUIET_MS = 30_000L
            const val CHECK_MS = 60L * 60 * 1000
            const val SKIP = "SKIP"
        }
    }
