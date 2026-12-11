package io.github.aedev.flow.data.podcasts

import io.github.aedev.flow.data.podcasts.youtube.YouTubePodcastRef
import io.github.aedev.flow.data.podcasts.youtube.YouTubePodcastSource
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Every followed feed's episodes, by its store key: an RSS address, or a YouTube playlist, album or
 * channel ([YouTubePodcastRef.key]). A feed is fetched once per run unless a refresh asks again.
 */
@Singleton
class PodcastFeeds
    @Inject
    constructor(
        private val http: OkHttpClient,
    ) {
        private val cache = ConcurrentHashMap<String, PodcastFeed>()

        /** The feed behind [key], from this run's cache unless [refresh]; null when it has no episodes or failed. */
        suspend fun load(
            key: String,
            refresh: Boolean = false,
        ): PodcastFeed? {
            if (!refresh) cache[key]?.let { return it }
            val feed = fetch(key) ?: return null
            cache[key] = feed
            return feed
        }

        fun forget(key: String) {
            cache.remove(key)
        }

        private suspend fun fetch(key: String): PodcastFeed? =
            withContext(PerformanceDispatcher.networkIO) {
                try {
                    val youTube = YouTubePodcastRef.fromKey(key)
                    if (youTube != null) {
                        YouTubePodcastSource.load(youTube)
                    } else {
                        http.newCall(Request.Builder().url(key).build()).execute().use { response ->
                            if (!response.isSuccessful) return@use null
                            PodcastFeedParser.parse(response.body.string()).takeIf { it.episodes.isNotEmpty() }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
    }
