package io.github.aedev.flow.data.localmedia

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "LocalLibraryLoader"

/** Where the loader reads the device's media from; MediaStore in the app, a fake in tests. */
internal interface LocalMediaSource {
    /** Reads everything; may throw. */
    suspend fun read(): LocalLibrary

    /** A number that changes whenever the media changed, or null when the platform has none. */
    fun generation(): Long?

    /** Emits whenever a file was added, changed or removed, for as long as it is collected. */
    fun changes(): Flow<Unit>

    /** [read] finished with the slower work that can follow the first look; may throw. */
    suspend fun complete(read: LocalLibrary): LocalLibrary = read

    /** Brings the platform's index up to date with the files before a refresh reads it; may throw. */
    suspend fun reindex() = Unit
}

/**
 * Keeps the last read of [source] and reads again on open, on reported changes and on [refresh].
 * Every read runs under one lock and publishes into one state, so a refresh always ends, and clears
 * [refreshing], whether or not a screen is collecting when it finishes. Each good read is published
 * at once and again when [LocalMediaSource.complete] finishes with it, unless a newer read came first;
 * a failed read after a good one is published as that good read's files, marked failed.
 */
@OptIn(FlowPreview::class)
internal class LocalLibraryLoader(
    private val source: LocalMediaSource,
    private val scope: CoroutineScope,
    changeDebounceMs: Long,
    stopTimeoutMs: Long,
    // Fork (Jan 2): the least time between two reads for reported changes, see [library].
    minReloadGapMs: Long = 0L,
) {
    private val lock = Mutex()
    private val latest = MutableStateFlow<LocalLibrary?>(null)
    private var lastGood: LocalLibrary? = null

    /**
     * The read on screen, by identity, or the good read whose files a failed read carries. [latest]
     * cannot tell: a StateFlow keeps its old value when the new one is equal, so after a refresh that
     * read the same files it would still hold the earlier object and the newer read's finished tags
     * would never be published (ULTRA-027).
     */
    private var publishedRead: LocalLibrary? = null
    private var lastGoodGeneration: Long? = null

    /** Whether [lastGood]'s slower tag pass finished; one that threw gets another go on the next reload. */
    private var lastGoodCompleted = false
    private var refreshJob: Job? = null
    private var completion: Job? = null

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val library: Flow<LocalLibrary> =
        channelFlow {
            launch { reload(force = false) }
            // Fork (Jan 2): a bulk download reports every file it finishes. While reports keep coming the device is read at most
            // once per [minReloadGapMs], and once more after the last, instead of in full, tags and all, after every file.
            launch {
                source.changes().debounce(changeDebounceMs).conflate().collect {
                    reload(force = true)
                    delay(minReloadGapMs)
                }
            }
            launch { latest.filterNotNull().collect { send(it) } }
            awaitClose()
        }.shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMs, replayExpirationMillis = 0), replay = 1)

    fun refresh() {
        if (refreshJob?.isActive == true) return
        _refreshing.value = true
        refreshJob =
            scope.launch {
                try {
                    // Fork: an album that had no cover is looked at again, for art added since.
                    LocalArtworkFetcher.forgetMisses()
                    reindex()
                    reload(force = true)
                } finally {
                    _refreshing.value = false
                }
            }
    }

    private suspend fun reindex() {
        try {
            source.reindex()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Indexing the media library again failed", e)
        }
    }

    private suspend fun reload(force: Boolean) =
        lock.withLock {
            val generation = runCatching { source.generation() }.getOrNull()
            val previous = lastGood
            if (!force && previous != null && generation != null && generation == lastGoodGeneration) {
                publish(previous)
                if (!lastGoodCompleted && completion?.isActive != true) complete(previous)
                return@withLock
            }
            val loaded =
                try {
                    source.read()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Reading the media library failed", e)
                    LocalLibrary(failed = true)
                }
            if (!loaded.failed) {
                lastGood = loaded
                lastGoodGeneration = generation
                lastGoodCompleted = false
                complete(loaded)
            }
            // A read that fails after a good one still reports the failure, but carries the good
            // read's files, so the radio, stations and search don't see an empty device while
            // MediaStore is busy or restarting (ULTRA-028). The first read has nothing to carry.
            val carried = previous?.takeIf { loaded.failed }
            publish(carried?.copy(failed = true) ?: loaded, from = carried ?: loaded)
        }

    private fun publish(
        library: LocalLibrary,
        from: LocalLibrary = library,
    ) {
        latest.value = library
        publishedRead = from
    }

    private fun complete(read: LocalLibrary) {
        completion?.cancel()
        completion =
            scope.launch {
                val completed =
                    try {
                        source.complete(read)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Completing the media library failed", e)
                        return@launch
                    }
                lock.withLock {
                    if (lastGood !== read) return@withLock
                    lastGood = completed
                    lastGoodCompleted = true
                    // Still marked failed when a failed read is what carries these files on screen.
                    if (publishedRead === read) publish(if (latest.value?.failed == true) completed.copy(failed = true) else completed)
                }
            }
    }
}
