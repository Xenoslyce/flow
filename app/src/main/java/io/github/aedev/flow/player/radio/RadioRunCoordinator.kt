package io.github.aedev.flow.player.radio

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class RadioRunKind { START, REFILL, TUNE, STATION_CLAIM }

/** One launched radio job's identity, stamped with the generation it may publish under. */
internal data class RadioRunToken(
    val id: Long,
    val kind: RadioRunKind,
    val generation: Long,
    val loading: Boolean = true,
)

/**
 * Run/token/generation coordinator for the radio session (ULTRA-024 §2, Astra's smallest JVM
 * seam). It owns the start/refill/tune jobs, the generation fence and the derived loading state.
 *
 * Plain JVM: no Android, Main, Log or player access. Tokens are assigned before launch and
 * revoked synchronously on invalidation or kind cancellation, so a provider that ignores
 * cancellation and finishes late can never clear a newer run's loading or publish stale picks.
 */
internal class RadioRunCoordinator(
    private val scope: CoroutineScope,
    private val onLoading: (Boolean) -> Unit,
) {
    private val lock = Any()
    private var generation = 0L
    private var nextId = 1L
    private var loading = false
    private val tokens = LinkedHashMap<Long, RadioRunToken>()
    private val jobs = HashMap<RadioRunKind, Job>()

    fun generation(): Long = synchronized(lock) { generation }

    /** True while [token] is still active and its generation is the current one. */
    fun isCurrent(token: RadioRunToken): Boolean = synchronized(lock) { token.generation == generation && tokens.containsKey(token.id) }

    /**
     * Bumps the generation immediately and revokes every in-flight token. Loading clears until a
     * new run registers its own token.
     */
    fun invalidate(): Long =
        synchronized(lock) {
            generation++
            tokens.clear()
            updateLoadingLocked()
            generation
        }

    /** Cancels jobs of [kinds] and revokes their loading tokens immediately. */
    fun cancel(kinds: Set<RadioRunKind>) {
        val toCancel: List<Job>
        synchronized(lock) {
            toCancel = kinds.mapNotNull { jobs.remove(it) }
            val revoked = tokens.values.filter { it.kind in kinds }.map { it.id }
            revoked.forEach { tokens.remove(it) }
            updateLoadingLocked()
        }
        toCancel.forEach { it.cancel() }
    }

    fun isActive(kind: RadioRunKind): Boolean = synchronized(lock) { jobs[kind]?.isActive == true }

    /**
     * Registers a loading token synchronously, cancels/revokes [cancelKinds], then starts [block]
     * on [dispatcher] with that token. The token is removed on completion, failure or cancellation.
     */
    fun launch(
        kind: RadioRunKind,
        dispatcher: CoroutineDispatcher? = null,
        cancelKinds: Set<RadioRunKind> = emptySet(),
        loading: Boolean = true,
        block: suspend (RadioRunToken) -> Unit,
    ): RadioRunToken {
        val token: RadioRunToken
        val toCancel: List<Job>
        synchronized(lock) {
            toCancel = cancelKinds.mapNotNull { jobs.remove(it) }
            val revoked = tokens.values.filter { it.kind in cancelKinds }.map { it.id }
            revoked.forEach { tokens.remove(it) }
            token = RadioRunToken(nextId++, kind, generation, loading)
            tokens[token.id] = token
            updateLoadingLocked()
        }
        toCancel.forEach { it.cancel() }
        val job =
            scope.launch(dispatcher ?: kotlin.coroutines.EmptyCoroutineContext, start = CoroutineStart.LAZY) {
                block(token)
            }
        job.invokeOnCompletion { finish(token) }
        synchronized(lock) { jobs[kind] = job }
        job.start()
        return token
    }

    fun finish(token: RadioRunToken) {
        synchronized(lock) {
            tokens.remove(token.id)
            updateLoadingLocked()
        }
    }

    private fun updateLoadingLocked() {
        val active = tokens.values.any { it.loading }
        if (active != loading) {
            loading = active
            onLoading(active)
        }
    }
}
