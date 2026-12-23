/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test

class VideoRecipeResolverTest {
    @Test
    fun `versus media parser reads the matching title object only`() {
        val html =
            """
            {id:1249548867,name:"Other",hls_link:"https://vz-6aea00de-b2b.b-cdn.net/other/playlist.m3u8"},
            {id:1253136177,name:"David",description:"Hiding",duration:"358",
            hls_link:"https:\/\/vz-6aea00de-b2b.b-cdn.net\/87b3a5c6\/playlist.m3u8"},{id:2,name:"Next"}
            """.trimIndent()

        assertThat(versusMediaHlsUrl(html, "David"))
            .isEqualTo("https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/playlist.m3u8")
        assertThat(versusMediaHlsUrl(html, "Missing")).isNull()
    }

    @Test
    fun `red bull parser maps a slug through its content id to the matching manifest`() {
        val html =
            """
            [
              {\"id\":\"rrn:content:videos:222\",\"uri_slug\":\"other-slug\"},
              {\"id\":\"rrn:content:videos:111\",\"title\":\"Setlist\",\"uri_slug\":\"setlist-chicago\"},
              {\"data\":{\"id\":\"rrn:content:videos:222\",
              \"manifest_url\":\"https://play.redbull.com/main/v1/rbtv/en/us/http/rrn:content:videos:222.m3u8\"}},
              {\"data\":{\"id\":\"rrn:content:videos:111\",
              \"manifest_url\":\"https://play.redbull.com/main/v1/rbtv/en/us/http/rrn:content:videos:111.m3u8?device_group=group_5\"}}
            ]
            """.trimIndent()

        assertThat(redBullManifestUrl(html, "setlist-chicago"))
            .isEqualTo(
                "https://play.redbull.com/main/v1/rbtv/en/us/http/rrn:content:videos:111.m3u8?device_group=group_5",
            )
        assertThat(redBullManifestUrl(html, "missing-slug")).isNull()
    }

    @Test
    fun `retrostrange and ultimedia parsers accept their published public shapes`() {
        assertThat(
            retroStrangeHlsUrl("""<a href="https:\/\/live.retrostrange.com\/hls\/stream.m3u8">Watch</a>"""),
        ).isEqualTo("https://live.retrostrange.com/hls/stream.m3u8")
        assertThat(retroStrangeHlsUrl("<html></html>")).isNull()

        val page =
            """<iframe src="//www.ultimedia.com/deliver/generic/iframe/mdtk/01601930/playlist/no/zone/1/src/3m50u3f"></iframe>"""
        assertThat(ultimediaIframeUrl(page))
            .isEqualTo("https://www.ultimedia.com/deliver/generic/iframe/mdtk/01601930/playlist/no/zone/1/src/3m50u3f")
        val iframe =
            """{"media_sources":{"hls":{"hls_auto":"https:\/\/assets.digiteka.com\/encoded\/abc\/hls\/manifest.m3u8"}}}"""
        assertThat(ultimediaHlsAutoUrl(iframe))
            .isEqualTo("https://assets.digiteka.com/encoded/abc/hls/manifest.m3u8")
        assertThat(ultimediaIframeUrl("<html></html>")).isNull()
        assertThat(ultimediaHlsAutoUrl("{}")).isNull()
    }

    @Test
    fun `resolver handles each approved recipe with a bounded request list`(): Unit =
        runBlocking {
            val calls = mutableListOf<String>()
            val fetcher =
                RecipePageFetcher { url ->
                    calls += url
                    when (url) {
                        "https://watch.versusmedia.com/live-channel" -> VERSUS_PAGE
                        "https://www.redbull.tv/en" -> RED_BULL_PAGE
                        "https://retrostrange.com/" -> RETRO_PAGE
                        "https://www.ultimedia.com/default/index/videogeneric/id/3m50u3f" -> ULTIMEDIA_PAGE
                        "https://www.ultimedia.com/deliver/generic/iframe/src/3m50u3f" -> ULTIMEDIA_IFRAME
                        else -> error("unexpected URL $url")
                    }
                }
            val resolver = AnantPlayRecipeResolver(fetcher)

            val versus =
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                )
            assertThat(versus)
                .isEqualTo(
                    VideoRecipeResolution.Ready(
                        "https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/playlist.m3u8",
                    ),
                )

