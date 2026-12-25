/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/** The per-episode grant one provider route answers with. */
internal data class EpisodeRouteGrant(
    val title: String?,
    val type: String?,
    val directPlayable: Boolean,
    val durationMs: Int?,
    val streamUrls: List<String>,
    val expiresInSec: Int?,
)

/** What one media playlist actually contains, read from its bytes. */
internal data class ChildPlaylistFacts(
    val segmentCount: Int,
    val hasEndList: Boolean,
    val sumExtinfSeconds: Double,
    val initUri: String?,
)

internal object EpisodeRouteParsers {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun parseGrant(body: String): EpisodeRouteGrant? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
        val stream = root["stream"] as? JsonObject
        val urls =
            listOfNotNull(
                stream?.get("hls"),
                stream?.get("original"),
                stream?.get("remux"),
            ).mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotEmpty) }
        return EpisodeRouteGrant(
            title = root.stringOrNull("title"),
            type = root.stringOrNull("type"),
            directPlayable = root.stringOrNull("direct_playable") == "true",
            durationMs = root.stringOrNull("duration_ms")?.toIntOrNull(),
            streamUrls = urls.distinct(),
            expiresInSec = root.stringOrNull("expires_in_sec")?.toIntOrNull(),
        )
    }

    /** The first variant URI of an HLS master, resolved against the master's own URL. */
    fun masterVariantUri(
        masterPlaylist: String,
        masterUrl: String,
    ): String? {
        var sawStreamInf = false
        for (line in masterPlaylist.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("#EXT-X-STREAM-INF")) {
                sawStreamInf = true
                continue
            }
            if (trimmed.startsWith("#")) continue
            if (!sawStreamInf) continue
            return resolve(masterUrl, trimmed)
        }
        return null
    }

    fun childPlaylistFacts(playlist: String): ChildPlaylistFacts? {
        if (!playlist.startsWith("#EXTM3U")) return null
        var segments = 0
        var sum = 0.0
        var endList = false
        var initUri: String? = null
        for (line in playlist.lineSequence()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXTINF:") -> sum += trimmed.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 0.0

                trimmed.startsWith("#EXT-X-ENDLIST") -> endList = true

                trimmed.startsWith("#EXT-X-MAP:") -> initUri = mapUri(trimmed)

                trimmed.isNotEmpty() && !trimmed.startsWith("#") -> segments++
            }
        }
        if (segments == 0) return null
        return ChildPlaylistFacts(segments, endList, sum, initUri)
    }

    private fun mapUri(line: String): String? =
        Regex("""URI="([^"]+)"""")
            .find(line)
            ?.groupValues
            ?.get(1)
            ?.takeIf(String::isNotEmpty)

    private fun resolve(
        baseUrl: String,
        reference: String,
    ): String? = runCatching { URI(baseUrl).resolve(reference).toString() }.getOrNull()

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
}

/**
 * Media byte validation. Provider routes have been observed serving valid fMP4 segments with
 * an image content type and file extension, so bytes are the only authority: a segment is
 * accepted when its first bytes are an MPEG-TS sync byte or an fMP4 box header, whatever the
 * response headers claim.
 */
internal object MediaByteChecks {
    private val Fmp4Boxes = setOf("ftyp", "styp", "moov", "moof", "sidx")

    fun isSegmentStart(bytes: ByteArray): Boolean {
        if (bytes.size < MIN_SEGMENT_BYTES) return false
        if (bytes[0] == TS_SYNC_BYTE) return true
        if (bytes.size < BOX_HEADER_BYTES) return false
        val boxSize =
            ((bytes[0].toInt() and 0xFF) shl 24) or
                ((bytes[1].toInt() and 0xFF) shl 16) or
                ((bytes[2].toInt() and 0xFF) shl 8) or
                (bytes[3].toInt() and 0xFF)
        if (boxSize < MIN_BOX_BYTES || boxSize > bytes.size) return false
        val boxType = String(bytes, BOX_TYPE_OFFSET, BOX_TYPE_BYTES, Charsets.US_ASCII)
        return boxType in Fmp4Boxes
    }

    private const val TS_SYNC_BYTE: Byte = 0x47
    private const val MIN_SEGMENT_BYTES = 8
    private const val BOX_HEADER_BYTES = 8
    private const val MIN_BOX_BYTES = 8
    private const val BOX_TYPE_OFFSET = 4
    private const val BOX_TYPE_BYTES = 4
}
