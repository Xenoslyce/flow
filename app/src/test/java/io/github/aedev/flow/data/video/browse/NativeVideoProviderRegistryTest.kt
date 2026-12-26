/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.IOException

class NativeVideoProviderRegistryTest {
    @Test
    fun `registry exposes exactly fourteen recipe ids policies formats and support rules`() {
        val registry = NativeVideoProviderRegistry
        assertThat(registry.providers).isEqualTo(NativeVideoProvider.entries)
        assertThat(registry.recipeIds)
            .containsExactly(
                "e0f55a231399",
                "fb354ce4e77d",
                "7a7f3aefc7c1",
                "d134ede5d7fe",
                "56d6d8e88a8b",
                "eeb24c1b3959",
                "a0211ee4093a",
                "e9019bee9e27",
                "37453dd9e1d0",
                "883e01ea71ec",
                "7f3a9c2e5b41",
                "2c8e4d9a6f13",
                "a6d9f3c2e814",
                "c4a1f6b2d93e",
            ).inOrder()
        assertThat(registry.providers.map { it.namespace })
            .containsExactly(
                "ubu",
                "dvids",
                "nfaj",
                "cinemata",
                "arte",
                "okru",
                "tokyvideo",
                "b98",
                "eem",
                "otcs",
                "archive",
                "nasa",
                "nfb",
                "framatube",
            ).inOrder()
        assertThat(registry.providerForRecipeId("eeb24c1b3959")).isEqualTo(NativeVideoProvider.OK_RU)
        assertThat(registry.providerForRecipeId("missing")).isNull()
        assertThat(registry.policyForRecipeId("missing")).isNull()

        val expectedFormats =
            mapOf(
                NativeVideoProvider.UBU to setOf(NativeVideoFormat.HLS_TS),
                NativeVideoProvider.DVIDS to
                    setOf(NativeVideoFormat.HLS_TS, NativeVideoFormat.PROGRESSIVE_MP4),
                NativeVideoProvider.NFAJ to setOf(NativeVideoFormat.HLS_TS),
                NativeVideoProvider.CINEMATA to setOf(NativeVideoFormat.HLS_TS),
                NativeVideoProvider.ARTE to setOf(NativeVideoFormat.HLS_FMP4),
                NativeVideoProvider.OK_RU to setOf(NativeVideoFormat.HLS_TS),
                NativeVideoProvider.TOKYVIDEO to setOf(NativeVideoFormat.PROGRESSIVE_MP4),
                NativeVideoProvider.B98 to setOf(NativeVideoFormat.PROGRESSIVE_MP4),
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES to setOf(NativeVideoFormat.HLS_TS),
                NativeVideoProvider.OTCS to setOf(NativeVideoFormat.HLS_TS),
                NativeVideoProvider.INTERNET_ARCHIVE to setOf(NativeVideoFormat.PROGRESSIVE_MP4),
                NativeVideoProvider.NASA to setOf(NativeVideoFormat.PROGRESSIVE_MP4),
                NativeVideoProvider.NFB to setOf(NativeVideoFormat.HLS_TS),
                NativeVideoProvider.FRAMATUBE to
                    setOf(NativeVideoFormat.HLS_TS, NativeVideoFormat.PROGRESSIVE_MP4),
            )
        for (provider in registry.providers) {
            val policy = registry.policy(provider)
            assertThat(policy.provider).isEqualTo(provider)
            assertThat(policy.formats).isEqualTo(expectedFormats.getValue(provider))
            assertThat(provider.formats).isEqualTo(expectedFormats.getValue(provider))
            assertThat(provider.categories).contains(provider.primaryCategory)
            assertThat(registry.adapter(provider).provider).isEqualTo(provider)
            assertThat(registry.policyForRecipeId(provider.recipeId)).isEqualTo(policy)
        }
        assertThat(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.rightsReviewRequired).isTrue()
        assertThat(NativeVideoProvider.OTCS.liveOnly).isTrue()
        assertThat(NativeVideoProvider.OK_RU.supportsLive).isTrue()
        assertThat(NativeVideoProvider.UBU.supportsLive).isFalse()
    }

