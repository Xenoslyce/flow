/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NativeProviderCatalogAdaptersTest {
    @Test
    fun `ubu dvids and nfaj catalogs keep stable ids titles and provider metadata`() {
        val ubu = parseUbuCatalogPage(UBU_CATALOG_HTML)
        assertThat(ubu.provider).isEqualTo(NativeVideoProvider.UBU)
        assertThat(ubu.mediaFormat).isEqualTo(NativeVideoFormat.HLS_TS)
        assertThat(ubu.records).hasSize(1)
        val ubuRecord = ubu.records.single()
        assertThat(ubuRecord.key).isEqualTo("e0f55a231399:aalto")
        assertThat(ubuRecord.recipeId).isEqualTo(NativeVideoProvider.UBU.recipeId)
        assertThat(ubuRecord.title).isEqualTo("Alvar Aalto & Technology")
        assertThat(ubuRecord.kind).isEqualTo(ProviderMediaKind.FILM)
        assertThat(ubuRecord.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(ubuRecord.format).isEqualTo(VideoEntryFormat.OFFICIAL_FILM)
        assertThat(ubuRecord.toString()).doesNotContain("http")
        assertThat(parseUbuCatalogPage("").records).isEmpty()

        val dvids = parseDvidsCatalogPage(DVIDS_RSS_XML)
        assertThat(dvids.provider).isEqualTo(NativeVideoProvider.DVIDS)
        assertThat(dvids.records).hasSize(1)
        val dvidsRecord = dvids.records.single()
        assertThat(dvidsRecord.key).isEqualTo("fb354ce4e77d:12345")
        assertThat(dvidsRecord.title).isEqualTo("Defense & Health Review")
        assertThat(dvidsRecord.channelName).isEqualTo("U.S. Army")
        assertThat(dvidsRecord.kind).isEqualTo(ProviderMediaKind.CLIP)
        assertThat(dvidsRecord.format).isEqualTo(VideoEntryFormat.STANDARD)
        assertThat(dvidsRecord.toString()).doesNotContain("http")
        assertThat(parseDvidsCatalogPage("<rss><channel></channel></rss>").records).isEmpty()

        val nfaj = parseNfajCatalogPage(NFAJ_CATALOG_HTML)
        assertThat(nfaj.provider).isEqualTo(NativeVideoProvider.NFAJ)
        assertThat(nfaj.records).hasSize(1)
        val nfajRecord = nfaj.records.single()
        assertThat(nfajRecord.key).isEqualTo("7a7f3aefc7c1:01")
        assertThat(nfajRecord.title).isEqualTo("Autumn Leaves")
        assertThat(nfajRecord.kind).isEqualTo(ProviderMediaKind.FILM)
        assertThat(nfajRecord.format).isEqualTo(VideoEntryFormat.OFFICIAL_FILM)
        assertThat(parseNfajCatalogPage("").records).isEmpty()
    }

    @Test
    fun `cinemata arte okru catalogs exclude non public records and parse titles durations`() {
        val cinemata = parseCinemataCatalogPage(CINEMATA_CATALOG_JSON)
        assertThat(cinemata.provider).isEqualTo(NativeVideoProvider.CINEMATA)
        assertThat(cinemata.records).hasSize(1)
        val cinemataRecord = cinemata.records.single()
        assertThat(cinemataRecord.key).isEqualTo("d134ede5d7fe:$CINEMATA_UID")
        assertThat(cinemataRecord.title).isEqualTo("Island Voices")
        assertThat(cinemataRecord.channelName).isEqualTo("Aanchal")
        assertThat(cinemataRecord.durationSeconds).isEqualTo(1457)
        assertThat(cinemataRecord.toString()).doesNotContain("master.m3u8")
        assertThat(parseCinemataCatalogPage("""{"results":[]}""").records).isEmpty()

        val arte = parseArteCatalogPage(ARTE_CATALOG_HTML)
        assertThat(arte.provider).isEqualTo(NativeVideoProvider.ARTE)
        assertThat(arte.mediaFormat).isEqualTo(NativeVideoFormat.HLS_FMP4)
        assertThat(arte.records.map { it.stableId })
            .containsExactly(ARTE_PROGRAM_ID, "RC-024243")
            .inOrder()
        val arteTitle = arte.records.first()
        assertThat(arteTitle.key).isEqualTo("56d6d8e88a8b:$ARTE_PROGRAM_ID")
        assertThat(arteTitle.title).isEqualTo("Machocracy - Making the Male")
        assertThat(arteTitle.durationSeconds).isEqualTo(52 * 60)
        assertThat(arteTitle.channelName).isEqualTo("ARTE")
        val arteSeries = arte.records[1]
        assertThat(arteSeries.title).isEqualTo("Naked Above Berlin")
        assertThat(arteSeries.durationSeconds).isEqualTo(45 * 60)
        assertThat(parseArteCatalogPage("").records).isEmpty()

        val okRu = parseOkRuCatalogPage(OKRU_CATALOG_HTML)
        assertThat(okRu.provider).isEqualTo(NativeVideoProvider.OK_RU)
        assertThat(okRu.records).hasSize(2)
        val vod = okRu.records[0]
        assertThat(vod.key).isEqualTo("eeb24c1b3959:$OKRU_ID")
        assertThat(vod.title).isEqualTo("Morning Broadcast")
        assertThat(vod.durationSeconds).isEqualTo(41 * 60 + 16)
        assertThat(vod.kind).isEqualTo(ProviderMediaKind.FILM)
        assertThat(vod.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(vod.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        val live = okRu.records[1]
        assertThat(live.key).isEqualTo("eeb24c1b3959:$OKRU_LIVE_ID")
        assertThat(live.title).isEqualTo("Live Desk")
        assertThat(live.kind).isEqualTo(ProviderMediaKind.LIVE_PROGRAM)
        assertThat(live.availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(live.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)
        assertThat(live.durationSeconds).isEqualTo(0)
        assertThat(parseOkRuCatalogPage("").records).isEmpty()
    }

    @Test
    fun `tokyvideo b98 eem and otcs catalogs parse bounded public records`() {
        val toky = parseTokyVideoCatalogPage(TOKY_CATALOG_HTML)
        assertThat(toky.provider).isEqualTo(NativeVideoProvider.TOKYVIDEO)
        assertThat(toky.mediaFormat).isEqualTo(NativeVideoFormat.PROGRESSIVE_MP4)
        assertThat(toky.records.map { it.stableId })
            .containsExactly(TOKY_SLUG, "short-film")
            .inOrder()
        val tokyEagle = toky.records[0]
        assertThat(tokyEagle.key).isEqualTo("a0211ee4093a:$TOKY_SLUG")
        assertThat(tokyEagle.title).isEqualTo("The Eagle (Fixture)")
        assertThat(tokyEagle.durationSeconds).isEqualTo(51 * 60)
        assertThat(tokyEagle.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(toky.records[1].title).isEqualTo("Short Film")
        assertThat(toky.records[1].durationSeconds).isEqualTo(30 * 60 + 7)
        assertThat(parseTokyVideoCatalogPage("").records).isEmpty()

        val b98 = parseB98CatalogPage(B98_CATALOG_HTML)
        assertThat(b98.provider).isEqualTo(NativeVideoProvider.B98)
        assertThat(b98.records).hasSize(1)
        val b98Record = b98.records.single()
        assertThat(b98Record.key).isEqualTo("e9019bee9e27:$B98_SLUG")
        assertThat(b98Record.title).isEqualTo("A Scooby Fixture")
        assertThat(b98Record.channelName).isEqualTo("What's New, Scooby-Doo?")
        assertThat(b98Record.showTitle).isEqualTo("What's New, Scooby-Doo?")
        assertThat(b98Record.kind).isEqualTo(ProviderMediaKind.EPISODE)
        assertThat(b98Record.durationSeconds).isEqualTo(20 * 60 + 20)
        assertThat(b98Record.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(parseB98CatalogPage("").records).isEmpty()

        val eem = parseEasternEuropeanMoviesCatalogPage(EEM_CATALOG_HTML)
        assertThat(eem.provider).isEqualTo(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES)
        assertThat(eem.records).hasSize(1)
        val eemRecord = eem.records.single()
        assertThat(eemRecord.key).isEqualTo("37453dd9e1d0:$EEM_TITLE_ID")
        assertThat(eemRecord.title).isEqualTo("A Happy New Year!")
        assertThat(eemRecord.aliases).containsExactly("BUÉK!")
        assertThat(eemRecord.kind).isEqualTo(ProviderMediaKind.FILM)
        assertThat(eemRecord.toString()).doesNotContain("vcdn")
        assertThat(parseEasternEuropeanMoviesCatalogPage("").records).isEmpty()

        val otcs = parseOtcsCatalogPage(OTCS_SCHEDULE_JSON)
        assertThat(otcs.provider).isEqualTo(NativeVideoProvider.OTCS)
        assertThat(otcs.category).isEqualTo(VideoBrowseCategory.LIVE_TV)
        assertThat(otcs.records.map { it.stableId })
            .containsExactly("live", "upcoming-1797666928", "previous-1797659119")
            .inOrder()
        val live = otcs.records[0]
        assertThat(live.title).isEqualTo("Retro Lecture")
        assertThat(live.kind).isEqualTo(ProviderMediaKind.LIVE_PROGRAM)
        assertThat(live.availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(live.durationSeconds).isEqualTo(3547)
        assertThat(live.showTitle).isEqualTo("The Old Timey Computer Show")
        assertThat(live.aliases).containsExactly("The Old Timey Computer Show")
        val upcoming = otcs.records[1]
        assertThat(upcoming.title).isEqualTo("Next Program")
        assertThat(upcoming.availability).isEqualTo(VideoEntryAvailability.UPCOMING)
        assertThat(upcoming.durationSeconds).isEqualTo(1719)
        val previous = otcs.records[2]
        assertThat(previous.title).isEqualTo("Previous Program")
        assertThat(previous.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(previous.durationSeconds).isEqualTo(1653)
        assertThat(parseOtcsCatalogPage("").records).isEmpty()
    }

    @Test
    fun `catalog mapping emits typed playback inputs metadata identities and local search matches`() {
        val pages =
            listOf(
                parseUbuCatalogPage(UBU_CATALOG_HTML),
                parseDvidsCatalogPage(DVIDS_RSS_XML),
                parseNfajCatalogPage(NFAJ_CATALOG_HTML),
                parseCinemataCatalogPage(CINEMATA_CATALOG_JSON),
                parseArteCatalogPage(ARTE_CATALOG_HTML),
                parseOkRuCatalogPage(OKRU_CATALOG_HTML),
                parseTokyVideoCatalogPage(TOKY_CATALOG_HTML),
                parseB98CatalogPage(B98_CATALOG_HTML),
                parseEasternEuropeanMoviesCatalogPage(EEM_CATALOG_HTML),
                parseOtcsCatalogPage(OTCS_SCHEDULE_JSON),
            )
        val queries =
            listOf(
                NativeVideoProvider.UBU to "Alvar",
                NativeVideoProvider.DVIDS to "Army",
                NativeVideoProvider.NFAJ to "Autumn",
                NativeVideoProvider.CINEMATA to "Island",
                NativeVideoProvider.ARTE to "Machocracy",
                NativeVideoProvider.OK_RU to "Morning",
                NativeVideoProvider.TOKYVIDEO to "Eagle",
                NativeVideoProvider.B98 to "Scooby",
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES to "Happy",
                NativeVideoProvider.OTCS to "Retro",
            )
        val queryByProvider = queries.toMap()

        for (page in pages) {
            val provider = page.provider
            val index = NativeProviderCatalogMapping.searchIndex(page)
            val matches = index.search(queryByProvider.getValue(provider))
            assertThat(matches).isNotEmpty()
            val entry = matches.first().primary
            assertThat(entry.key).startsWith("${provider.recipeId}:")
            assertThat(entry.origin).isEqualTo(VideoEntryOrigin.ORIGINAL_PROVIDER)
            assertThat(entry.toString()).doesNotContain("http")
            val metadata = NativeProviderCatalogMapping.metadata(page).entries.getValue(entry.key)
            assertThat(metadata.identity!!.providerIds.keys).containsExactly(provider.namespace)
            for (item in NativeProviderCatalogMapping.mediaCatalogItems(page)) {
                val playback = item.entry.playback
                if (playback is VideoCatalogPlayback.AnantPlayRecipeStream) {
                    assertThat(playback.recipeId).isEqualTo(provider.recipeId)
                }
            }
        }

        val dvidsPage = pages.first { it.provider == NativeVideoProvider.DVIDS }
        val dvidsIndex = NativeProviderCatalogMapping.searchIndex(dvidsPage)
        assertThat(dvidsIndex.search("Defense").map { it.primary.key })
            .containsExactly("fb354ce4e77d:$DVIDS_ID")
        assertThat(dvidsIndex.search("VIDS")).isNotEmpty()
        assertThat(dvidsIndex.search("Army")).isNotEmpty()
        assertThat(dvidsIndex.search("Defense", VideoBrowseCategory.TV_SERIES)).isEmpty()

        val artePage = pages.first { it.provider == NativeVideoProvider.ARTE }
        val arteIndex = NativeProviderCatalogMapping.searchIndex(artePage)
        assertThat(arteIndex.search("Naked Above", VideoBrowseCategory.MOVIES)).isNotEmpty()
        assertThat(arteIndex.search("Naked Above", VideoBrowseCategory.TV_SERIES)).isEmpty()

        val okRuPage = pages.first { it.provider == NativeVideoProvider.OK_RU }
        val okRuIndex = NativeProviderCatalogMapping.searchIndex(okRuPage)
        assertThat(okRuIndex.search("Live Desk").map { it.primary.key })
            .containsExactly("eeb24c1b3959:$OKRU_LIVE_ID")

        val eemPage = pages.first { it.provider == NativeVideoProvider.EASTERN_EUROPEAN_MOVIES }
        val eemMetadata =
            NativeProviderCatalogMapping
                .metadata(eemPage)
                .entries.values
                .single()
        assertThat(eemMetadata.aliases).containsExactly("BUÉK!")
        val eemDefault = NativeProviderCatalogMapping.mediaCatalogItems(eemPage).single().entry
        assertThat(eemDefault.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(eemDefault.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(eemDefault.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        val eemApproved = NativeProviderCatalogMapping.mediaCatalogItems(eemPage, playbackEnabled = true).single().entry
        assertThat(eemApproved.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(eemApproved.format).isEqualTo(VideoEntryFormat.OFFICIAL_FILM)
        val eemPlayback = eemApproved.playback as VideoCatalogPlayback.AnantPlayRecipeStream
        assertThat(eemPlayback.recipeId).isEqualTo(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId)
        assertThat(eemPlayback.input).isEqualTo(VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, EEM_TITLE_ID))

        val otcsPage = pages.first { it.provider == NativeVideoProvider.OTCS }
        val otcsItems = NativeProviderCatalogMapping.mediaCatalogItems(otcsPage)
        val otcsLive = otcsItems.first { it.entry.key == "883e01ea71ec:live" }.entry
        assertThat(otcsLive.availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(otcsLive.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)
        assertThat(otcsLive.playback)
            .isEqualTo(
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = NativeVideoProvider.OTCS.recipeId,
                    input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "live"),
                ),
            )
        val otcsUpcoming = otcsItems.first { it.entry.key == "883e01ea71ec:upcoming-1797666928" }.entry
        assertThat(otcsUpcoming.availability).isEqualTo(VideoEntryAvailability.UPCOMING)
        assertThat(otcsUpcoming.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(otcsUpcoming.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        val otcsPrevious = otcsItems.first { it.entry.key == "883e01ea71ec:previous-1797659119" }.entry
        assertThat(otcsPrevious.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(otcsPrevious.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        val otcsMetadata = NativeProviderCatalogMapping.metadata(otcsPage).entries
        assertThat(otcsMetadata.getValue("883e01ea71ec:live").eventTitle).isEqualTo("Retro Lecture")
    }

    @Test
    fun `registry local search dispatches catalog load and failures remain typed`() =
        kotlinx.coroutines.runBlocking {
            val fetcher =
                NativeFakeFetcher { recipeId, url ->
                    when {
                        recipeId == NativeVideoProvider.UBU.recipeId && url == UBU_CATALOG_URL -> UBU_CATALOG_HTML
                        recipeId == NativeVideoProvider.OK_RU.recipeId && url == OKRU_CATALOG_URL -> OKRU_CATALOG_HTML
                        else -> null
                    }
                }
            val ubu = NativeVideoProviderRegistry.search(NativeVideoProvider.UBU, "Alvar", fetcher = fetcher)
            assertThat(ubu).isInstanceOf(NativeProviderSearchResult.Loaded::class.java)
            val loaded = ubu as NativeProviderSearchResult.Loaded
            assertThat(loaded.provider).isEqualTo(NativeVideoProvider.UBU)
            assertThat(loaded.matches.map { it.primary.key }).containsExactly("e0f55a231399:aalto")
            assertThat(fetcher.requests).containsExactly(NativeVideoProvider.UBU.recipeId to UBU_CATALOG_URL)

            val okRu = NativeVideoProviderRegistry.loadCatalog(NativeVideoProvider.OK_RU, fetcher)
            val okRuPage = (okRu as NativeCatalogResult.Loaded).page
            assertThat(okRuPage.records).hasSize(2)

            val missing = NativeVideoProviderRegistry.loadCatalog(NativeVideoProvider.NFAJ, fetcher)
            assertThat(missing)
                .isEqualTo(NativeCatalogResult.Failed(ProviderCatalogFailure.INVALID_RESPONSE))
        }
}
