/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

internal fun redBullManifestUrl(contentId: String): String =
    "https://play.redbull.com/main/v1/rbtv/en/us/personal_computer/http/$contentId.m3u8?device_group=group_5"

internal fun redBullContentObject(
    id: String,
    slug: String,
    title: String,
    contentType: String,
    type: String = "video",
    durationMs: Long? = null,
    playable: Boolean? = null,
    showName: String? = null,
    season: Int? = null,
    episode: Int? = null,
    subheading: String? = null,
    badges: List<String> = emptyList(),
    links: List<String> = emptyList(),
): String {
    val fields = ArrayList<String>()

    fun stringField(
        name: String,
        value: String,
    ) {
        fields += "\"$name\":\"${testJsonString(value)}\""
    }
    stringField("id", id)
    stringField("uri_slug", slug)
    stringField("title", title)
    stringField("type", type)
    stringField("content_type", contentType)
    if (durationMs != null) fields += "\"duration\":$durationMs"
    if (playable != null) fields += "\"playable\":$playable"
    if (showName != null) stringField("show_name", showName)
    if (season != null) fields += "\"season_number\":$season"
    if (episode != null) fields += "\"episode_number\":$episode"
    if (subheading != null) stringField("subheading", subheading)
    if (badges.isNotEmpty()) {
        fields +=
            "\"badges\":[${badges.joinToString(",") { "{\"type\":\"${testJsonString(it)}\"}" }}]"
    }
    if (links.isNotEmpty()) {
        fields +=
            "\"links\":[${links.joinToString(",") { "{\"id\":\"${testJsonString(it)}\"}" }}]"
    }
    return fields.joinToString(prefix = "{", postfix = "}", separator = ",")
}

internal fun redBullPage(
    objects: List<String>,
    manifests: List<String> = emptyList(),
    extraJson: String? = null,
): String {
    val entries = ArrayList<String>(objects.size + manifests.size + 1)
    entries += objects
    entries += manifests.map { """{"data":{"manifest_url":"${testJsonString(it)}"}}""" }
    if (extraJson != null) entries += extraJson
    val array = entries.joinToString(prefix = "[", postfix = "]", separator = ",")
    return """<html><script>self.__next_f.push([1,"${escapeFlight(array)}"])</script></html>"""
}

private fun testJsonString(value: String): String =
    buildString(value.length) {
        for (character in value) {
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(character)
            }
        }
    }

private fun escapeFlight(value: String): String =
    buildString(value.length + 16) {
        for (character in value) {
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '/' -> append("\\/")
                else -> append(character)
            }
        }
    }

internal fun redBullRevalidationPage(): String {
    val idA = "rrn:content:videos:aaa"
    val idB = "rrn:content:videos:bbb"
    val idC = "rrn:content:videos:ccc"
    val idD = "rrn:content:videos:ddd"
    val idE = "rrn:content:live-videos:eee"
    val idF = "rrn:content:videos:fff"
    val linkId = "rrn:content:event-profiles:zzz"
    val duplicateA = "rrn:content:videos:111"
    val duplicateB = "rrn:content:videos:222"
    return redBullPage(
        objects =
            listOf(
                redBullContentObject(idA, "slug-a", "No manifest", "clip", playable = true),
                redBullContentObject(idB, "slug-b", "Matched clip", "clip", playable = true),
                redBullContentObject(idC, "slug-c", "Wrong host", "clip", playable = true),
                redBullContentObject(idD, "slug-d", "Wrong path", "clip", playable = true),
                redBullContentObject(
                    id = idE,
                    slug = "slug-e",
                    title = "Replay with link id",
                    contentType = "live_program",
                    playable = true,
                    badges = listOf("replay_available"),
                    links = listOf(linkId),
                ),
                redBullContentObject(idF, "slug-f", "Other content manifest", "clip", playable = true),
                redBullContentObject(duplicateA, "dup-slug", "Duplicate One", "clip", playable = true),
                redBullContentObject(duplicateB, "dup-slug", "Duplicate Two", "clip", playable = true),
            ),
        manifests =
            listOf(
                redBullManifestUrl(idB),
                "https://evil.example/main/v1/rbtv/en/us/http/$idC.m3u8",
                "https://play.redbull.com/other/http/$idD.m3u8",
                redBullManifestUrl(idE),
                redBullManifestUrl(duplicateA),
            ),
    )
}
