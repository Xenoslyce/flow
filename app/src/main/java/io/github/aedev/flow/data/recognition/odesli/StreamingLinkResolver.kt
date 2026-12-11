package io.github.aedev.flow.data.recognition.odesli

import io.github.aedev.flow.utils.StreamingLink
import io.github.aedev.flow.utils.parseStreamingLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/** Finds the YouTube Music page of a Spotify, Apple Music or Deezer song or album through song.link. */
@Singleton
class StreamingLinkResolver
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val odesli: OdesliClient,
    ) {
        /** A YouTube Music or YouTube link for [link], or null when song.link has no match. */
        suspend fun youtubeUrl(link: StreamingLink): String? {
            val full = if (link.isShort) expand(link.url)?.let(::parseStreamingLink)?.takeUnless { it.isShort } else link
            return full?.let { odesli.youtubeUrlFor(it.url) }
        }

        /** Where a share redirect lands; only the final address is read, the page itself is not kept. */
        private suspend fun expand(url: String): String? =
            withContext(Dispatchers.IO) {
                runCatching {
                    okHttpClient
                        .newCall(
                            Request
                                .Builder()
                                .url(url)
                                .head()
                                .build(),
                        ).execute()
                        .use { it.request.url.toString() }
                }.getOrNull()
            }
    }
