package io.github.aedev.flow.innertube.pages

import io.github.aedev.flow.innertube.models.RadioBuilder
import io.github.aedev.flow.innertube.models.RadioChip
import io.github.aedev.flow.innertube.models.RadioChipGroup
import io.github.aedev.flow.innertube.models.RadioChipIcon
import io.github.aedev.flow.innertube.models.RadioSeed
import io.github.aedev.flow.innertube.models.RadioSeedKind
import io.github.aedev.flow.innertube.models.RadioTuningSection
import io.github.aedev.flow.innertube.models.RadioTuningStyle
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Reads `browse FEmusic_radio_builder` from ANDROID_MUSIC and turns the picks into the station id
 * YouTube's own app would open. WEB_REMIX answers a different dialog renderer, so this page needs
 * the mobile client.
 */
object RadioBuilderPage {
    private const val PREFIX = "RDAT"

    fun parse(root: JsonElement): RadioBuilder? {
        val model = root.findObject("musicRadioBuilderModel") ?: return null
        val tuning = model.obj("tuningPage")?.obj("data")
        val seeds =
            model
                .obj("seedGrid")
                ?.array("items")
                .orEmpty()
                .mapNotNull { item ->
                    val token = item.string("opaqueToken")?.takeIf { it.startsWith(PREFIX) } ?: return@mapNotNull null
                    RadioSeed(
                        title = item.string("title") ?: return@mapNotNull null,
                        thumbnail =
                            item
                                .obj("musicThumbnail")
                                ?.obj("image")
                                ?.array("sources")
                                ?.lastOrNull()
                                ?.string("url"),
                        token = token,
                        kind =
                            if (item.string("style") == "SELECTABLE_THUMBNAIL_ITEM_STYLE_ARTIST") {
                                RadioSeedKind.ARTIST
                            } else {
                                RadioSeedKind.SONG
                            },
                    )
                }
        if (seeds.isEmpty()) return null

        // "Medium" and "Blend" both use RDATz, so an initial value is a (id, label) pair.
        val initial =
            model
                .obj("formSchema")
                ?.obj("initialValues")
                ?.array("selectedChips")
                .orEmpty()
                .mapNotNull { chip -> chip.string("chipId")?.let { it to chip.string("chipLabel") } }

        val sections =
            tuning?.array("tuningSections").orEmpty().mapNotNull { section ->
                var chipStyle: String? = null
                val groups =
                    section.array("tuningChipGroups").orEmpty().mapNotNull { group ->
                        val chips =
                            group.array("chips").orEmpty().mapNotNull { chip ->
                                if (chipStyle == null) chipStyle = chip.string("chipStyle")
                                RadioChip(
                                    label = chip.string("chipLabel") ?: return@mapNotNull null,
                                    id = chip.string("chipId")?.takeIf { it.startsWith(PREFIX) } ?: return@mapNotNull null,
                                    icon =
                                        when (chip.string("iconVariant")) {
                                            "MUSIC_CHIP_ICON_VARIANT_FAMILIAR" -> RadioChipIcon.FAMILIAR
                                            "MUSIC_CHIP_ICON_VARIANT_BLEND" -> RadioChipIcon.BLEND
                                            "MUSIC_CHIP_ICON_VARIANT_DISCOVER" -> RadioChipIcon.DISCOVER
                                            else -> null
                                        },
                                )
                            }
                        if (chips.isEmpty()) return@mapNotNull null
                        val required = group.boolean("requiredChoice") == true
                        RadioChipGroup(
                            required = required,
                            chips = chips,
                            initialChipId =
                                chips.firstOrNull { chip -> (chip.id to chip.label) in initial }?.id
                                    ?: chips.firstOrNull()?.id?.takeIf { required },
                        )
                    }
                if (groups.isEmpty()) return@mapNotNull null
                RadioTuningSection(
                    title = section.string("sectionTitle").orEmpty(),
                    style =
                        when {
                            chipStyle?.contains("MEDIUM_ROUNDED") == true -> RadioTuningStyle.SEGMENTED
                            chipStyle?.contains("LARGE_ROUND") == true -> RadioTuningStyle.CIRCLES
                            else -> RadioTuningStyle.CHIPS
                        },
                    groups = groups,
                )
            }

        return RadioBuilder(
            title = model.string("title").orEmpty(),
            tuneLabel = model.obj("tuningPageButton")?.string("title"),
            tuningTitle = tuning?.string("title"),
            doneLabel = tuning?.obj("playbackButton")?.string("title"),
            seeds = seeds,
            sections = sections,
        )
    }

    /**
     * The Android radio id for selected seeds and chips. Chips go in the reverse of the page's
     * order, before artists; songs go last. A 13-character id needs a trailing `z` because YouTube
     * otherwise reads `RD` plus 11 characters as a video radio.
     */
    fun radioId(
        seedTokens: List<String>,
        selectedChipIds: List<String>,
    ): String? {
        val parts = seedTokens.map { it.removePrefix(PREFIX) }
        val artists = parts.filter { it.startsWith("a") }.map { it.drop(1).substringBeforeLast("E") }
        val songs = parts.filter { it.startsWith("v") }
        val genres = parts.filter { it.startsWith("G") }
        if (artists.isEmpty() && songs.isEmpty() && genres.isEmpty()) return null
        val codes =
            selectedChipIds
                .reversed()
                .map { it.removePrefix(PREFIX) }
                .filter { it.isNotEmpty() && it != "z" }
        val id =
            buildString {
                append(PREFIX)
                genres.forEach(::append)
                codes.forEach(::append)
                artists.forEachIndexed { index, artist ->
                    append(if (index == 0) 'a' else 'I')
                    append(artist)
                }
                if (artists.isNotEmpty()) append('E')
                songs.forEach(::append)
            }
        return if (id.length == 13) id + "z" else id
    }
}

private fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

private fun JsonElement?.array(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

private fun JsonElement?.string(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull

private fun JsonElement?.boolean(key: String): Boolean? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.booleanOrNull

private fun JsonElement?.findObject(key: String): JsonObject? =
    when (this) {
        is JsonObject -> (get(key) as? JsonObject) ?: values.firstNotNullOfOrNull { it.findObject(key) }
        is JsonArray -> firstNotNullOfOrNull { it.findObject(key) }
        else -> null
    }
