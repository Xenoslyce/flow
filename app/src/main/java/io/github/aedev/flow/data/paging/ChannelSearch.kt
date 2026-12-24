package io.github.aedev.flow.data.paging

import io.github.aedev.flow.data.local.ContentType
import io.github.aedev.flow.data.local.SearchFilter
import io.github.aedev.flow.data.model.Channel
import io.github.aedev.flow.data.model.distinctByNonBlankKey
import io.github.aedev.flow.innertube.YouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val MAX_RESULTS = 15
private const val CHANNEL_ID_PREFIX = "UC"

/**
 * The first page of channels matching a query, from the same InnerTube search the Search tab runs.
 * Only `UC…` ids come back: a handle is not a browse id, and a subscription stored under one never
 * gets a feed.
 */
class ChannelSearch
    @Inject
    constructor() {
        /** The search itself didn't run (no connection, a refused request), as opposed to finding nothing. */
        class Failed(
            cause: Throwable,
        ) : Exception(cause)

        suspend fun search(query: String): List<Channel> =
            withContext(Dispatchers.IO) {
                YouTube
                    .videoSearch(query, SearchFilter(contentType = ContentType.CHANNELS).toSearchParams())
                    .map { page ->
                        page
                            .toResultItems(shortsEnabled = false)
                            .filterIsInstance<SearchResultItem.ChannelResult>()
                            .map { it.channel }
                    }.getOrElse { error ->
                        // Fork: a failed search says so; callers that only want results catch it.
                        if (error is CancellationException) throw error
                        throw Failed(error)
                    }.filter { it.id.startsWith(CHANNEL_ID_PREFIX) }
                    .distinctByNonBlankKey(Channel::id)
                    .take(MAX_RESULTS)
            }
    }
