package io.github.aedev.flow.data.podcasts

import android.util.Log
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** Parses RSS podcast feeds, including the iTunes duration and image extensions, with the platform XML parser. */
object PodcastFeedParser {
    private const val TAG = "PodcastFeedParser"

    /** Feeds list newest episodes first; keeping a bounded head also bounds what the store can hold. */
    const val MAX_EPISODES = 100

    /** Returns [PodcastFeed.EMPTY] when there is no XML, or what was read before malformed markup. */
    fun parse(xml: String): PodcastFeed =
        try {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = true
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            readFeed(parser)
        } catch (e: Exception) {
            Log.e(TAG, "Could not create the podcast feed parser", e)
            PodcastFeed.EMPTY
        }

    /** Separate from [parse] so a real parser implementation can be supplied by tests. */
    internal fun readFeed(parser: XmlPullParser): PodcastFeed {
        val episodes = mutableListOf<PodcastEpisode>()
        val seenIds = HashSet<String>()
        var showTitle: String? = null
        var showDescription: String? = null
        var showArtwork: String? = null
        var showWebsite: String? = null
        var insideChannel = false
        var insideChannelImage = false
        var insideItem = false
        var item = MutableEpisode()
        try {
            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT && episodes.size < MAX_EPISODES) {
                val tag =
                    if (eventType == XmlPullParser.START_TAG || eventType == XmlPullParser.END_TAG) {
                        parser.name
                    } else {
                        null
                    }
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when {
                            tag.equals("channel", ignoreCase = true) -> {
                                insideChannel = true
                            }

                            tag.equals("item", ignoreCase = true) && insideChannel -> {
                                insideItem = true
                                item = MutableEpisode()
                            }

                            tag.equals("image", ignoreCase = true) && insideChannel -> {
                                val href = parser.getAttributeValue(null, "href")
                                if (insideItem) {
                                    if (!href.isNullOrBlank()) item.artworkUrl = item.artworkUrl ?: href
                                } else if (!href.isNullOrBlank()) {
                                    showArtwork = href
                                } else {
                                    insideChannelImage = true
                                }
                            }

                            tag.equals("url", ignoreCase = true) && insideChannelImage && !insideItem -> {
                                showArtwork = parser.nextText().takeIf { it.isNotBlank() } ?: showArtwork
                            }

                            insideItem -> {
                                readItemTag(parser, tag, item)
                            }

                            insideChannel -> {
                                when {
                                    tag.equals("title", ignoreCase = true) && showTitle == null -> {
                                        showTitle = parser.nextText()
                                    }

                                    tag.equals("description", ignoreCase = true) && showDescription == null -> {
                                        showDescription = parser.nextText()
                                    }

                                    // atom:link shares the local name; only the plain RSS link holds the website.
                                    tag.equals("link", ignoreCase = true) && parser.namespace.isNullOrEmpty() && showWebsite == null -> {
                                        showWebsite = parser.nextText().trim().takeIf { it.isNotEmpty() }
                                    }
                                }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        when {
                            tag.equals("item", ignoreCase = true) && insideItem -> {
                                insideItem = false
                                item.build()?.let { episode ->
                                    if (seenIds.add(episode.id)) episodes += episode
                                }
                            }

                            tag.equals("image", ignoreCase = true) -> {
                                insideChannelImage = false
                            }

                            tag.equals("channel", ignoreCase = true) -> {
                                insideChannel = false
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing podcast feed XML", e)
        }
        return PodcastFeed(
            title = showTitle?.takeIf { it.isNotBlank() }.orEmpty(),
            description = showDescription?.takeIf { it.isNotBlank() }.orEmpty(),
            artworkUrl = showArtwork?.takeIf { it.isNotBlank() },
            websiteUrl = showWebsite?.takeIf { it.isNotBlank() },
            episodes = episodes,
        )
    }

    private fun readItemTag(
        parser: XmlPullParser,
        tag: String?,
        item: MutableEpisode,
    ) {
        when {
            tag.equals("title", ignoreCase = true) && item.title == null -> {
                item.title = parser.nextText()
            }

            tag.equals("description", ignoreCase = true) && item.description == null -> {
                item.description = parser.nextText()
            }

            tag.equals("summary", ignoreCase = true) && item.description == null -> {
                item.description = parser.nextText()
            }

            tag.equals("guid", ignoreCase = true) && item.id == null -> {
                item.id = parser.nextText()
            }

            tag.equals("enclosure", ignoreCase = true) && item.audioUrl == null -> {
                item.audioUrl = parser.getAttributeValue(null, "url")
            }

            tag.equals("pubDate", ignoreCase = true) && item.publishedAtMillis == 0L -> {
                item.publishedAtMillis = parsePublishedAt(parser.nextText())
            }

            tag.equals("duration", ignoreCase = true) && item.durationMs == 0L -> {
                item.durationMs = parseDurationMs(parser.nextText())
            }
        }
    }

    private fun parsePublishedAt(value: String?): Long {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return 0L
        val rfc1123 = text.replace("UTC", "GMT", ignoreCase = true)
        return runCatching { OffsetDateTime.parse(rfc1123, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }
            .recoverCatching { Instant.parse(text) }
            .getOrNull()
            ?.toEpochMilli()
            ?: 0L
    }

    /** Accepts RSS seconds, fractional ones included, and the `HH:MM:SS` and `MM:SS` forms used by iTunes. */
    internal fun parseDurationMs(value: String?): Long {
        var seconds = 0.0
        for (part in value?.trim().orEmpty().split(':')) {
            val segment = part.trim().toDoubleOrNull() ?: return 0L
            if (segment < 0.0 || segment.isNaN() || segment.isInfinite()) return 0L
            seconds = seconds * 60 + segment
        }
        return (seconds * 1000).toLong()
    }

    private class MutableEpisode {
        var id: String? = null
        var title: String? = null
        var audioUrl: String? = null
        var description: String? = null
        var artworkUrl: String? = null
        var durationMs: Long = 0L
        var publishedAtMillis: Long = 0L

        fun build(): PodcastEpisode? {
            val url = audioUrl?.takeIf { it.isNotBlank() } ?: return null
            return PodcastEpisode(
                id = id?.takeIf { it.isNotBlank() } ?: url,
                title = title?.takeIf { it.isNotBlank() } ?: return null,
                audioUrl = url,
                description = description.orEmpty(),
                artworkUrl = artworkUrl?.takeIf { it.isNotBlank() },
                durationMs = durationMs,
                publishedAtMillis = publishedAtMillis,
            )
        }
    }
}
