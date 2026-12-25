/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.utils.foldForSearch
import java.util.IdentityHashMap

/** One category-tagged entry from an approved recipe or another catalog provider page. */
data class MediaCatalogItem(
    val category: VideoBrowseCategory,
    val entry: VideoCatalogEntry,
    val source: VideoCatalogSource = VideoCatalogSource.ANANTPLAY_RECIPE,
)

/**
 * Searchable metadata for one [VideoCatalogEntry.key] beyond what [VideoCatalogEntry] already
 * carries. Fill these fields when a provider supplies series, episode, channel, event or external
 * provider identifiers; [MediaCatalogSearch] never fetches or resolves any of them.
 */
data class MediaCatalogEntryMetadata(
    val identity: VideoCatalogIdentity? = null,
    val seriesTitle: String? = null,
    val episodeTitle: String? = null,
    val channelName: String? = null,
    val eventTitle: String? = null,
    val providerNames: List<String> = emptyList(),
    val aliases: List<String> = emptyList(),
)

/** Provider metadata keyed by [VideoCatalogEntry.key]. */
data class MediaCatalogMetadata(
    val entries: Map<String, MediaCatalogEntryMetadata> = emptyMap(),
) {
    companion object {
        val EMPTY = MediaCatalogMetadata()
    }
}

/** One ranked result: a grouping-identity row with every matching source choice preserved. */
data class MediaCatalogSearchResult(
    val group: VideoCatalogGroup,
    val categories: List<VideoBrowseCategory>,
    val sources: List<VideoCatalogSource>,
) {
    val key: String get() = group.key

    val primary: VideoCatalogEntry get() = group.primary

    val title: String get() = group.title

    val selections: List<VideoCatalogEntry> get() = group.selections
}

/**
 * In-memory, recipe-backed media search across all five browse categories.
 *
 * The index is built once from approved recipe catalog entries (or any caller-supplied
 * [MediaCatalogItem] list), then [MediaCatalogSearchIndex.search] is synchronous and never calls a
 * provider, the network, YouTube Search/Explore or a recipe resolver. Titles, channels and the
 * supplied metadata are folded with [foldForSearch], punctuation-normalized and ranked exact, then
 * prefix, word prefix, substring and finally all query words across fields; ties keep catalog
 * order. One-character queries only match exact fields; two- and three-character queries only
 * match exact fields or whole words, so short needles such as "alf" cannot match inside "half" or
 * "Alfred" unless a title actually says it. Verified [VideoCatalogIdentity] groups dedupe through
 * [VideoCatalogGrouping], keeping all selections and their original availability, format and
 * playback.
 */
object MediaCatalogSearch {
    /** Builds the index from every approved recipe category and pick currently in the catalog. */
    fun recipeCatalog(
        metadata: MediaCatalogMetadata = MediaCatalogMetadata.EMPTY,
        additionalItems: List<MediaCatalogItem> = emptyList(),
    ): MediaCatalogSearchIndex = index(items = recipeCatalogItems() + additionalItems, metadata = metadata)

    /**
     * Loads every approved recipe through the existing typed provider interface, one recipe at a
     * time and only with [VideoProviderInput.AnantPlayRecipe]/[VideoRecipeInput.Browse]. This is a
     * separate load step; [MediaCatalogSearchIndex.search] performs no provider calls.
     */
    suspend fun loadRecipeCatalog(
        provider: VideoCatalogProvider,
        metadata: MediaCatalogMetadata = MediaCatalogMetadata.EMPTY,
    ): MediaCatalogSearchIndex {
        val items = ArrayList<MediaCatalogItem>()
        for (category in VideoBrowseCategory.entries) {
            for (recipeId in AnantPlayRecipeCatalog.recipeIdsFor(category)) {
                val input =
                    VideoProviderInput.AnantPlayRecipe(
                        recipeId = recipeId,
                        input = VideoRecipeInput.Browse(category = category, query = ""),
                    )
                val page = provider.load(input)
                if (page is ProviderCatalogPage.Loaded) {
                    page.entries.forEach { entry ->
                        items +=
                            MediaCatalogItem(
                                category = category,
                                entry = entry,
                                source = page.source,
                            )
                    }
                }
            }
        }
        return index(items = items, metadata = metadata)
    }

    /** Builds a reusable index from already-loaded category entries and optional metadata. */
    fun index(
        items: List<MediaCatalogItem>,
        metadata: MediaCatalogMetadata = MediaCatalogMetadata.EMPTY,
    ): MediaCatalogSearchIndex {
        val allGroups = buildSearchableGroups(items, metadata)
        val byCategory =
            VideoBrowseCategory.entries.associateWith { category ->
                buildSearchableGroups(items.filter { it.category == category }, metadata)
            }
        return MediaCatalogSearchIndex(allGroups, byCategory)
    }

