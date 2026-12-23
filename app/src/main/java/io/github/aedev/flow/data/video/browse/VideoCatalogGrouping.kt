/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * Verified metadata identity for a catalog selection.
 *
 * Every value is supplied by a metadata source; nothing is inferred from a title or channel name
 * and no identifier is synthesized here. [providerIds] are verified external IDs for the same
 * work, not a selection's playback key (that stays on [VideoCatalogEntry.key]). Two selections
 * only share a row when every normalized field matches, so unknown or conflicting episode,
 * season, edition, audio, channel, event or recording metadata abstains instead of merging.
 */
data class VideoCatalogIdentity(
    val workId: String? = null,
    val seriesId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val absoluteNumber: Int? = null,
    val recordingId: String? = null,
    val eventId: String? = null,
    val editionId: String? = null,
    val audioEditionId: String? = null,
    val channelId: String? = null,
    val providerIds: Map<String, String> = emptyMap(),
)

/**
 * One unified catalog row. [selections] are the original provider entries, untouched, in input
 * order; [primary] is the first selection with a playable target, otherwise the first upcoming
 * selection, otherwise the first selection. Availability, format, note and playback metadata are
 * therefore preserved per selection, including unavailable, live and replay rows.
 */
data class VideoCatalogGroup(
    val key: String,
    val identity: VideoCatalogIdentity?,
    val selections: List<VideoCatalogEntry>,
) {
    init {
        require(selections.isNotEmpty()) { "A catalog group needs at least one selection" }
    }

    val primary: VideoCatalogEntry =
        selections.firstOrNull { it.hasPlayableTarget() }
            ?: selections.firstOrNull { it.availability == VideoEntryAvailability.UPCOMING }
            ?: selections.first()

    val title: String get() = primary.title

    val hasMultipleSelections: Boolean get() = selections.size > 1
}

/**
 * Pure grouping for existing catalog entries. Entries with a usable verified identity are grouped
 * by that complete identity; entries without one keep their own stable [VideoCatalogEntry.key] as
 * a one-entry row. Titles are never compared, and no provider or metadata lookup happens here.
 */
object VideoCatalogGrouping {
    fun group(entries: List<VideoCatalogEntry>): List<VideoCatalogGroup> = group(entries, emptyMap())

    fun group(
        entries: List<VideoCatalogEntry>,
        identities: Map<String, VideoCatalogIdentity>,
    ): List<VideoCatalogGroup> {
        val grouped = LinkedHashMap<GroupKey, MutableList<VideoCatalogEntry>>()
        val seenEntryKeys = HashSet<String>()
        for ((index, entry) in entries.withIndex()) {
            if (entry.key.isNotBlank() && !seenEntryKeys.add(entry.key)) continue
            val identity = identities[entry.key]?.normalizedOrNull()
            val groupKey =
                if (identity != null) {
                    GroupKey.Verified(identity)
                } else if (entry.key.isNotBlank()) {
                    GroupKey.EntryKey(entry.key)
                } else {
                    GroupKey.Unkeyed(index)
                }
            grouped.getOrPut(groupKey) { ArrayList() } += entry
        }
        return grouped.map { (groupKey, selections) ->
            when (groupKey) {
                is GroupKey.Verified -> {
                    VideoCatalogGroup(
                        key = "metadata:${groupKey.identity.groupingKey()}",
                        identity = groupKey.identity,
                        selections = selections.toList(),
                    )
                }

                is GroupKey.EntryKey -> {
                    VideoCatalogGroup(
                        key = groupKey.key,
                        identity = null,
                        selections = selections.toList(),
                    )
                }

                is GroupKey.Unkeyed -> {
                    VideoCatalogGroup(
                        key = "",
                        identity = null,
                        selections = selections.toList(),
                    )
                }
            }
        }
    }

    private sealed interface GroupKey {
        data class Verified(
            val identity: VideoCatalogIdentity,
        ) : GroupKey

        data class EntryKey(
            val key: String,
        ) : GroupKey

        data class Unkeyed(
            val index: Int,
        ) : GroupKey
    }
}

private fun VideoCatalogEntry.hasPlayableTarget(): Boolean =
    availability != VideoEntryAvailability.UNAVAILABLE &&
        availability != VideoEntryAvailability.UPCOMING &&
        playback != VideoCatalogPlayback.Unavailable

private fun VideoCatalogIdentity.normalizedOrNull(): VideoCatalogIdentity? {
    if (listOfNotNull(seasonNumber, episodeNumber, absoluteNumber).any { it < 0 }) return null
    val normalized =
        VideoCatalogIdentity(
            workId = workId.cleanId(),
            seriesId = seriesId.cleanId(),
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            absoluteNumber = absoluteNumber,
            recordingId = recordingId.cleanId(),
            eventId = eventId.cleanId(),
            editionId = editionId.cleanId(),
            audioEditionId = audioEditionId.cleanId(),
            channelId = channelId.cleanId(),
            providerIds =
                providerIds
                    .mapNotNull { (namespace, id) ->
                        val cleanNamespace = namespace.cleanId() ?: return@mapNotNull null
                        val cleanId = id.cleanId() ?: return@mapNotNull null
                        cleanNamespace to cleanId
                    }.sortedWith(compareBy({ it.first }, { it.second }))
                    .toMap(),
        )
    return normalized.takeIf(VideoCatalogIdentity::hasReliableContentIdentity)
}

private fun VideoCatalogIdentity.hasReliableContentIdentity(): Boolean =
    workId != null ||
        recordingId != null ||
        eventId != null ||
        (seriesId != null && (episodeNumber != null || absoluteNumber != null)) ||
        providerIds.isNotEmpty()

private fun VideoCatalogIdentity.groupingKey(): String =
    buildString {
        appendIdentityField("work", workId)
        appendIdentityField("series", seriesId)
        appendIdentityField("season", seasonNumber)
        appendIdentityField("episode", episodeNumber)
        appendIdentityField("absolute", absoluteNumber)
        appendIdentityField("recording", recordingId)
        appendIdentityField("event", eventId)
        appendIdentityField("edition", editionId)
        appendIdentityField("audio", audioEditionId)
        appendIdentityField("channel", channelId)
        append("providers:")
        append(providerIds.size)
        append('{')
        for ((namespace, id) in providerIds) {
            appendIdentityValue(namespace)
            appendIdentityValue(id)
        }
        append('}')
    }

private fun StringBuilder.appendIdentityField(
    name: String,
    value: Any?,
) {
    if (value == null) return
    val text = value.toString()
    append(name)
        .append('=')
        .append(text.length)
        .append(':')
        .append(text)
        .append('|')
}

private fun StringBuilder.appendIdentityValue(value: String) {
    append(value.length).append(':').append(value).append(',')
}

private fun String?.cleanId(): String? = this?.trim()?.takeIf(String::isNotEmpty)
