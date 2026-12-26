/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NativeArtworkTest {
    @Test
    fun `an image address must be plain https on an allowed host`() {
        val hosts = setOf("cinemata.org")
        assertThat(NativeArtwork.httpsImage("https://cinemata.org/media/a.jpg", hosts)).isEqualTo("https://cinemata.org/media/a.jpg")
        assertThat(NativeArtwork.httpsImage("https://cdn.cinemata.org/a.jpg", hosts)).isEqualTo("https://cdn.cinemata.org/a.jpg")
        assertThat(NativeArtwork.httpsImage("http://cinemata.org/a.jpg", hosts)).isNull()
        assertThat(NativeArtwork.httpsImage("https://evilcinemata.org/a.jpg", hosts)).isNull()
        assertThat(NativeArtwork.httpsImage("https://user:pw@cinemata.org/a.jpg", hosts)).isNull()
        assertThat(NativeArtwork.httpsImage("https://cinemata.org:8443/a.jpg", hosts)).isNull()
        assertThat(NativeArtwork.httpsImage("https://cinemata.org/a/../b.jpg", hosts)).isNull()
        assertThat(NativeArtwork.httpsImage("https://cinemata.org/a b.jpg", hosts)).isNull()
        assertThat(NativeArtwork.httpsImage("", hosts)).isNull()
        assertThat(NativeArtwork.httpsImage("https://anywhere.example/a.jpg", hosts = null)).isEqualTo("https://anywhere.example/a.jpg")
    }

    @Test
    fun `framatube takes the thumbnail nearest a row's width, then the older paths`() {
        val sized =
            parseFramatubeCatalogPage(
                framatube(
                    """"thumbnails":[
                      {"fileUrl":"https://framatube.org/lazy-static/thumbnails/small.jpg","width":280},
                      {"fileUrl":"https://framatube.org/lazy-static/previews/big.jpg","width":850},
                      {"fileUrl":"https://framatube.org/lazy-static/thumbnails/mid.jpg","width":560}]""",
                ),
            )
        assertThat(sized.thumbnails.values).containsExactly("https://framatube.org/lazy-static/thumbnails/mid.jpg")
        assertThat(sized.thumbnails.keys).containsExactly(sized.records.single().key)

        val older = parseFramatubeCatalogPage(framatube(""""previewPath":"/lazy-static/previews/p.jpg","thumbnailPath":"/t.jpg""""))
        assertThat(older.thumbnails.values).containsExactly("https://framatube.org/lazy-static/previews/p.jpg")

        val hostile = parseFramatubeCatalogPage(framatube(""""previewPath":"//evil.example/p.jpg""""))
        assertThat(hostile.thumbnails).isEmpty()
    }

    @Test
    fun `nasa keeps only a preview image on its asset host`() {
        val page =
            parseNasaCatalogPage(
                """
                {"collection":{"items":[
                  {"data":[{"nasa_id":"KSC-1","title":"Launch","media_type":"video"}],
                   "links":[{"href":"https://images-assets.nasa.gov/video/KSC-1/KSC-1~thumb.jpg","rel":"preview","render":"image"}]},
                  {"data":[{"nasa_id":"KSC-2","title":"Landing","media_type":"video"}],
                   "links":[{"href":"https://elsewhere.example/KSC-2.jpg","rel":"preview","render":"image"}]},
                  {"data":[{"nasa_id":"KSC-3","title":"Captions","media_type":"video"}],
                   "links":[{"href":"https://images-assets.nasa.gov/video/KSC-3/KSC-3.srt","rel":"captions"}]}
                ]}}
                """,
            )
        assertThat(page.records).hasSize(3)
        assertThat(page.thumbnails).containsExactly(
            "${NativeVideoProvider.NASA.recipeId}:KSC-1",
            "https://images-assets.nasa.gov/video/KSC-1/KSC-1~thumb.jpg",
        )
    }

    @Test
    fun `cinemata keeps its own thumbnail and the row shows it`() {
        val page =
            parseCinemataCatalogPage(
                """
                {"results":[{"state":"public","media_type":"video","uid":"0123abcd-0123-4567-89ab-0123456789ab",
                  "friendly_token":"AbCdEf12","title":"Island","author_name":"A","duration":120,
                  "thumbnail_url":"https://cinemata.org/media/original/thumbnails/island.jpg"}]}
                """,
            )
        val entry = NativeProviderCatalogMapping.mediaCatalogItems(page).single().entry
        assertThat(entry.thumbnailUrl).isEqualTo("https://cinemata.org/media/original/thumbnails/island.jpg")
    }

    private fun framatube(imageFields: String): String =
        """
        {"total":1,"data":[{"uuid":"9c9de5e8-0a1b-4c2d-8e3f-1a2b3c4d5e6f","name":"PeerTube in 5 minutes",
          "duration":300,"channel":{"name":"Framasoft"},$imageFields}]}
        """
}