    private fun recipeCatalogItems(): List<MediaCatalogItem> =
        VideoBrowseCategory.entries.flatMap { category ->
            AnantPlayRecipeCatalog.recipeIdsFor(category).flatMap { recipeId ->
                AnantPlayRecipeCatalog
                    .entriesFor(
                        recipeId = recipeId,
                        input = VideoRecipeInput.Browse(category = category, query = ""),
                    ).map { entry ->
                        MediaCatalogItem(
                            category = category,
                            entry = entry,
                            source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        )
                    }
            }
        }
}

/** A reusable index over one catalog snapshot; [search] is local and allocation-light. */
class MediaCatalogSearchIndex internal constructor(
    private val allGroups: List<SearchableGroup>,
    private val byCategory: Map<VideoBrowseCategory, List<SearchableGroup>>,
) {
    /**
     * Returns matching groups best match first, preserving catalog order within equal ranks.
     * A blank query, an unmatched query or a category with no matches returns an empty list.
     */
    fun search(
        query: String,
        category: VideoBrowseCategory? = null,
    ): List<MediaCatalogSearchResult> {
        val forms = queryForms(query)
        if (forms.isEmpty()) return emptyList()
        val groups = if (category == null) allGroups else byCategory[category].orEmpty()
        return groups
            .mapNotNull { group ->
                val quality = bestQuality(group.fields, forms) ?: return@mapNotNull null
                ScoredGroup(group, quality)
            }.sortedWith(compareBy<ScoredGroup> { it.quality }.thenBy { it.group.order })
            .map { it.group.result }
    }
}

internal data class SearchableGroup(
    val result: MediaCatalogSearchResult,
    val fields: List<SearchField>,
    val order: Int,
)

internal data class SearchField(
    val facet: MediaSearchFacet,
    val text: String,
    /** An opaque id (a recipe hash, a provider's numeric id): found by the whole id only, never by a piece of it. */
    val exactOnly: Boolean = false,
)

internal enum class MediaSearchFacet {
    TITLE,
    SERIES,
    EPISODE,
    CHANNEL,
    EVENT,
    PROVIDER,
}

private data class ScoredGroup(
    val group: SearchableGroup,
    val quality: Int,
)

private data class QueryForm(
    val text: String,
    val words: List<String>,
)

private fun buildSearchableGroups(
    items: List<MediaCatalogItem>,
    metadata: MediaCatalogMetadata,
): List<SearchableGroup> {
    val entries = items.map(MediaCatalogItem::entry)
    val identities = LinkedHashMap<String, VideoCatalogIdentity>()
    for (entry in entries) {
        if (entry.key.isBlank() || identities.containsKey(entry.key)) continue
        val identity = metadata.entries[entry.key]?.identity ?: continue
        identities[entry.key] = identity
    }
    val groups = VideoCatalogGrouping.group(entries, identities)
    val groupOfKey = HashMap<String, Int>()
    val groupOfUnkeyedEntry = IdentityHashMap<VideoCatalogEntry, Int>()
    groups.forEachIndexed { index, group ->
        for (selection in group.selections) {
            if (selection.key.isNotBlank()) {
                groupOfKey.putIfAbsent(selection.key, index)
            } else {
                groupOfUnkeyedEntry[selection] = index
            }
        }
    }
    val categories = List(groups.size) { LinkedHashSet<VideoBrowseCategory>() }
    val sources = List(groups.size) { LinkedHashSet<VideoCatalogSource>() }
    for (item in items) {
        val index =
            if (item.entry.key.isNotBlank()) {
                groupOfKey[item.entry.key] ?: continue
            } else {
                groupOfUnkeyedEntry[item.entry] ?: continue
            }
        categories[index].add(item.category)
        sources[index].add(item.source)
    }
    return groups.mapIndexed { index, group ->
        SearchableGroup(
            result =
                MediaCatalogSearchResult(
                    group = group,
                    categories = categories[index].toList(),
                    sources = sources[index].toList(),
                ),
            fields = searchableFields(group, metadata),
            order = index,
        )
    }
}

