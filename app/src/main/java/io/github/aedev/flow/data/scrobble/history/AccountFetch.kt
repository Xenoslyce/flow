package io.github.aedev.flow.data.scrobble.history

import io.github.aedev.flow.data.scrobble.AccountHistoryPage
import kotlinx.coroutines.delay

/** What paging an account brought in, and whether every page arrived. */
internal class AccountFetch(
    val batch: HistoryBatch,
    val complete: Boolean,
)

/**
 * Fork (Milestone 2, A0): pages a signed-in account's whole history, scrobbles first and then loved
 * tracks, into one batch that learns like an export file. A page that still fails after a few tries
 * ends that list early; the plays already read are kept, and a later import fetches the rest without
 * counting anything twice, since imports dedupe against what was learned before.
 */
internal suspend fun fetchAccountHistory(
    pageOf: suspend (loved: Boolean, page: Int) -> Result<AccountHistoryPage>,
    progress: (page: Int, pages: Int) -> Unit,
    pauseMs: Long = PAGE_PAUSE_MS,
): AccountFetch {
    val batch = HistoryBatch()
    val reader = LastFmHistoryReader(batch)
    var complete = true
    for (loved in listOf(false, true)) {
        var page = 1
        var pages = 1
        while (page <= pages) {
            val read = withRetries(pauseMs) { pageOf(loved, page) }
            if (read == null) {
                complete = false
                break
            }
            pages = read.pages.coerceIn(1, MAX_PAGES)
            reader.read(read.body)
            if (!loved) progress(page, pages)
            page++
            // Last.fm asks for no more than a few calls a second; a full history is hundreds of pages.
            delay(pauseMs)
        }
    }
    reader.finish()
    return AccountFetch(batch, complete)
}

private suspend fun withRetries(
    pauseMs: Long,
    call: suspend () -> Result<AccountHistoryPage>,
): AccountHistoryPage? {
    repeat(TRIES) { attempt ->
        call().getOrNull()?.let { return it }
        if (attempt < TRIES - 1) delay(pauseMs * RETRY_BACKOFF * (attempt + 1))
    }
    return null
}

private const val PAGE_PAUSE_MS = 250L
private const val TRIES = 3
private const val RETRY_BACKOFF = 8

// 200 scrobbles a page: two million plays, far past any real account.
private const val MAX_PAGES = 10_000
