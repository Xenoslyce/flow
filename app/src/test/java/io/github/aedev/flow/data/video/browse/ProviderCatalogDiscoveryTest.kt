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

class ProviderCatalogDiscoveryTest {
    @Test
    fun `red bull page parser returns typed media records and excludes non media entries`() {
        val clipId = "rrn:content:videos:clip-a"
        val filmId = "rrn:content:films:film-a"
        val episodeId = "rrn:content:episode-videos:ep-a"
        val replayId = "rrn:content:live-videos:live-a"
        val liveId = "rrn:content:live-videos:live-b"
        val page =
            redBullPage(
                objects =
                    listOf(
                        redBullContentObject(
                            id = clipId,
                            slug = "toast-trials",
                            title = "Toast trials",
                            contentType = "clip",
                            durationMs = 1_529_000,
                            playable = true,
                            subheading = "Obstacle course challenge by Disguised Toast",
                        ),
                        redBullContentObject(
                            id = "page:$filmId",
                            slug = "the-way-out",
                            title = "The Way Out",
                            contentType = "film",
                            type = "page",
                            durationMs = 3_729_000,
                            subheading = "An action-packed tribute to the culture of skiing",
                        ),
                        redBullContentObject(
                            id = episodeId,
                            slug = "inside-pro-surfing-s2-e11",
                            title = "Philippines Pro",
                            contentType = "episode",
                            durationMs = 2_642_000,
                            playable = true,
                            showName = "Inside Pro Surfing",
                            season = 2,
                            episode = 11,
                            subheading = "Inside Pro Surfing S2E11",
                            badges = listOf("new_episode"),
                        ),
                        redBullContentObject(
                            id = replayId,
                            slug = "king-air-replay",
                            title = "Red Bull King of the Air Day 3 livestream",
                            contentType = "live_program",
                            playable = true,
                            badges = listOf("replay_available"),
                        ),
                        redBullContentObject(
                            id = liveId,
                            slug = "king-air-on-now",
                            title = "Kiteboarding final",
                            contentType = "live_program",
                            playable = true,
                            badges = listOf("on_now"),
                        ),
                        redBullContentObject(
                            id = "rrn:content:shows:show-a",
                            slug = "inside-pro-surfing",
                            title = "Inside Pro Surfing",
                            contentType = "show",
                            type = "page",
                        ),
                        redBullContentObject(
                            id = "rrn:content:person-profiles:person-a",
                            slug = "some-talent",
                            title = "Some Talent",
                            contentType = "talent",
                            type = "page",
                        ),
                        redBullContentObject(
                            id = "rrn:content:video-channels:channel-a",
                            slug = "padel-stream",
                            title = "Padel",
                            contentType = "video_channel",
                            playable = true,
                        ),
                    ),
                manifests =
                    listOf(
                        redBullManifestUrl(clipId),
                        redBullManifestUrl(filmId),
                        redBullManifestUrl(episodeId),
                        redBullManifestUrl(replayId),
                        redBullManifestUrl(liveId),
                    ),
                extraJson = """{"session":{"token":"secret-session-token"}}""",
            )

        val parsed = parseRedBullCatalogPage(page)

        assertThat(parsed.pageRecognized).isTrue()
        val bySlug = parsed.records.associateBy(ProviderCatalogRecord::stableId)
        assertThat(bySlug.keys)
            .containsExactly(
                "toast-trials",
                "the-way-out",
                "inside-pro-surfing-s2-e11",
                "king-air-replay",
                "king-air-on-now",
            ).inOrder()

        val clip = bySlug.getValue("toast-trials")
        assertThat(clip.key).isEqualTo("486b11526a74:toast-trials")
        assertThat(clip.providerContentId).isEqualTo(clipId)
        assertThat(clip.kind).isEqualTo(ProviderMediaKind.CLIP)
        assertThat(clip.title).isEqualTo("Toast trials")
        assertThat(clip.channelName).isEqualTo("Red Bull TV")
        assertThat(clip.durationSeconds).isEqualTo(1529)
        assertThat(clip.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(clip.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(clip.aliases).containsExactly("Obstacle course challenge by Disguised Toast")

        val film = bySlug.getValue("the-way-out")
        assertThat(film.providerContentId).isEqualTo(filmId)
        assertThat(film.kind).isEqualTo(ProviderMediaKind.FILM)
        assertThat(film.durationSeconds).isEqualTo(3729)
        assertThat(film.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(film.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(film.format).isNotEqualTo(VideoEntryFormat.OFFICIAL_FILM)

        val episode = bySlug.getValue("inside-pro-surfing-s2-e11")
        assertThat(episode.kind).isEqualTo(ProviderMediaKind.EPISODE)
        assertThat(episode.showTitle).isEqualTo("Inside Pro Surfing")
        assertThat(episode.seasonNumber).isEqualTo(2)
        assertThat(episode.episodeNumber).isEqualTo(11)
        assertThat(episode.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(episode.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(episode.format).isNotEqualTo(VideoEntryFormat.OFFICIAL_FULL_EPISODE)

        val replay = bySlug.getValue("king-air-replay")
        assertThat(replay.kind).isEqualTo(ProviderMediaKind.LIVE_PROGRAM)
        assertThat(replay.durationSeconds).isEqualTo(0)
        assertThat(replay.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(replay.format).isEqualTo(VideoEntryFormat.ORIGINAL_REPLAY)

        val live = bySlug.getValue("king-air-on-now")
        assertThat(live.availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(live.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)

        assertThat(parsed.records.toString().contains("secret-session-token")).isFalse()

        val index = ProviderCatalogMapping.searchIndex(parsed.records, VideoBrowseCategory.TV_SERIES)
        val clipHit = index.search("toast trials").single()
        assertThat(clipHit.primary.key).isEqualTo("486b11526a74:toast-trials")
        assertThat(clipHit.primary.playback)
            .isEqualTo(
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "toast-trials"),
                ),
            )
        assertThat(clipHit.primary.origin).isEqualTo(VideoEntryOrigin.ORIGINAL_PROVIDER)
        assertThat(clipHit.primary.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(clipHit.sources).containsExactly(VideoCatalogSource.ANANTPLAY_RECIPE)

        val episodeHit = index.search("Inside Pro Surfing").single()
        assertThat(episodeHit.primary.key).isEqualTo("486b11526a74:inside-pro-surfing-s2-e11")
        assertThat(
            episodeHit.group.identity
                ?.providerIds
                ?.get("redbull"),
        ).isEqualTo(episodeId)
        assertThat(index.search("S2E11").map { it.primary.key })
            .containsExactly("486b11526a74:inside-pro-surfing-s2-e11")
        assertThat(index.search("redbull:$episodeId").map { it.primary.key })
            .containsExactly("486b11526a74:inside-pro-surfing-s2-e11")
        assertThat(index.search("THE WAY OUT").map { it.primary.key })
            .containsExactly("486b11526a74:the-way-out")
        assertThat(index.search("secret").isEmpty()).isTrue()
    }

    @Test
    fun `empty malformed oversized and over cap pages stay bounded without records`() {
        for (html in listOf("", "   ", "<html><body>nothing</body></html>")) {
            val parsed = parseRedBullCatalogPage(html)
            assertThat(parsed.pageRecognized).isFalse()
            assertThat(parsed.records).isEmpty()
        }

        val malformed =
            redBullPage(
                objects =
                    listOf(
                        redBullContentObject("not-a-content-id", "bad-id", "Bad", "clip", playable = true),
                        redBullContentObject("rrn:content:videos:bad-title", "bad-title", "   ", "clip", playable = true),
                        redBullContentObject(
                            "rrn:content:videos:bad-kind",
                            "bad-kind",
                            "Bad kind",
                            "show",
                            type = "page",
                        ),
                        redBullContentObject(
                            "rrn:content:videos:bad-slug",
                            "../bad",
                            "Bad slug",
                            "clip",
                            playable = true,
                        ),
                    ),
            )
        assertThat(parseRedBullCatalogPage(malformed).records).isEmpty()

        val nested =
            """
            {"id":"rrn:content:videos:deep","uri_slug":"deep","title":"Deep","content_type":"clip",
            "playable":true,"extra":${"{".repeat(RED_BULL_MAX_OBJECT_DEPTH + 2)}}}
            """.trimIndent()
        assertThat(parseRedBullCatalogPage(nested).records).isEmpty()

        val oversizedPage = "x".repeat(RED_BULL_MAX_PAGE_CHARS + 1)
        val oversizedPageParse = parseRedBullCatalogPage(oversizedPage)
        assertThat(oversizedPageParse.pageRecognized).isFalse()
        assertThat(oversizedPageParse.records).isEmpty()

        val hugeId = "rrn:content:videos:huge"
        val hugeObject =
            """
            {"id":"$hugeId","uri_slug":"huge","title":"Huge","content_type":"clip","playable":true,
            "pad":"${"x".repeat(RED_BULL_MAX_OBJECT_CHARS + 1)}"}
            """.trimIndent()
        val hugePage = redBullPage(listOf(hugeObject), manifests = listOf(redBullManifestUrl(hugeId)))
        val hugeParsed = parseRedBullCatalogPage(hugePage)
        assertThat(hugeParsed.pageRecognized).isTrue()
        assertThat(hugeParsed.records).isEmpty()

        val manyObjects =
            (0 until RED_BULL_MAX_RECORDS + 20).map { index ->
                redBullContentObject(
                    id = "rrn:content:videos:bulk-$index",
                    slug = "bulk-$index",
                    title = "Bulk $index",
                    contentType = "clip",
                    playable = true,
                )
            }
        val capped = parseRedBullCatalogPage(redBullPage(manyObjects)).records
        assertThat(capped).hasSize(RED_BULL_MAX_RECORDS)
        assertThat(capped.all { it.availability == VideoEntryAvailability.UNAVAILABLE }).isTrue()
    }

    @Test
    fun `discovery integration fetches only fixed red bull page and validates before fetching`() =
        runBlocking {
            val calls = mutableListOf<Pair<String, String>>()
            val fetcher =
                object : RecipePageFetcher {
                    override fun fetch(url: String): String = error("unexpected one-arg fetch")

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String {
                        calls += recipeId to url
                        return redBullRevalidationPage()
                    }
                }
            val discovery = RedBullCatalogDiscovery(fetcher)

            val discovered = discovery.discover()
            assertThat(discovered).isInstanceOf(ProviderCatalogDiscoveryResult.Loaded::class.java)
            val loaded = discovered as ProviderCatalogDiscoveryResult.Loaded
            assertThat(loaded.records).hasSize(6)
            assertThat(calls).containsExactly(AnantPlayRecipeCatalog.RECIPE_RED_BULL to "https://www.redbull.tv/en")

            val verified =
                discovery.revalidate(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-b"),
                    expectedContentId = "rrn:content:videos:bbb",
                )
            assertThat(verified).isInstanceOf(ProviderCatalogRevalidation.Verified::class.java)
            val verifiedResult = verified as ProviderCatalogRevalidation.Verified
            assertThat(verifiedResult.manifestUrl).isEqualTo(redBullManifestUrl("rrn:content:videos:bbb"))
            assertThat(calls).hasSize(2)

            val callsBeforeRejected = calls.size
            assertThat(
                discovery.revalidate(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-b"),
                ),
            ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNKNOWN_RECIPE))
            assertThat(
                discovery.revalidate(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Live(VideoBrowseCategory.SPORTS, "slug-b"),
                ),
            ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNSUPPORTED))
            assertThat(
                discovery.revalidate(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.TV_SERIES,
                    "../bad",
                ),
            ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.INVALID_ID))
            assertThat(calls).hasSize(callsBeforeRejected)

            val refused = RedBullCatalogDiscovery(RecipePageFetcher { throw RecipePageRefusedException() })
            assertThat(refused.discover())
                .isEqualTo(ProviderCatalogDiscoveryResult.Failed(ProviderCatalogFailure.REFUSED))
            assertThat(
                refused.revalidate(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.TV_SERIES,
                    "slug-b",
                ),
            ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.REFUSED))

            val offline = RedBullCatalogDiscovery(RecipePageFetcher { throw IOException() })
            assertThat(offline.discover())
                .isEqualTo(ProviderCatalogDiscoveryResult.Failed(ProviderCatalogFailure.NETWORK))
            val invalid = RedBullCatalogDiscovery(RecipePageFetcher { throw RecipePageInvalidException() })
            assertThat(invalid.discover())
                .isEqualTo(ProviderCatalogDiscoveryResult.Failed(ProviderCatalogFailure.INVALID_RESPONSE))
        }
}