private fun searchableFields(
    group: VideoCatalogGroup,
    metadata: MediaCatalogMetadata,
): List<SearchField> {
    val fields = LinkedHashSet<SearchField>()

    fun add(
        facet: MediaSearchFacet,
        raw: String?,
        exactOnly: Boolean = false,
    ) {
        val normalized = raw?.let(::normalizeText).orEmpty()
        if (normalized.isNotEmpty()) fields += SearchField(facet, normalized, exactOnly)
    }

    fun id(
        facet: MediaSearchFacet,
        raw: String?,
    ) = add(facet, raw, exactOnly = true)
    for (selection in group.selections) {
        add(MediaSearchFacet.TITLE, selection.title)
        add(MediaSearchFacet.CHANNEL, selection.channelName)
        when (val playback = selection.playback) {
            is VideoCatalogPlayback.AnantPlayRecipeStream -> {
                id(MediaSearchFacet.PROVIDER, playback.recipeId)
                when (val input = playback.input) {
                    is VideoRecipeInput.Title -> {
                        id(MediaSearchFacet.PROVIDER, input.titleId)
                    }

                    is VideoRecipeInput.Episode -> {
                        id(MediaSearchFacet.PROVIDER, input.episodeId)
                        id(MediaSearchFacet.EPISODE, input.episodeId)
                    }

                    is VideoRecipeInput.Live -> {
                        id(MediaSearchFacet.EVENT, input.eventId)
                    }

                    is VideoRecipeInput.Browse -> {
                        Unit
                    }
                }
            }

            is VideoCatalogPlayback.YouTubeVideo -> {
                id(MediaSearchFacet.PROVIDER, playback.video.id)
            }

            is VideoCatalogPlayback.YouTubePlaylist -> {
                id(MediaSearchFacet.PROVIDER, playback.playlistId)
            }

            is VideoCatalogPlayback.Unavailable -> {
                Unit
            }
        }
        val entryMetadata = metadata.entries[selection.key] ?: continue
        add(MediaSearchFacet.SERIES, entryMetadata.seriesTitle)
        add(MediaSearchFacet.EPISODE, entryMetadata.episodeTitle)
        add(MediaSearchFacet.CHANNEL, entryMetadata.channelName)
        add(MediaSearchFacet.EVENT, entryMetadata.eventTitle)
        entryMetadata.aliases.forEach { add(MediaSearchFacet.TITLE, it) }
        entryMetadata.providerNames.forEach { add(MediaSearchFacet.PROVIDER, it) }
        entryMetadata.identity?.let { identity ->
            id(MediaSearchFacet.PROVIDER, identity.workId)
            id(MediaSearchFacet.SERIES, identity.seriesId)
            id(MediaSearchFacet.CHANNEL, identity.channelId)
            id(MediaSearchFacet.EVENT, identity.eventId)
            id(MediaSearchFacet.PROVIDER, identity.recordingId)
            id(MediaSearchFacet.PROVIDER, identity.editionId)
            id(MediaSearchFacet.PROVIDER, identity.audioEditionId)
            addEpisodeNumbers(
                season = identity.seasonNumber,
                episode = identity.episodeNumber,
                absolute = identity.absoluteNumber,
                add = { value -> add(MediaSearchFacet.EPISODE, value) },
            )
            for ((namespace, providerId) in identity.providerIds) {
                add(MediaSearchFacet.PROVIDER, namespace)
                id(MediaSearchFacet.PROVIDER, providerId)
                id(MediaSearchFacet.PROVIDER, "$namespace:$providerId")
            }
        }
    }
    return fields.toList()
}

private fun addEpisodeNumbers(
    season: Int?,
    episode: Int?,
    absolute: Int?,
    add: (String) -> Unit,
) {
    val safeSeason = season?.takeIf { it >= 0 }
    val safeEpisode = episode?.takeIf { it >= 0 }
    val safeAbsolute = absolute?.takeIf { it >= 0 }
    if (safeSeason != null) {
        add("season $safeSeason")
        add("s$safeSeason")
        add("s${padTwo(safeSeason)}")
    }
    if (safeEpisode != null) {
        add("episode $safeEpisode")
        add("ep $safeEpisode")
        add("ep$safeEpisode")
        add("ep${padTwo(safeEpisode)}")
        add("e$safeEpisode")
        add("e${padTwo(safeEpisode)}")
    }
    if (safeSeason != null && safeEpisode != null) {
        add("season $safeSeason episode $safeEpisode")
        add("s${safeSeason}e$safeEpisode")
        add("s${padTwo(safeSeason)}e${padTwo(safeEpisode)}")
        add("${safeSeason}x$safeEpisode")
        add("${safeSeason}x${padTwo(safeEpisode)}")
    }
    if (safeAbsolute != null) {
        add("absolute $safeAbsolute")
        add("episode $safeAbsolute")
        add("ep $safeAbsolute")
        add("ep$safeAbsolute")
        add("e$safeAbsolute")
        add("e${padTwo(safeAbsolute)}")
    }
}