            val redBull =
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "setlist-chicago"),
                )
            assertThat(redBull)
                .isEqualTo(
                    VideoRecipeResolution.Ready(
                        "https://play.redbull.com/main/v1/rbtv/en/us/http/rrn:content:videos:111.m3u8?device_group=group_5",
                    ),
                )

            val retro =
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                    VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                )
            assertThat(retro)
                .isEqualTo(VideoRecipeResolution.Ready("https://live.retrostrange.com/hls/stream.m3u8"))

            val ultimedia =
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "3m50u3f"),
                )
            assertThat(ultimedia)
                .isEqualTo(VideoRecipeResolution.Ready("https://assets.digiteka.com/encoded/abc/hls/manifest.m3u8"))

            assertThat(calls)
                .containsExactly(
                    "https://watch.versusmedia.com/live-channel",
                    "https://www.redbull.tv/en",
                    "https://retrostrange.com/",
                    "https://www.ultimedia.com/default/index/videogeneric/id/3m50u3f",
                    "https://www.ultimedia.com/deliver/generic/iframe/src/3m50u3f",
                ).inOrder()
        }

    @Test
    fun `resolver rejects hosts paths schemes and mismatched ids`(): Unit =
        runBlocking {
            val hostileLinks =
                listOf(
                    "https://evil.example/playlist.m3u8",
                    "http://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/playlist.m3u8",
                    "https://vz-6aea00de-b2b.b-cdn.net/87b3a5c6/playlist.mp4",
                    "https://user:pass@vz-6aea00de-b2b.b-cdn.net/87b3a5c6/playlist.m3u8",
                )
            for (link in hostileLinks) {
                val html = """{id:1253136177,name:"David",hls_link:"$link"},{id:2,name:"Next"}"""
                val resolution =
                    AnantPlayRecipeResolver { html }
                        .resolve(
                            AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                            VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                        )
                assertThat(resolution)
                    .isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.INVALID_RESPONSE))
            }

            var calls = 0
            val counting =
                RecipePageFetcher {
                    calls++
                    error("must not fetch")
                }
            val resolver = AnantPlayRecipeResolver(counting)
            assertThat(
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "other"),
                ),
            ).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND))
            assertThat(
                resolver.resolve(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Browse(VideoBrowseCategory.MOVIES, ""),
                ),
            ).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.UNSUPPORTED))
            assertThat(
                resolver.resolve(
                    "unknown",
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                ),
            ).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE))
            assertThat(calls).isEqualTo(0)
        }

    @Test
    fun `resolver maps refused and transport failures to visible failures`(): Unit =
        runBlocking {
            val refused =
                AnantPlayRecipeResolver { throw RecipePageRefusedException() }
                    .resolve(
                        AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                        VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                    )
            assertThat(refused).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.REFUSED))

            val network =
                AnantPlayRecipeResolver { throw java.io.IOException("offline") }
                    .resolve(
                        AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                        VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                    )
            assertThat(network).isEqualTo(VideoRecipeResolution.Failed(VideoRecipeFailure.NETWORK))
        }

    private companion object {
        const val VERSUS_PAGE =
            """{id:1253136177,name:"David",hls_link:"https:\/\/vz-6aea00de-b2b.b-cdn.net\/87b3a5c6\/playlist.m3u8"},{id:2}"""

        const val RED_BULL_PAGE =
            """[{\"id\":\"rrn:content:videos:111\",\"uri_slug\":\"setlist-chicago\"},
            {"data":{"manifest_url":"https://play.redbull.com/main/v1/rbtv/en/us/http/rrn:content:videos:111.m3u8?device_group=group_5"}}]"""

        const val RETRO_PAGE =
            """<iframe src="https://live.retrostrange.com/hls/stream.m3u8"></iframe>"""

        const val ULTIMEDIA_PAGE =
            """<iframe src="//www.ultimedia.com/deliver/generic/iframe/src/3m50u3f"></iframe>"""

        const val ULTIMEDIA_IFRAME =
            """{"hls_auto":"https:\/\/assets.digiteka.com\/encoded\/abc\/hls\/manifest.m3u8"}"""
    }
}