    @Test
    fun `support matrix and playback request builder accept only typed provider inputs`() {
        val registry = NativeVideoProviderRegistry
        val movieTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "fixture")
        val tvTitle = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "fixture")
        val liveTv = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "fixture")
        val liveMovie = VideoRecipeInput.Live(VideoBrowseCategory.MOVIES, "fixture")
        val liveSports = VideoRecipeInput.Live(VideoBrowseCategory.SPORTS, "fixture")
        val browse = VideoRecipeInput.Browse(VideoBrowseCategory.MOVIES, "fixture")
        val movieTitleProviders =
            listOf(
                NativeVideoProvider.UBU,
                NativeVideoProvider.DVIDS,
                NativeVideoProvider.NFAJ,
                NativeVideoProvider.CINEMATA,
                NativeVideoProvider.ARTE,
                NativeVideoProvider.TOKYVIDEO,
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                NativeVideoProvider.NFB,
                NativeVideoProvider.FRAMATUBE,
            )
        for (provider in movieTitleProviders) {
            assertWithMessage("$provider movie title")
                .that(registry.supports(provider, movieTitle))
                .isTrue()
            assertWithMessage("$provider rejects other title categories")
                .that(registry.supports(provider, tvTitle))
                .isFalse()
            assertWithMessage("$provider rejects live")
                .that(registry.supports(provider, liveTv))
                .isFalse()
            assertWithMessage("$provider builds typed playback request")
                .that(registry.playbackRequest(provider, movieTitle))
                .isEqualTo(VideoRecipePlaybackRequest(provider.recipeId, movieTitle))
        }
        assertThat(registry.supports(NativeVideoProvider.UBU, browse)).isFalse()
        assertThat(registry.supports(NativeVideoProvider.UBU, liveMovie)).isFalse()

        assertThat(registry.supports(NativeVideoProvider.B98, tvTitle)).isTrue()
        assertThat(registry.supports(NativeVideoProvider.B98, movieTitle)).isFalse()
        assertThat(registry.playbackRequest(NativeVideoProvider.B98, movieTitle)).isNull()

        assertThat(registry.supports(NativeVideoProvider.OK_RU, movieTitle)).isTrue()
        assertThat(registry.supports(NativeVideoProvider.OK_RU, tvTitle)).isFalse()
        assertThat(registry.supports(NativeVideoProvider.OK_RU, liveTv)).isTrue()
        assertThat(registry.supports(NativeVideoProvider.OK_RU, liveMovie)).isTrue()
        assertThat(registry.supports(NativeVideoProvider.OK_RU, liveSports)).isFalse()
        assertThat(registry.playbackRequest(NativeVideoProvider.OK_RU, liveTv))
            .isEqualTo(VideoRecipePlaybackRequest("eeb24c1b3959", liveTv))

        assertThat(registry.supports(NativeVideoProvider.OTCS, liveTv)).isTrue()
        assertThat(registry.supports(NativeVideoProvider.OTCS, liveMovie)).isFalse()
        assertThat(registry.supports(NativeVideoProvider.OTCS, movieTitle)).isFalse()
        assertThat(registry.playbackRequest(NativeVideoProvider.OTCS, liveTv))
            .isEqualTo(VideoRecipePlaybackRequest("883e01ea71ec", liveTv))
        assertThat(registry.playbackRequestForRecipeId("883e01ea71ec", movieTitle)).isNull()
        assertThat(registry.playbackRequestForRecipeId("unknown", liveTv)).isNull()
    }

    @Test
    fun `unknown providers and unsupported inputs fail before touching the page fetcher`() =
        runBlocking {
            val fetcher =
                NativeFakeFetcher { _, _ ->
                    throw AssertionError("no fetch expected")
                }
            val unknown =
                NativeVideoProviderRegistry.resolvePlayback(
                    request = VideoRecipePlaybackRequest("missing", VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "id")),
                    fetcher = fetcher,
                )
            assertThat(unknown).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNKNOWN_PROVIDER))
            val unknownForId =
                NativeVideoProviderRegistry.resolvePlaybackForRecipeId(
                    recipeId = "missing",
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "id"),
                    fetcher = fetcher,
                )
            assertThat(unknownForId).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNKNOWN_PROVIDER))
            val unsupported =
                NativeVideoProviderRegistry.resolvePlayback(
                    provider = NativeVideoProvider.B98,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "id"),
                    fetcher = fetcher,
                )
            assertThat(unsupported).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
            assertThat(fetcher.requests).isEmpty()
        }

    @Test
    fun `every policy allows only its exact public page and playback routes`() {
        val samplePage =
            mapOf(
                NativeVideoProvider.UBU to "https://ubu.com/film/",
                NativeVideoProvider.DVIDS to "https://www.dvidshub.net/rss/video",
                NativeVideoProvider.NFAJ to "https://meiji.filmarchives.jp/works/",
                NativeVideoProvider.CINEMATA to "https://cinemata.org/api/v1/media",
                NativeVideoProvider.ARTE to "https://www.arte.tv/en/",
                NativeVideoProvider.OK_RU to "https://ok.ru/video",
                NativeVideoProvider.TOKYVIDEO to "https://www.tokyvideo.com/",
                NativeVideoProvider.B98 to "https://www.b98.tv/",
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES to "https://easterneuropeanmovies.com/",
                NativeVideoProvider.OTCS to "https://otcs.minuspoint.com/schedule.json",
                NativeVideoProvider.INTERNET_ARCHIVE to IA_SEARCH_URL,
                NativeVideoProvider.NASA to NASA_SEARCH_URL,
                NativeVideoProvider.NFB to NFB_CATALOG_URL,
                NativeVideoProvider.FRAMATUBE to FRAMATUBE_CATALOG_URL,
            )
        val samplePlayback =
            mapOf(
                NativeVideoProvider.UBU to "https://ubu-mirror.ch/hls/123/master.m3u8",
                NativeVideoProvider.DVIDS to "https://www.dvidshub.net/video/12345.m3u8",
                NativeVideoProvider.NFAJ to
                    "https://h10.cs.nii.ac.jp/stream/nfc/0123456789abcdef0123456789abcdef/hls/auto/master.m3u8",
                NativeVideoProvider.CINEMATA to "https://cinemata.org/media/hls/id/master.m3u8?v=fixture",
                NativeVideoProvider.ARTE to
                    "https://manifest-arte.akamaized.net/api/manifest/v1/Generate/x/en/x.m3u8",
                NativeVideoProvider.OK_RU to "https://ok6-3.vkuser.net/video.m3u8?fixture=1",
                NativeVideoProvider.TOKYVIDEO to "https://cdnst96.tokyvideo.com/videos/862/862920/mp4/x.mp4?fixture=1",
                NativeVideoProvider.B98 to "https://www.b98.tv/video/A-Scooby-Fixture.mp4",
                NativeVideoProvider.EASTERN_EUROPEAN_MOVIES to
                    "https://vcdn.easterneuropeanmovies.com/media=hlsA/EEM/750.mp4",
                NativeVideoProvider.OTCS to "https://otcs.minuspoint.com/hls/0/stream.m3u8",
                NativeVideoProvider.INTERNET_ARCHIVE to IA_MEDIA_URL,
                NativeVideoProvider.NASA to NASA_MEDIA_URL,
                NativeVideoProvider.NFB to NFB_HLS_URL,
                NativeVideoProvider.FRAMATUBE to FRAMATUBE_HLS_URL,
            )
        for (provider in NativeVideoProvider.entries) {
            val policy = NativeVideoProviderRegistry.policy(provider)
            val page = samplePage.getValue(provider)
            val playback = samplePlayback.getValue(provider)
            assertWithMessage("$provider sample page").that(policy.allowsPageUrl(page)).isTrue()
            assertWithMessage("$provider sample playback").that(policy.allowsPlaybackUrl(playback)).isTrue()
            assertWithMessage("$provider http page")
                .that(policy.allowsPageUrl(page.replace("https://", "http://")))
                .isFalse()
            assertWithMessage("$provider credentialed page")
                .that(policy.allowsPageUrl(page.replace("https://", "https://user:pass@")))
                .isFalse()
            assertWithMessage("$provider primary port page")
                .that(policy.allowsPageUrl(page.replace("https://", "https://x:8443@")))
                .isFalse()
            assertWithMessage("$provider http playback")
                .that(policy.allowsPlaybackUrl(playback.replace("https://", "http://")))
                .isFalse()
            assertWithMessage("$provider credentialed playback")
                .that(policy.allowsPlaybackUrl(playback.replace("https://", "https://user:pass@")))
                .isFalse()
            assertWithMessage("$provider foreign page host")
                .that(policy.allowsPageUrl("https://evil.example/same/path"))
                .isFalse()
            assertWithMessage("$provider foreign playback host")
                .that(policy.allowsPlaybackUrl("https://evil.example/same/path"))
                .isFalse()
        }

        val ubu = NativeVideoProviderRegistry.policy(NativeVideoProvider.UBU)
        assertThat(ubu.allowsPageUrl("https://ubu.com/film/aalto.html")).isTrue()
        assertThat(ubu.allowsPageUrl("https://ubu.com/other")).isFalse()
        assertThat(ubu.allowsPlaybackUrl("https://ubu-mirror.ch/hls/123/master.m3u8?token=1")).isFalse()

        val cinemata = NativeVideoProviderRegistry.policy(NativeVideoProvider.CINEMATA)
        assertThat(cinemata.allowsPageUrl("https://cinemata.org/api/v1/media?page=1&page_size=24")).isTrue()
        assertThat(cinemata.allowsPageUrl("https://cinemata.org/api/v1/users/1")).isFalse()
        assertThat(cinemata.allowsPlaybackUrl("https://cinemata.org/media/hls/id/master.m3u8?v=fixture")).isTrue()

        val arte = NativeVideoProviderRegistry.policy(NativeVideoProvider.ARTE)
        assertThat(arte.allowsPageUrl("https://www.arte.tv/en/videos/115532-000-A/slug/")).isTrue()
        assertThat(arte.allowsPageUrl("https://www.arte.tv/en/other")).isFalse()
        assertThat(arte.allowsPlaybackUrl("https://manifest-arte.akamaized.net/api/manifest/v1/Generate/x.m3u8")).isTrue()
        assertThat(arte.allowsPlaybackUrl("https://manifest-arte.akamaized.net/api/manifest/v1/Generate/x.m3u8?token=1"))
            .isFalse()
        assertThat(arte.allowsPlaybackUrl("https://arte-cmafhls.akamaized.net/am/cmaf/x.m3u8?token=1")).isTrue()

        val okRu = NativeVideoProviderRegistry.policy(NativeVideoProvider.OK_RU)
        assertThat(okRu.allowsPageUrl("https://ok.ru/video/12345")).isTrue()
        assertThat(okRu.allowsPageUrl("https://ok.ru/settings")).isFalse()
        assertThat(okRu.allowsPlaybackUrl("https://ok6-3.vkuser.net/video.m3u8?fixture=1")).isTrue()
        assertThat(okRu.allowsPlaybackUrl("https://ok6-x.vkuser.net/video.m3u8")).isFalse()

        val toky = NativeVideoProviderRegistry.policy(NativeVideoProvider.TOKYVIDEO)
        assertThat(toky.allowsPageUrl("https://www.tokyvideo.com/embed/862920")).isTrue()
        assertThat(toky.allowsPageUrl("https://www.tokyvideo.com/account")).isFalse()
        assertThat(toky.allowsPlaybackUrl("https://cdnst96.tokyvideo.com/videos/x.mp4?secure=fixture")).isTrue()
        assertThat(toky.allowsPlaybackUrl("https://cdnstx.tokyvideo.com/videos/x.mp4")).isFalse()

        val b98 = NativeVideoProviderRegistry.policy(NativeVideoProvider.B98)
        assertThat(b98.allowsPageUrl("https://www.b98.tv/home/")).isTrue()
        assertThat(b98.allowsPageUrl("https://www.b98.tv/search")).isFalse()
        assertThat(b98.allowsPlaybackUrl("https://www.b98.tv/video/A.mp4?x=1")).isFalse()

        val eem = NativeVideoProviderRegistry.policy(NativeVideoProvider.EASTERN_EUROPEAN_MOVIES)
        assertThat(eem.allowsPageUrl("https://easterneuropeanmovies.com/comedy/film")).isTrue()
        assertThat(eem.allowsPageUrl("https://easterneuropeanmovies.com/account")).isFalse()
        assertThat(eem.allowsPlaybackUrl("https://ip396431322.ahcdn.com/media=hlsA/EEM/750.mp4")).isFalse()
        assertThat(eem.redirectHosts).containsExactly("ip396431322.ahcdn.com")

        val otcs = NativeVideoProviderRegistry.policy(NativeVideoProvider.OTCS)
        assertThat(otcs.allowsPageUrl("https://otcs.minuspoint.com/")).isTrue()
        assertThat(otcs.allowsPageUrl("https://otcs.minuspoint.com/hls/0/stream.m3u8")).isFalse()
        assertThat(otcs.allowsPlaybackUrl("https://otcs.minuspoint.com/hls/0/stream.m3u8")).isTrue()
        assertThat(otcs.allowsPlaybackUrl("https://otcs.minuspoint.com/hls/1/stream.m3u8")).isFalse()
    }

    @Test
    fun `strict fetcher rejects unknown recipes and unapproved urls before transport`() {
        val strict = StrictNativeProviderPageFetcher()
        val blocked =
            listOf(
                "unknown" to "https://ubu.com/film/",
                NativeVideoProvider.UBU.recipeId to "https://evil.example/",
                NativeVideoProvider.UBU.recipeId to "http://ubu.com/film/",
                NativeVideoProvider.UBU.recipeId to "https://user:pass@ubu.com/film/",
                NativeVideoProvider.UBU.recipeId to "https://ubu.com:8443/film/",
                NativeVideoProvider.UBU.recipeId to "https://ubu.com/other",
                NativeVideoProvider.OK_RU.recipeId to "https://ok.ru/settings",
            )
        for ((recipeId, url) in blocked) {
            val error = runCatching { strict.fetch(recipeId, url) }.exceptionOrNull()
            assertWithMessage("$recipeId $url").that(error).isInstanceOf(RecipePageInvalidException::class.java)
        }
        val singleArg = runCatching { strict.fetch("https://ubu.com/film/") }.exceptionOrNull()
        assertThat(singleArg).isInstanceOf(RecipePageInvalidException::class.java)
    }

    @Test
    fun `blocked page failures are classified and unrelated errors are not swallowed`() {
        assertThat(RecipePageInvalidException().isBlockedNativePageFailure()).isTrue()
        assertThat(RecipePageRefusedException().isBlockedNativePageFailure()).isTrue()
        assertThat(RecipePageNotFoundException().isBlockedNativePageFailure()).isTrue()
        assertThat(RecipePageHttpException().isBlockedNativePageFailure()).isTrue()
        assertThat(VideoRecipeRequestBlockedException().isBlockedNativePageFailure()).isTrue()
        assertThat(IOException("offline").isBlockedNativePageFailure()).isTrue()
        assertThat(IllegalStateException("bug").isBlockedNativePageFailure()).isFalse()
    }
}