private fun padTwo(value: Int): String = value.toString().padStart(2, '0')

private fun bestQuality(
    fields: List<SearchField>,
    forms: List<QueryForm>,
): Int? {
    var best: Int? = null
    for (form in forms) {
        for (field in fields) {
            val quality =
                (if (field.exactOnly) QUALITY_EXACT.takeIf { field.text == form.text } else matchQuality(form.text, field.text)) ?: continue
            val current = best
            if (current == null || quality < current) best = quality
        }
        if (best == QUALITY_EXACT) return best
    }
    if (best == null) {
        val allWordsMatch =
            forms.any { form ->
                form.text.length >= MIN_PARTIAL_QUERY_LENGTH &&
                    form.words.size > 1 &&
                    form.words.all { word -> fields.any { it.text.contains(word) && (!it.exactOnly || it.text == word) } }
            }
        if (allWordsMatch) best = QUALITY_ALL_WORDS
    }
    return best
}

/** 0 exact field, 1 prefix, 2 word prefix, 3 substring, 4 every query word somewhere. */
private fun matchQuality(
    needle: String,
    field: String,
): Int? {
    if (needle.isEmpty() || field.isEmpty()) return null
    if (field == needle) return QUALITY_EXACT
    if (needle.length < MIN_PARTIAL_QUERY_LENGTH) {
        if (needle.length < 2) return null
        val index = wholeWordIndex(field, needle) ?: return null
        return if (index == 0) QUALITY_PREFIX else QUALITY_WORD_PREFIX
    }
    if (field.startsWith(needle)) return QUALITY_PREFIX
    var index = field.indexOf(needle)
    if (index < 0) return null
    while (index >= 0) {
        if (index > 0 && field[index - 1] == ' ') return QUALITY_WORD_PREFIX
        index = field.indexOf(needle, index + 1)
    }
    return QUALITY_SUBSTRING
}

private fun wholeWordIndex(
    field: String,
    needle: String,
): Int? {
    var index = field.indexOf(needle)
    while (index >= 0) {
        val end = index + needle.length
        val startsWord = index == 0 || field[index - 1] == ' '
        val endsWord = end == field.length || field[end] == ' '
        if (startsWord && endsWord) return index
        index = field.indexOf(needle, index + 1)
    }
    return null
}

private fun queryForms(query: String): List<QueryForm> {
    if (query.isBlank()) return emptyList()
    val texts = LinkedHashSet<String>()
    normalizeText(query).takeIf(String::isNotEmpty)?.let(texts::add)
    normalizeText(canonicalEpisodeQuery(query)).takeIf(String::isNotEmpty)?.let(texts::add)
    return texts.map { text ->
        QueryForm(
            text = text,
            words = text.split(' ').filter(String::isNotEmpty),
        )
    }
}

private fun canonicalEpisodeQuery(query: String): String {
    val folded = query.foldForSearch()
    val seasonEpisode =
        SeasonEpisodeQuery.replace(folded) { match ->
            "season ${match.groupValues[1]} episode ${match.groupValues[2]}"
        }
    return CrossEpisodeQuery.replace(seasonEpisode) { match ->
        "season ${match.groupValues[1]} episode ${match.groupValues[2]}"
    }
}

private fun normalizeText(value: String): String {
    val folded = value.foldForSearch()
    val result = StringBuilder(folded.length)
    var pendingSpace = false
    for (character in folded) {
        when {
            character == '\'' || character == '\u2019' -> {
                Unit
            }

            character.isLetterOrDigit() -> {
                if (pendingSpace && result.isNotEmpty()) result.append(' ')
                result.append(character)
                pendingSpace = false
            }

            else -> {
                pendingSpace = true
            }
        }
    }
    return result.toString()
}

private const val MIN_PARTIAL_QUERY_LENGTH = 4

private const val QUALITY_EXACT = 0
private const val QUALITY_PREFIX = 1
private const val QUALITY_WORD_PREFIX = 2
private const val QUALITY_SUBSTRING = 3
private const val QUALITY_ALL_WORDS = 4

private val SeasonEpisodeQuery = Regex("""\bs\s*0*(\d{1,2})\s*e\s*0*(\d{1,3})\b""", RegexOption.IGNORE_CASE)
private val CrossEpisodeQuery = Regex("""\b0*(\d{1,2})\s*x\s*0*(\d{1,3})\b""", RegexOption.IGNORE_CASE)
