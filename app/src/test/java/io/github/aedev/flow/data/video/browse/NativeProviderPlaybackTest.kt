/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.IOException

private data class NativeFailureCase(
    val error: () -> Throwable,
    val catalogFailure: ProviderCatalogFailure,
    val playbackFailure: NativePlaybackFailure,
)

class NativeProviderPlaybackTest {
    @Test
    fun `ubu dvids and nfaj resolve approved streams on tap`() =
        runBlocking {
            val ubuTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto")
            val ubuFetcher = nativeFakeFetcher(UBU_PAGE_URL to UBU_FILM_HTML)
            val ubu = NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.UBU, ubuTitle, ubuFetcher)
            assertThat(ubu)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.UBU,
                        input = ubuTitle,
                        mediaUrl = UBU_SOURCE_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                    ),
                )
            assertThat(ubuFetcher.requests)
                .containsExactly(NativeVideoProvider.UBU.recipeId to UBU_PAGE_URL)

            val fetchCount = ubuFetcher.requests.size
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.UBU,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../escape"),
                    ubuFetcher,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.UBU,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "aalto"),
                    ubuFetcher,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
            assertThat(ubuFetcher.requests).hasSize(fetchCount)
            val offPolicyUbu =
                nativeFakeFetcher(
                    UBU_PAGE_URL to UBU_FILM_HTML.replace("https://ubu-mirror.ch", "https://evil.example"),
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.UBU, ubuTitle, offPolicyUbu))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            val queryUbu =
                nativeFakeFetcher(UBU_PAGE_URL to UBU_FILM_HTML.replace(".m3u8", ".m3u8?token=1"))
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.UBU, ubuTitle, queryUbu))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))

            val dvidsTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, DVIDS_ID)
            val dvidsFetcher =
                nativeFakeFetcher(
                    DVIDS_RSS_URL to DVIDS_RSS_XML,
                    DVIDS_PAGE_URL to DVIDS_PAGE_HTML,
                )
            val dvids = NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.DVIDS, dvidsTitle, dvidsFetcher)
            assertThat(dvids)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.DVIDS,
                        input = dvidsTitle,
                        mediaUrl = DVIDS_HLS_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                    ),
                )
            assertThat(dvidsFetcher.requests)
                .containsExactly(
                    NativeVideoProvider.DVIDS.recipeId to DVIDS_RSS_URL,
                    NativeVideoProvider.DVIDS.recipeId to DVIDS_PAGE_URL,
                ).inOrder()
            val mp4Fetcher =
                nativeFakeFetcher(
                    DVIDS_RSS_URL to DVIDS_RSS_XML,
                    DVIDS_PAGE_URL to DVIDS_MP4_PAGE_HTML,
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.DVIDS, dvidsTitle, mp4Fetcher))
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.DVIDS,
                        input = dvidsTitle,
                        mediaUrl = DVIDS_MP4_URL,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )
            val missingDvids =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.DVIDS,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "99999"),
                    nativeFakeFetcher(DVIDS_RSS_URL to DVIDS_RSS_XML),
                )
            assertThat(missingDvids).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_FOUND))
            val invalidDvidsFetcher = nativeFakeFetcher(DVIDS_RSS_URL to DVIDS_RSS_XML)
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.DVIDS,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "not-a-number"),
                    invalidDvidsFetcher,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(invalidDvidsFetcher.requests).isEmpty()
            val badDvidsHtml =
                """
                <html><body><video>
                  <source src="https://evil.example/video/$DVIDS_ID.m3u8" type="application/x-mpegURL" />
                  <source src="https://evil.example/video/$DVIDS_ID.mp4" type="video/mp4" />
                </video></body></html>
                """
            val badDvidsSource =
                nativeFakeFetcher(
                    DVIDS_RSS_URL to DVIDS_RSS_XML,
                    DVIDS_PAGE_URL to badDvidsHtml,
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.DVIDS, dvidsTitle, badDvidsSource))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))

            val nfajTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFAJ_WORK_ID)
            val nfajFetcher =
                nativeFakeFetcher(
                    NFAJ_WORK_URL to NFAJ_WORK_HTML,
                    NFAJ_PLAY_URL to NFAJ_PLAY_HTML,
                    NFAJ_IFRAME_URL to NFAJ_IFRAME_HTML,
                )
            val nfaj = NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.NFAJ, nfajTitle, nfajFetcher)
            assertThat(nfaj)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.NFAJ,
                        input = nfajTitle,
                        mediaUrl = NFAJ_MASTER_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                    ),
                )
            assertThat(nfajFetcher.requests)
                .containsExactly(
                    NativeVideoProvider.NFAJ.recipeId to NFAJ_WORK_URL,
                    NativeVideoProvider.NFAJ.recipeId to NFAJ_PLAY_URL,
                    NativeVideoProvider.NFAJ.recipeId to NFAJ_IFRAME_URL,
                ).inOrder()
            val badNfajFrame =
                nativeFakeFetcher(
                    NFAJ_WORK_URL to NFAJ_WORK_HTML,
                    NFAJ_PLAY_URL to NFAJ_PLAY_HTML,
                    NFAJ_IFRAME_URL to NFAJ_IFRAME_HTML.replace("/stream/nfc/$NFAJ_HASH/", "/stream/other/$NFAJ_HASH/"),
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.NFAJ, nfajTitle, badNfajFrame))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            val wrongPlayNfaj =
                nativeFakeFetcher(NFAJ_WORK_URL to NFAJ_WORK_HTML.replace("01_play", "02_play"))
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.NFAJ, nfajTitle, wrongPlayNfaj))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            assertThat(wrongPlayNfaj.requests)
                .containsExactly(NativeVideoProvider.NFAJ.recipeId to NFAJ_WORK_URL)
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.NFAJ,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "abc"),
                    nativeFakeFetcher(NFAJ_WORK_URL to NFAJ_WORK_HTML),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
        }

    @Test
    fun `cinemata and arte enforce public license embed geo age rights and stream rules`() =
        runBlocking {
            val cinemataTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, CINEMATA_UID)
            val cinemataFetcher = nativeFakeFetcher(CINEMATA_DETAIL_URL to cinemataDetailJson())
            val cinemata =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.CINEMATA,
                    cinemataTitle,
                    cinemataFetcher,
                )
            assertThat(cinemata)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.CINEMATA,
                        input = cinemataTitle,
                        mediaUrl = CINEMATA_MASTER_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(cinemataFetcher.requests)
                .containsExactly(NativeVideoProvider.CINEMATA.recipeId to CINEMATA_DETAIL_URL)

            val rejectedCinemata =
                listOf(
                    cinemataDetailJson(licenseUrl = "https://creativecommons.org/licenses/by/4.0/?token=1") to
                        NativePlaybackFailure.LICENSE_NOT_ALLOWED,
                    cinemataDetailJson(licenseUrl = "https://example.com/licenses/by/4.0") to
                        NativePlaybackFailure.LICENSE_NOT_ALLOWED,
                    cinemataDetailJson(licenseUrl = "") to NativePlaybackFailure.LICENSE_NOT_ALLOWED,
                    cinemataDetailJson(state = "private") to NativePlaybackFailure.NOT_PUBLIC,
                    cinemataDetailJson(mediaType = "audio") to NativePlaybackFailure.NOT_PUBLIC,
                    cinemataDetailJson(uid = CINEMATA_PRIVATE_UID) to NativePlaybackFailure.INVALID_RESPONSE,
                    cinemataDetailJson(
                        masterFile = "/media/hls/other/fixture/master.m3u8?v=fixture",
                    ) to NativePlaybackFailure.INVALID_RESPONSE,
                    cinemataDetailJson(
                        masterFile = "/other/fixture/master.m3u8?v=fixture",
                    ) to NativePlaybackFailure.INVALID_RESPONSE,
                )
            for ((body, expected) in rejectedCinemata) {
                val fetcher = nativeFakeFetcher(CINEMATA_DETAIL_URL to body)
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.CINEMATA,
                        cinemataTitle,
                        fetcher,
                    ),
                ).isEqualTo(NativePlaybackResolution.Failed(expected))
            }
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.CINEMATA,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "not-a-uid"),
                    nativeFakeFetcher(CINEMATA_DETAIL_URL to cinemataDetailJson()),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(isOpenCinemataLicense("https://creativecommons.org/licenses/by/4.0")).isTrue()
            assertThat(isOpenCinemataLicense("https://www.creativecommons.org/publicdomain/zero/1.0/")).isTrue()
            assertThat(isOpenCinemataLicense("http://creativecommons.org/licenses/by/4.0")).isFalse()
            assertThat(isOpenCinemataLicense("https://creativecommons.org/licenses/by/4.0?x=1")).isFalse()
            assertThat(isOpenCinemataLicense(null)).isFalse()

            val arteTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, ARTE_PROGRAM_ID)
            val arteFetcher = nativeFakeFetcher(ARTE_CONFIG_URL to artePlayerJson())
            val arte =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    arteTitle,
                    arteFetcher,
                    now = NATIVE_FIXED_NOW,
                )
            assertThat(arte)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.ARTE,
                        input = arteTitle,
                        mediaUrl = ARTE_STREAM_URL,
                        format = NativeVideoFormat.HLS_FMP4,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(arteFetcher.requests)
                .containsExactly(NativeVideoProvider.ARTE.recipeId to ARTE_CONFIG_URL)

            val rejectedArte =
                listOf(
                    artePlayerJson(allowEmbed = false) to NativePlaybackFailure.EMBED_NOT_ALLOWED,
                    artePlayerJson(restrictedArea = true) to NativePlaybackFailure.GEO_RESTRICTED,
                    artePlayerJson(ageRestriction = "12") to NativePlaybackFailure.AGE_RESTRICTED,
                    artePlayerJson(rightsBegin = "2026-12-01T00:00:00+00:00") to
                        NativePlaybackFailure.RIGHTS_WINDOW_CLOSED,
                    artePlayerJson(rightsEnd = "2026-01-01T00:00:00+00:00") to
                        NativePlaybackFailure.RIGHTS_WINDOW_CLOSED,
                    artePlayerJson(providerId = "wrong-provider") to NativePlaybackFailure.INVALID_RESPONSE,
                    artePlayerJson(streamUrl = "https://evil.example/x.m3u8") to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    artePlayerJson(
                        streamUrl = "https://manifest-arte.akamaized.net/api/manifest/v1/Generate/x.m3u8?token=1",
                    ) to NativePlaybackFailure.INVALID_RESPONSE,
                    "not json" to NativePlaybackFailure.INVALID_RESPONSE,
                )
            for ((body, expected) in rejectedArte) {
                val fetcher = nativeFakeFetcher(ARTE_CONFIG_URL to body)
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.ARTE,
                        arteTitle,
                        fetcher,
                        now = NATIVE_FIXED_NOW,
                    ),
                ).isEqualTo(NativePlaybackResolution.Failed(expected))
            }
            val beforeWindow =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    arteTitle,
                    nativeFakeFetcher(ARTE_CONFIG_URL to artePlayerJson()),
                    now = java.time.Instant.parse("2025-12-31T23:59:59Z"),
                )
            assertThat(beforeWindow).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.RIGHTS_WINDOW_CLOSED))
            val afterWindow =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    arteTitle,
                    nativeFakeFetcher(ARTE_CONFIG_URL to artePlayerJson()),
                    now = java.time.Instant.parse("2027-01-01T00:00:01Z"),
                )
            assertThat(afterWindow).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.RIGHTS_WINDOW_CLOSED))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "bad"),
                    nativeFakeFetcher(ARTE_CONFIG_URL to artePlayerJson()),
                    now = NATIVE_FIXED_NOW,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.ARTE,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, ARTE_PROGRAM_ID),
                    nativeFakeFetcher(ARTE_CONFIG_URL to artePlayerJson()),
                    now = NATIVE_FIXED_NOW,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
        }

    @Test
    fun `okru and tokyvideo rederive fresh signed urls per tap and never store them`() =
        runBlocking {
            val okRuUrls =
                listOf(
                    OKRU_MANIFEST_URL,
                    "https://ok6-3.vkuser.net/video.m3u8?fixture=2",
                )
            var okRuIndex = 0
            val okRuFetcher =
                NativeFakeFetcher { _, url ->
                    if (url == OKRU_PAGE_URL) {
                        okRuPageHtml(okRuUrls[okRuIndex++])
                    } else {
                        null
                    }
                }
            val okRuTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, OKRU_ID)
            val firstOkRu =
                NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OK_RU, okRuTitle, okRuFetcher)
            val secondOkRu =
                NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OK_RU, okRuTitle, okRuFetcher)
            assertThat(firstOkRu)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.OK_RU,
                        input = okRuTitle,
                        mediaUrl = okRuUrls[0],
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(secondOkRu)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.OK_RU,
                        input = okRuTitle,
                        mediaUrl = okRuUrls[1],
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(okRuFetcher.requests).hasSize(2)
            assertThat(parseOkRuCatalogPage(OKRU_CATALOG_HTML).toString()).doesNotContain("vkuser")
            val escapedManifest = "https://ok6-3.vkuser.net/video.m3u8?cmd=video" + "\\u0026" + "expires=1"
            val escapedFetcher = nativeFakeFetcher(OKRU_PAGE_URL to okRuPageHtml(escapedManifest))
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OK_RU, okRuTitle, escapedFetcher))
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.OK_RU,
                        input = okRuTitle,
                        mediaUrl = "https://ok6-3.vkuser.net/video.m3u8?cmd=video&expires=1",
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            val liveFetcher = nativeFakeFetcher("https://ok.ru/video/$OKRU_LIVE_ID" to okRuPageHtml())
            val liveInput = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, OKRU_LIVE_ID)
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OK_RU, liveInput, liveFetcher))
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.OK_RU,
                        input = liveInput,
                        mediaUrl = OKRU_MANIFEST_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = true,
                        ephemeralUrl = true,
                    ),
                )
            val badOkRuHost =
                nativeFakeFetcher(OKRU_PAGE_URL to okRuPageHtml("https://evil.example/video.m3u8?fixture=1"))
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OK_RU, okRuTitle, badOkRuHost))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            val badOkRuPath =
                nativeFakeFetcher(OKRU_PAGE_URL to okRuPageHtml("https://ok6-3.vkuser.net/other.m3u8?fixture=1"))
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OK_RU, okRuTitle, badOkRuPath))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.OK_RU,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "bad"),
                    nativeFakeFetcher(OKRU_PAGE_URL to okRuPageHtml()),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))

            val tokyUrls =
                listOf(
                    TOKY_MP4_URL,
                    TOKY_MP4_URL.replace("fixture=1", "fixture=2"),
                )
            var embedIndex = 0
            val tokyFetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        TOKY_VIDEO_URL -> TOKY_VIDEO_HTML
                        TOKY_EMBED_URL -> tokyEmbedHtml(tokyUrls[embedIndex++])
                        else -> null
                    }
                }
            val tokyTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, TOKY_SLUG)
            val firstToky =
                NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.TOKYVIDEO, tokyTitle, tokyFetcher)
            val secondToky =
                NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.TOKYVIDEO, tokyTitle, tokyFetcher)
            assertThat(firstToky)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.TOKYVIDEO,
                        input = tokyTitle,
                        mediaUrl = tokyUrls[0],
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(secondToky)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.TOKYVIDEO,
                        input = tokyTitle,
                        mediaUrl = tokyUrls[1],
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                        ephemeralUrl = true,
                    ),
                )
            assertThat(tokyFetcher.requests)
                .containsExactly(
                    NativeVideoProvider.TOKYVIDEO.recipeId to TOKY_VIDEO_URL,
                    NativeVideoProvider.TOKYVIDEO.recipeId to TOKY_EMBED_URL,
                    NativeVideoProvider.TOKYVIDEO.recipeId to TOKY_VIDEO_URL,
                    NativeVideoProvider.TOKYVIDEO.recipeId to TOKY_EMBED_URL,
                ).inOrder()
            assertThat(parseTokyVideoCatalogPage(TOKY_CATALOG_HTML).toString()).doesNotContain("cdnst")
            val badTokyEmbed =
                nativeFakeFetcher(
                    TOKY_VIDEO_URL to TOKY_VIDEO_HTML.replace("https://www.tokyvideo.com/embed", "https://evil.example/embed"),
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.TOKYVIDEO, tokyTitle, badTokyEmbed))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            val badTokySource =
                nativeFakeFetcher(
                    TOKY_VIDEO_URL to TOKY_VIDEO_HTML,
                    TOKY_EMBED_URL to tokyEmbedHtml(TOKY_MP4_URL.replace("https://cdnst96.tokyvideo.com", "https://evil.example")),
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.TOKYVIDEO, tokyTitle, badTokySource))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            val noTokyTitle =
                nativeFakeFetcher(
                    TOKY_VIDEO_URL to TOKY_VIDEO_HTML.replace("<h1>The Eagle (Fixture)</h1>", ""),
                )
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.TOKYVIDEO, tokyTitle, noTokyTitle))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
        }

    @Test
    fun `b98 eem and otcs playback enforce their own rights and stream gates`() =
        runBlocking {
            val b98Title = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, B98_SLUG)
            val b98Fetcher = nativeFakeFetcher(B98_PAGE_URL to b98PageHtml())
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.B98, b98Title, b98Fetcher))
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.B98,
                        input = b98Title,
                        mediaUrl = B98_MP4_URL,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )
            val b98Fallback = nativeFakeFetcher(B98_PAGE_URL to b98PageHtml(includeJsonLd = false))
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.B98, b98Title, b98Fallback))
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.B98,
                        input = b98Title,
                        mediaUrl = B98_MP4_URL,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )
            val badB98 =
                nativeFakeFetcher(B98_PAGE_URL to b98PageHtml(contentUrl = "https://evil.example/video/x.mp4"))
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.B98, b98Title, badB98))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.B98,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, B98_SLUG),
                    nativeFakeFetcher(B98_PAGE_URL to b98PageHtml()),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.B98,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "bad slug"),
                    nativeFakeFetcher(B98_PAGE_URL to b98PageHtml()),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))

            val eemTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, EEM_TITLE_ID)
            val untouchedFetcher =
                NativeFakeFetcher { _, _ ->
                    throw AssertionError("rights gate must run before fetch")
                }
            val blockedEem =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                    eemTitle,
                    untouchedFetcher,
                )
            assertThat(blockedEem)
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.RIGHTS_REVIEW_REQUIRED))
            assertThat(untouchedFetcher.requests).isEmpty()
            val approvedEemFetcher = nativeFakeFetcher(EEM_PAGE_URL to EEM_FILM_HTML)
            val approvedEem =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                    eemTitle,
                    approvedEemFetcher,
                    rightsApproved = true,
                )
            assertThat(approvedEem)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                        input = eemTitle,
                        mediaUrl = EEM_MEDIA_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = false,
                    ),
                )
            assertThat(approvedEemFetcher.requests)
                .containsExactly(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId to EEM_PAGE_URL)
            val badEem =
                nativeFakeFetcher(
                    EEM_PAGE_URL to
                        EEM_FILM_HTML.replace(
                            "//vcdn.easterneuropeanmovies.com",
                            "//ip396431322.ahcdn.com",
                        ),
                )
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                    eemTitle,
                    badEem,
                    rightsApproved = true,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../bad"),
                    nativeFakeFetcher(EEM_PAGE_URL to EEM_FILM_HTML),
                    rightsApproved = true,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))

            val otcsLive = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "live")
            val otcsFetcher = nativeFakeFetcher(OTCS_ROOT_URL to OTCS_ROOT_HTML)
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OTCS, otcsLive, otcsFetcher))
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.OTCS,
                        input = otcsLive,
                        mediaUrl = OTCS_STREAM_URL,
                        format = NativeVideoFormat.HLS_TS,
                        isLive = true,
                    ),
                )
            assertThat(otcsFetcher.requests)
                .containsExactly(NativeVideoProvider.OTCS.recipeId to OTCS_ROOT_URL)
            val badOtcsFetcher = nativeFakeFetcher(OTCS_ROOT_URL to "<html>no stream here</html>")
            assertThat(NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.OTCS, otcsLive, badOtcsFetcher))
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))
            val untouchedOtcs = nativeFakeFetcher(OTCS_ROOT_URL to OTCS_ROOT_HTML)
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.OTCS,
                    VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "other"),
                    untouchedOtcs,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
            assertThat(untouchedOtcs.requests).isEmpty()
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.OTCS,
                    VideoRecipeInput.Title(VideoBrowseCategory.LIVE_TV, "live"),
                    untouchedOtcs,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
        }

    @Test
    fun `catalog and playback failures map refused missing network and malformed responses`() =
        runBlocking {
            val cases =
                listOf(
                    NativeFailureCase(
                        error = { RecipePageRefusedException() },
                        catalogFailure = ProviderCatalogFailure.REFUSED,
                        playbackFailure = NativePlaybackFailure.REFUSED,
                    ),
                    NativeFailureCase(
                        error = { RecipePageNotFoundException() },
                        catalogFailure = ProviderCatalogFailure.INVALID_RESPONSE,
                        playbackFailure = NativePlaybackFailure.NOT_FOUND,
                    ),
                    NativeFailureCase(
                        error = { RecipePageHttpException() },
                        catalogFailure = ProviderCatalogFailure.INVALID_RESPONSE,
                        playbackFailure = NativePlaybackFailure.INVALID_RESPONSE,
                    ),
                    NativeFailureCase(
                        error = { RecipePageInvalidException() },
                        catalogFailure = ProviderCatalogFailure.INVALID_RESPONSE,
                        playbackFailure = NativePlaybackFailure.INVALID_RESPONSE,
                    ),
                    NativeFailureCase(
                        error = { VideoRecipeRequestBlockedException() },
                        catalogFailure = ProviderCatalogFailure.INVALID_RESPONSE,
                        playbackFailure = NativePlaybackFailure.REFUSED,
                    ),
                    NativeFailureCase(
                        error = { IOException("offline") },
                        catalogFailure = ProviderCatalogFailure.NETWORK,
                        playbackFailure = NativePlaybackFailure.NETWORK,
                    ),
                )
            val ubuTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto")
            for (case in cases) {
                val catalogFetcher = NativeFakeFetcher { _, _ -> throw case.error() }
                val catalog = NativeVideoProviderRegistry.loadCatalog(NativeVideoProvider.UBU, catalogFetcher)
                assertThat(catalog).isEqualTo(NativeCatalogResult.Failed(case.catalogFailure))
                val playbackFetcher = NativeFakeFetcher { _, _ -> throw case.error() }
                val playback =
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.UBU,
                        ubuTitle,
                        playbackFetcher,
                    )
                assertThat(playback).isEqualTo(NativePlaybackResolution.Failed(case.playbackFailure))
            }
        }
}
