/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Artwork that an open source already sends with its catalog answer, so a row can show the
 * film's own image instead of a placeholder. Nothing here makes a request: each helper reads a
 * field of a response the adapter fetched anyway, or names an address the source documents.
 * Every address is plain https on the standard port with no user info, and is dropped otherwise.
 */
internal object NativeArtwork {
    private const val MAX_URL_CHARS = 2_048
    private const val ROW_IMAGE_WIDTH = 480

    /** [raw] as an https image address on one of [hosts] or their subdomains, else null. Null [hosts] takes any host. */
    fun httpsImage(
        raw: String?,
        hosts: Set<String>?,
    ): String? {
        val text = raw?.trim().orEmpty()
        // The raw text is checked for dot segments, since parsing quietly resolves them away.
        if (text.isEmpty() || text.length > MAX_URL_CHARS || text.any(Char::isWhitespace) || ".." in text) return null
        val url = text.toHttpUrlOrNull() ?: return null
        if (url.scheme != "https" || url.port != 443) return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val host = url.host.lowercase()
        if (hosts != null && hosts.none { host == it || host.endsWith(".$it") }) return null
        return url.toString()
    }

    /**
     * A PeerTube video's image: the size nearest a list row's width from the `thumbnails` list
     * (PeerTube 8.1 and later), else the older `previewPath` or `thumbnailPath` on [instanceHost].
     * Remote videos' images are cached by the instance itself, and the newer list may point at the
     * instance's object storage, so its addresses are taken on any https host.
     */
    fun peerTube(
        doc: JsonObject,
        instanceHost: String,
    ): String? {
        val sized =
            doc
                .arrayField("thumbnails")
                .orEmpty()
                .mapNotNull { element ->
                    val thumb = element as? JsonObject ?: return@mapNotNull null
                    val url = httpsImage(thumb.stringField("fileUrl"), hosts = null) ?: return@mapNotNull null
                    url to (thumb.numberIntField("width") ?: 0)
                }
        val nearest =
            sized.filter { (_, width) -> width >= ROW_IMAGE_WIDTH }.minByOrNull { (_, width) -> width }
                ?: sized.maxByOrNull { (_, width) -> width }
        nearest?.let { return it.first }
        return sequenceOf("previewPath", "thumbnailPath")
            .mapNotNull { key -> doc.stringField(key)?.takeIf { it.startsWith("/") && !it.startsWith("//") } }
            .firstNotNullOfOrNull { path -> httpsImage("https://$instanceHost$path", setOf(instanceHost)) }
    }

    /** A NASA Image and Video Library search item's preview image, kept to NASA's asset host. */
    fun nasaPreview(
        item: JsonObject,
        assetHost: String,
    ): String? =
        item
            .arrayField("links")
            .orEmpty()
            .asSequence()
            .mapNotNull { it as? JsonObject }
            .filter { it.stringField("rel") == "preview" && it.stringField("render") == "image" }
            .firstNotNullOfOrNull { httpsImage(it.stringField("href"), setOf(assetHost)) }
}
