/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.Instant

internal class OtcsNativeAdapter : NativeVideoProviderAdapter {
    override val provider: NativeVideoProvider = NativeVideoProvider.OTCS
    private val policy = NativeProviderPolicies.forProvider(provider)

    override suspend fun loadCatalog(
        fetcher: RecipePageFetcher,
        now: Instant,
    ): NativeCatalogResult =
        catalogCall {
            val schedule = fetcher.fetchSuspending(provider.recipeId, SCHEDULE_URL)
            NativeCatalogResult.Loaded(parseOtcsCatalogPage(schedule))
        }

    override suspend fun resolvePlayback(
        fetcher: RecipePageFetcher,
        input: VideoRecipeInput,
        now: Instant,
    ): NativePlaybackResolution =
        playbackCall {
            val live = input as? VideoRecipeInput.Live ?: return@playbackCall unsupported()
            if (live.category != VideoBrowseCategory.LIVE_TV || live.eventId != LIVE_EVENT_ID) {
                return@playbackCall unsupported()
            }
            val rootUrl =
                policy.allowedPageUrl("https://otcs.minuspoint.com/")
                    ?: return@playbackCall invalid()
            val html = fetcher.fetchSuspending(provider.recipeId, rootUrl)
            val unescaped = unescapeEmbedded(html)
            if (!unescaped.contains("/hls/0/stream.m3u8")) return@playbackCall invalid()
            val allowed =
                policy.allowedPlaybackUrl("https://otcs.minuspoint.com/hls/0/stream.m3u8")
                    ?: return@playbackCall invalid()
            NativePlaybackResolution.Ready(
                provider = provider,
                input = live,
                mediaUrl = allowed,
                format = NativeVideoFormat.HLS_TS,
                isLive = true,
            )
        }

    private fun unsupported() = NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT)

    private fun invalid() = NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)

    private companion object {
        const val SCHEDULE_URL = "https://otcs.minuspoint.com/schedule.json"
        const val LIVE_EVENT_ID = "live"
        const val CHANNEL_NAME = "The Old Timey Computer Show"
    }
}

internal fun parseOtcsCatalogPage(raw: String): NativeCatalogPage {
    val provider = NativeVideoProvider.OTCS
    if (raw.isBlank() || raw.length > MAX_NATIVE_PAGE_CHARS) {
        return NativeCatalogPage(provider, emptyList(), NativeVideoFormat.HLS_TS)
    }
    val root = parseNativeJsonObject(raw) ?: throw RecipePageInvalidException()
    val comingUpNext = root.arrayField("coming_up_next") ?: JsonArray(emptyList())
    val previousFiles = root.arrayField("previous_files") ?: JsonArray(emptyList())
    if (root.arrayField("coming_up_next") == null && root.arrayField("previous_files") == null) {
        throw RecipePageInvalidException()
    }
    val videoStart = root.stringField("video_start_time")
    val upcomingEntries = parseOtcsEntries(comingUpNext)
    val current = upcomingEntries.firstOrNull { it.time == videoStart } ?: upcomingEntries.firstOrNull()
    val records = ArrayList<ProviderCatalogRecord>()
    val seen = HashSet<String>()
    val channelName = OtcsPatterns.CHANNEL_NAME
    val liveTitle = current?.name?.takeIf { it.isNotBlank() } ?: channelName
    val liveId = "live"
    records +=
        ProviderCatalogRecord(
            recipeId = provider.recipeId,
            stableId = liveId,
            providerContentId = liveId,
            kind = ProviderMediaKind.LIVE_PROGRAM,
            title = liveTitle,
            channelName = channelName,
            durationSeconds = current?.lengthSeconds ?: 0,
            availability = VideoEntryAvailability.LIVE,
            format = VideoEntryFormat.ORIGINAL_LIVE,
            showTitle = channelName,
            aliases = listOfNotNull(channelName.takeIf { current != null && liveTitle != channelName }),
        )
    seen += liveId
    upcomingEntries.forEach { entry ->
        if (entry == current) return@forEach
        addOtcsScheduleRecord(records, seen, entry, "upcoming", VideoEntryAvailability.UPCOMING)
    }
    parseOtcsEntries(previousFiles).forEach { entry ->
        addOtcsScheduleRecord(records, seen, entry, "previous", VideoEntryAvailability.UNAVAILABLE)
    }
    return NativeCatalogPage(
        provider = provider,
        records = records,
        mediaFormat = NativeVideoFormat.HLS_TS,
        category = VideoBrowseCategory.LIVE_TV,
    )
}

private data class OtcsScheduleEntry(
    val key: String,
    val name: String,
    val time: String,
    val lengthSeconds: Int,
)

private fun parseOtcsEntries(array: JsonArray): List<OtcsScheduleEntry> =
    array
        .asSequence()
        .mapNotNull { element -> element as? JsonObject }
        .filter { entry -> entry.stringField("type") == "normal" }
        .mapNotNull { entry ->
            val name = cleanText(entry.stringField("name").orEmpty())
            if (name.isBlank()) return@mapNotNull null
            val unixtime =
                entry.numberDoubleField("unixtime")?.takeIf { it > 0.0 }?.toLong()
                    ?: return@mapNotNull null
            val length = entry.numberIntField("length")?.takeIf { it > 0 } ?: return@mapNotNull null
            OtcsScheduleEntry(
                key = unixtime.toString(),
                name = name,
                time = entry.stringField("time").orEmpty(),
                lengthSeconds = length,
            )
        }.distinctBy { it.key }
        .toList()

private fun addOtcsScheduleRecord(
    records: MutableList<ProviderCatalogRecord>,
    seen: MutableSet<String>,
    entry: OtcsScheduleEntry,
    prefix: String,
    availability: VideoEntryAvailability,
) {
    val stableId = "$prefix-${entry.key}"
    if (!seen.add(stableId)) return
    records +=
        ProviderCatalogRecord(
            recipeId = NativeVideoProvider.OTCS.recipeId,
            stableId = stableId,
            providerContentId = entry.key,
            kind = ProviderMediaKind.LIVE_PROGRAM,
            title = entry.name,
            channelName = OtcsPatterns.CHANNEL_NAME,
            durationSeconds = entry.lengthSeconds,
            availability = availability,
            format = VideoEntryFormat.ORIGINAL_LIVE,
            showTitle = OtcsPatterns.CHANNEL_NAME,
        )
}

private object OtcsPatterns {
    const val CHANNEL_NAME = "The Old Timey Computer Show"
}
