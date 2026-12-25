/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class NativeSourceExpansionTest {
    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `internet archive catalog keeps public feature films and rejects unsafe identifiers`() {
        val page = parseInternetArchiveCatalogPage(IA_CATALOG_JSON)
        assertThat(page.provider).isEqualTo(NativeVideoProvider.INTERNET_ARCHIVE)
        assertThat(page.mediaFormat).isEqualTo(NativeVideoFormat.PROGRESSIVE_MP4)
        assertThat(page.records.map { it.stableId })
            .containsExactly(IA_ID, "another_film")
            .inOrder()
        val first = page.records.first()
        assertThat(first.key).isEqualTo("7f3a9c2e5b41:$IA_ID")
        assertThat(first.title).isEqualTo("Night of the Living Dead")
        assertThat(first.channelName).isEqualTo("George A. Romero")
        assertThat(first.kind).isEqualTo(ProviderMediaKind.FILM)
        assertThat(first.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(first.format).isEqualTo(VideoEntryFormat.OFFICIAL_FILM)
        assertThat(first.aliases).containsExactly("1968")
        assertThat(first.toString()).doesNotContain("http")
        val second = page.records[1]
        assertThat(second.title).isEqualTo("Another Film Alternate Title")
        assertThat(second.channelName).isEqualTo("Fritz Lang, Writer")
        assertThat(second.aliases).containsExactly("1927")
        assertThat(parseInternetArchiveCatalogPage("").records).isEmpty()
        assertThat(parseInternetArchiveCatalogPage(" ".repeat(MAX_NATIVE_PAGE_CHARS + 1)).records).isEmpty()
        assertThat(runCatching { parseInternetArchiveCatalogPage("not json") }.exceptionOrNull())
            .isInstanceOf(RecipePageInvalidException::class.java)
        assertThat(runCatching { parseInternetArchiveCatalogPage("""{"response":{}}""") }.exceptionOrNull())
            .isInstanceOf(RecipePageInvalidException::class.java)

        val index = NativeProviderCatalogMapping.searchIndex(page)
        assertThat(index.search("Living").map { it.primary.key }).containsExactly("7f3a9c2e5b41:$IA_ID")
        val metadata = NativeProviderCatalogMapping.metadata(page).entries.getValue(first.key)
        assertThat(metadata.identity!!.providerIds).containsExactly("archive", IA_ID)
        assertThat(metadata.aliases).containsExactly("1968")
        val item = NativeProviderCatalogMapping.mediaCatalogItems(page).first().entry
        assertThat(item.playback)
            .isEqualTo(
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = NativeVideoProvider.INTERNET_ARCHIVE.recipeId,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, IA_ID),
                ),
            )
    }

    @Test
    fun `nasa catalog keeps video clips and excludes audio and blank titles`() {
        val page = parseNasaCatalogPage(NASA_CATALOG_JSON)
        assertThat(page.provider).isEqualTo(NativeVideoProvider.NASA)
        assertThat(page.mediaFormat).isEqualTo(NativeVideoFormat.PROGRESSIVE_MP4)
        assertThat(page.records).hasSize(1)
        val record = page.records.single()
        assertThat(record.key).isEqualTo("2c8e4d9a6f13:$NASA_ID")
        assertThat(record.title).isEqualTo("Artemis Launch")
        assertThat(record.channelName).isEqualTo("KSC")
        assertThat(record.kind).isEqualTo(ProviderMediaKind.CLIP)
        assertThat(record.format).isEqualTo(VideoEntryFormat.STANDARD)
        assertThat(record.toString()).doesNotContain("http")
        assertThat(parseNasaCatalogPage("").records).isEmpty()
        assertThat(parseNasaCatalogPage(" ".repeat(MAX_NATIVE_PAGE_CHARS + 1)).records).isEmpty()
        assertThat(runCatching { parseNasaCatalogPage("not json") }.exceptionOrNull())
            .isInstanceOf(RecipePageInvalidException::class.java)
        assertThat(runCatching { parseNasaCatalogPage("""{"collection":{}}""") }.exceptionOrNull())
            .isInstanceOf(RecipePageInvalidException::class.java)

        val index = NativeProviderCatalogMapping.searchIndex(page)
        assertThat(index.search("Artemis").map { it.primary.key }).containsExactly("2c8e4d9a6f13:$NASA_ID")
        val metadata = NativeProviderCatalogMapping.metadata(page).entries.getValue(record.key)
        assertThat(metadata.identity!!.providerIds).containsExactly("nasa", NASA_ID)
        assertThat(metadata.providerNames).containsExactly("NASA Image and Video Library", "KSC")
    }

    @Test
    fun `internet archive playback rederives direct mp4 and falls back across metadata shapes`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, IA_ID)
            val fetcher = nativeFakeFetcher(IA_METADATA_URL to iaMetadataJson())
            val resolved =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    title,
                    fetcher,
                    now = NATIVE_FIXED_NOW,
                )
            assertThat(resolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.INTERNET_ARCHIVE,
                        input = title,
                        mediaUrl = IA_MEDIA_URL,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )
            assertThat(fetcher.requests)
                .containsExactly(NativeVideoProvider.INTERNET_ARCHIVE.recipeId to IA_METADATA_URL)

            val d1d2Fetcher = nativeFakeFetcher(IA_METADATA_URL to iaMetadataJson(server = null))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    title,
                    d1d2Fetcher,
                ),
            ).isEqualTo(resolved)

            val caServerFetcher =
                nativeFakeFetcher(
                    IA_METADATA_URL to
                        iaMetadataJson(server = "dn790007.ca.archive.org"),
                )
            val caResolved =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    title,
                    caServerFetcher,
                )
            assertThat(caResolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.INTERNET_ARCHIVE,
                        input = title,
                        mediaUrl =
                            "https://dn790007.ca.archive.org/12/items/$IA_ID/$IA_FILE_NAME",
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )

            val fallbackFiles =
                """
                [
                  {"name":"private.mp4","format":"MPEG4","private":"true"},
                  {"name":"audio.ogg","format":"Ogg Vorbis"},
                  {"name":"wrong-format.mp4","format":"JPEG"},
                  {"name":"second_choice.mp4","format":"h.264"}
                ]
                """
            val fallbackFetcher =
                nativeFakeFetcher(IA_METADATA_URL to iaMetadataJson(filesJson = fallbackFiles))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    title,
                    fallbackFetcher,
                ),
            ).isEqualTo(
                NativePlaybackResolution.Ready(
                    provider = NativeVideoProvider.INTERNET_ARCHIVE,
                    input = title,
                    mediaUrl =
                        "https://ia801604.us.archive.org/12/items/$IA_ID/second_choice.mp4",
                    format = NativeVideoFormat.PROGRESSIVE_MP4,
                    isLive = false,
                ),
            )

            val spacesFiles =
                """
                [
                  {"name":"The Film (Restored).mp4","format":"MPEG4"}
                ]
                """
            val spacesFetcher =
                nativeFakeFetcher(IA_METADATA_URL to iaMetadataJson(filesJson = spacesFiles))
            val spacesResolved =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    title,
                    spacesFetcher,
                )
            assertThat(spacesResolved).isInstanceOf(NativePlaybackResolution.Ready::class.java)
            assertThat((spacesResolved as NativePlaybackResolution.Ready).mediaUrl)
                .isEqualTo(
                    "https://ia801604.us.archive.org/12/items/$IA_ID/The%20Film%20(Restored).mp4",
                )
            assertThat(
                NativeProviderPolicies
                    .forProvider(NativeVideoProvider.INTERNET_ARCHIVE)
                    .allowsPlaybackUrl(spacesResolved.mediaUrl),
            ).isTrue()
        }

    @Test
    fun `internet archive playback rejects wrong titles restricted items and bad files`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, IA_ID)
            val untouched = NativeFakeFetcher { _, _ -> throw AssertionError("no fetch expected") }
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, IA_ID),
                    untouched,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../escape"),
                    untouched,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(untouched.requests).isEmpty()

            val cases =
                listOf(
                    iaMetadataJson(identifier = "different_film") to NativePlaybackFailure.INVALID_RESPONSE,
                    iaMetadataJson(mediaType = "audio") to NativePlaybackFailure.NOT_PUBLIC,
                    iaMetadataJson(accessRestricted = "true") to NativePlaybackFailure.NOT_PUBLIC,
                    iaMetadataJson(collection = "some_other_collection") to NativePlaybackFailure.LICENSE_NOT_ALLOWED,
                    iaMetadataJson(dir = "/12/items/different_film") to NativePlaybackFailure.INVALID_RESPONSE,
                    iaMetadataJson(server = "evil.example", d1 = "evil", d2 = "example") to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    iaMetadataJson(filesJson = """[{"name":"$IA_ID.mp4","format":"MPEG4","private":"true"}]""") to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    iaMetadataJson(filesJson = """[{"name":"$IA_ID.webm","format":"WebM"}]""") to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    iaMetadataJson(filesJson = """[{"name":"../$IA_ID.mp4","format":"MPEG4"}]""") to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    iaMetadataJson(filesJson = """[{"name":"$IA_ID.mp4?token=1","format":"MPEG4"}]""") to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    "not json" to NativePlaybackFailure.INVALID_RESPONSE,
                )
            for ((body, expected) in cases) {
                val fetcher = nativeFakeFetcher(IA_METADATA_URL to body)
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(
                        NativeVideoProvider.INTERNET_ARCHIVE,
                        title,
                        fetcher,
                    ),
                ).isEqualTo(NativePlaybackResolution.Failed(expected))
            }
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    title,
                    NativeFakeFetcher { _, _ -> throw RecipePageNotFoundException() },
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_FOUND))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.INTERNET_ARCHIVE,
                    title,
                    NativeFakeFetcher { _, _ -> throw IOException("offline") },
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.NETWORK))
        }

    @Test
    fun `nasa playback rederives asset mp4 and prefers medium then falls back`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NASA_ID)
            val fetcher = nativeFakeFetcher(NASA_ASSET_URL to nasaAssetJson())
            val resolved =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.NASA,
                    title,
                    fetcher,
                    now = NATIVE_FIXED_NOW,
                )
            assertThat(resolved)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.NASA,
                        input = title,
                        mediaUrl = NASA_MEDIA_URL,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )
            assertThat(fetcher.requests)
                .containsExactly(NativeVideoProvider.NASA.recipeId to NASA_ASSET_URL)

            val origOnly =
                nativeFakeFetcher(
                    NASA_ASSET_URL to
                        nasaAssetJson(
                            hrefs =
                                listOf(
                                    "https://images-assets.nasa.gov/video/$NASA_ID/$NASA_ID~orig.mp4",
                                    "https://images-assets.nasa.gov/video/$NASA_ID/$NASA_ID~thumb.jpg",
                                ),
                        ),
                )
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.NASA, title, origOnly),
            ).isEqualTo(
                NativePlaybackResolution.Ready(
                    provider = NativeVideoProvider.NASA,
                    input = title,
                    mediaUrl = "https://images-assets.nasa.gov/video/$NASA_ID/$NASA_ID~orig.mp4",
                    format = NativeVideoFormat.PROGRESSIVE_MP4,
                    isLive = false,
                ),
            )
        }

    @Test
    fun `nasa playback rejects wrong asset ids off policy urls and missing assets`() =
        runBlocking {
            val title = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NASA_ID)
            val untouched = NativeFakeFetcher { _, _ -> throw AssertionError("no fetch expected") }
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.NASA,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, NASA_ID),
                    untouched,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.UNSUPPORTED_INPUT))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.NASA,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "../$NASA_ID"),
                    untouched,
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_ID))
            assertThat(untouched.requests).isEmpty()

            val cases =
                listOf(
                    nasaAssetJson(hrefs = listOf("https://evil.example/video/$NASA_ID/$NASA_ID~medium.mp4")) to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    nasaAssetJson(hrefs = listOf("https://images-assets.nasa.gov/video/other/$NASA_ID~medium.mp4")) to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    nasaAssetJson(hrefs = listOf("https://images-assets.nasa.gov/video/$NASA_ID/$NASA_ID~medium.mp4?token=1")) to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    nasaAssetJson(hrefs = listOf("https://images-assets.nasa.gov/video/$NASA_ID/$NASA_ID~thumb.jpg")) to
                        NativePlaybackFailure.INVALID_RESPONSE,
                    nasaAssetJson(hrefs = emptyList()) to NativePlaybackFailure.INVALID_RESPONSE,
                    "not json" to NativePlaybackFailure.INVALID_RESPONSE,
                )
            for ((body, expected) in cases) {
                val fetcher = nativeFakeFetcher(NASA_ASSET_URL to body)
                assertThat(
                    NativeVideoProviderRegistry.resolvePlayback(NativeVideoProvider.NASA, title, fetcher),
                ).isEqualTo(NativePlaybackResolution.Failed(expected))
            }
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.NASA,
                    title,
                    NativeFakeFetcher { _, _ -> throw RecipePageNotFoundException() },
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_FOUND))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.NASA,
                    title,
                    NativeFakeFetcher { _, _ -> throw RecipePageRefusedException() },
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.REFUSED))
        }

    @Test
    fun `expanded policy allows only documented archive and nasa hosts and direct mp4 routes`() {
        val archive = NativeProviderPolicies.forProvider(NativeVideoProvider.INTERNET_ARCHIVE)
        assertThat(archive.allowsPageUrl(IA_SEARCH_URL)).isTrue()
        assertThat(archive.allowsPageUrl(IA_METADATA_URL)).isTrue()
        assertThat(archive.allowsPageUrl("https://archive.org/download/$IA_ID/$IA_FILE_NAME")).isFalse()
        assertThat(archive.allowsPageUrl("https://archive.org/details/$IA_ID")).isFalse()
        assertThat(archive.allowsPlaybackUrl(IA_MEDIA_URL)).isTrue()
        assertThat(archive.allowsPlaybackUrl("https://dn790007.ca.archive.org/7/items/film/film.mp4")).isTrue()
        assertThat(archive.allowsPlaybackUrl("https://archive.org/download/$IA_ID/$IA_FILE_NAME")).isFalse()
        assertThat(archive.allowsPlaybackUrl("https://ia801604.us.archive.org/12/items/$IA_ID/$IA_ID.mp4?token=1"))
            .isFalse()
        assertThat(archive.allowsPlaybackUrl("https://ia801604.us.archive.org/12/items/$IA_ID/$IA_ID.m3u8"))
            .isFalse()
        assertThat(archive.allowsPlaybackUrl("https://evil.example/12/items/$IA_ID/$IA_ID.mp4")).isFalse()

        val nasa = NativeProviderPolicies.forProvider(NativeVideoProvider.NASA)
        assertThat(nasa.allowsPageUrl(NASA_SEARCH_URL)).isTrue()
        assertThat(nasa.allowsPageUrl(NASA_ASSET_URL)).isTrue()
        assertThat(nasa.allowsPageUrl("https://images-api.nasa.gov/search/other")).isFalse()
        assertThat(nasa.allowsPlaybackUrl(NASA_MEDIA_URL)).isTrue()
        assertThat(nasa.allowsPlaybackUrl("https://images-assets.nasa.gov/video/$NASA_ID/${NASA_ID}~orig.mp4"))
            .isTrue()
        assertThat(nasa.allowsPlaybackUrl("https://images-assets.nasa.gov/video/$NASA_ID/${NASA_ID}~orig.mp4?token=1"))
            .isFalse()
        assertThat(nasa.allowsPlaybackUrl("https://images-assets.nasa.gov/image/$NASA_ID/${NASA_ID}~orig.mp4"))
            .isFalse()
        assertThat(nasa.allowsPlaybackUrl("https://evil.example/video/$NASA_ID/${NASA_ID}~medium.mp4"))
            .isFalse()
        assertThat(archive.allowsPlaybackUrl(IA_MEDIA_URL.replace("https://", "http://"))).isFalse()
        assertThat(nasa.allowsPlaybackUrl(NASA_MEDIA_URL.replace("https://", "https://user:pass@")))
            .isFalse()

        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.INTERNET_ARCHIVE.recipeId, IA_MEDIA_URL)).isTrue()
        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.INTERNET_ARCHIVE.recipeId, NASA_MEDIA_URL)).isFalse()
        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.NASA.recipeId, NASA_MEDIA_URL)).isTrue()
        assertThat(isApprovedRecipePlaybackUrl(NativeVideoProvider.NASA.recipeId, IA_MEDIA_URL)).isFalse()
    }

    @Test
    fun `new sources discover revalidate and keep catalog separate from stream resolution`() =
        runTest(dispatcher) {
            val fetcher =
                nativeFakeFetcher(
                    IA_SEARCH_URL to IA_CATALOG_JSON,
                    NASA_SEARCH_URL to NASA_CATALOG_JSON,
                    IA_METADATA_URL to iaMetadataJson(),
                    NASA_ASSET_URL to nasaAssetJson(),
                )
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val iaPage =
                (discovery.discover(NativeVideoProvider.INTERNET_ARCHIVE) as NativeCatalogResult.Loaded).page
            assertThat(iaPage.records.map { it.stableId }).containsExactly(IA_ID, "another_film")
            assertThat(iaPage.toString()).doesNotContain("http")
            val nasaPage =
                (discovery.discover(NativeVideoProvider.NASA) as NativeCatalogResult.Loaded).page
            assertThat(nasaPage.records.map { it.stableId }).containsExactly(NASA_ID)
            assertThat(nasaPage.toString()).doesNotContain("http")

            val iaTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, IA_ID)
            assertThat(
                discovery.revalidate(
                    NativeVideoProvider.INTERNET_ARCHIVE.recipeId,
                    iaTitle,
                    expectedContentId = IA_ID,
                ),
            ).isInstanceOf(NativeCatalogRevalidation.Verified::class.java)
            assertThat(
                discovery.revalidate(
                    NativeVideoProvider.INTERNET_ARCHIVE.recipeId,
                    iaTitle,
                    expectedContentId = "other_film",
                ),
            ).isEqualTo(NativeCatalogRevalidation.Failed(NativeRevalidationFailure.METADATA_MISMATCH))
            assertThat(
                discovery.revalidate(
                    NativeVideoProvider.NASA.recipeId,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "missing_video"),
                    expectedContentId = "missing_video",
                ),
            ).isEqualTo(NativeCatalogRevalidation.Failed(NativeRevalidationFailure.NOT_FOUND))

            val iaStream = discovery.resolvePlayback(NativeVideoProvider.INTERNET_ARCHIVE, iaTitle)
            assertThat(iaStream).isInstanceOf(NativePlaybackResolution.Ready::class.java)
            assertThat((iaStream as NativePlaybackResolution.Ready).mediaUrl).isEqualTo(IA_MEDIA_URL)
            val nasaTitle = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NASA_ID)
            val nasaStream = discovery.resolvePlayback(NativeVideoProvider.NASA, nasaTitle)
            assertThat(nasaStream).isInstanceOf(NativePlaybackResolution.Ready::class.java)
            assertThat((nasaStream as NativePlaybackResolution.Ready).mediaUrl).isEqualTo(NASA_MEDIA_URL)
        }

    @Test
    fun `strict page fetcher blocks new provider playback and off policy urls before transport`() {
        val strict = NativeVideoProviderRegistry.strictPageFetcher
        val blocked =
            listOf(
                NativeVideoProvider.INTERNET_ARCHIVE.recipeId to
                    "https://archive.org/download/$IA_ID/$IA_FILE_NAME",
                NativeVideoProvider.INTERNET_ARCHIVE.recipeId to IA_MEDIA_URL,
                NativeVideoProvider.NASA.recipeId to "https://images-api.nasa.gov/asset/../escape",
                NativeVideoProvider.NASA.recipeId to "https://evil.example/search",
                NativeVideoProvider.NASA.recipeId to "http://images-api.nasa.gov/search",
            )
        for ((recipeId, url) in blocked) {
            val error = runCatching { strict.fetch(recipeId, url) }.exceptionOrNull()
            assertThat(error).isInstanceOf(RecipePageInvalidException::class.java)
        }
    }

    @Test
    fun `episode and movie matrix distinguishes missing episodes false positives and valid stream responses`() =
        runBlocking {
            val b98Title = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, B98_SLUG)
            val b98Valid =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.B98,
                    b98Title,
                    nativeFakeFetcher(B98_PAGE_URL to b98PageHtml()),
                )
            assertThat(b98Valid)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.B98,
                        input = b98Title,
                        mediaUrl = B98_MP4_URL,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )

            val b98NonFirstEpisode =
                VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "mystery-mask-mix-up")
            val b98EpisodePage = "https://www.b98.tv/video/mystery-mask-mix-up/"
            val b98EpisodeMedia =
                "https://www.b98.tv/scooby-doo-where-are-you/mystery-mask-mix-up.mp4"
            val b98Episode =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.B98,
                    b98NonFirstEpisode,
                    nativeFakeFetcher(
                        b98EpisodePage to
                            """
                            <html><body><script type="application/ld+json">
                            {"@type":"VideoObject","contentUrl":"$b98EpisodeMedia"}
                            </script></body></html>
                            """.trimIndent(),
                    ),
                )
            assertThat(b98Episode)
                .isEqualTo(
                    NativePlaybackResolution.Ready(
                        provider = NativeVideoProvider.B98,
                        input = b98NonFirstEpisode,
                        mediaUrl = b98EpisodeMedia,
                        format = NativeVideoFormat.PROGRESSIVE_MP4,
                        isLive = false,
                    ),
                )

            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.B98,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "missing-episode"),
                    NativeFakeFetcher { _, _ -> throw RecipePageNotFoundException() },
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_FOUND))

            val falsePositive =
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.B98,
                    b98Title,
                    nativeFakeFetcher(
                        B98_PAGE_URL to
                            b98PageHtml(
                                contentUrl = "https://evil.example/scooby-doo/other-episode.mp4",
                            ),
                    ),
                )
            assertThat(falsePositive)
                .isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))

            val ubuMovie = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto")
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.UBU,
                    ubuMovie,
                    nativeFakeFetcher(UBU_PAGE_URL to UBU_FILM_HTML),
                ),
            ).isEqualTo(
                NativePlaybackResolution.Ready(
                    provider = NativeVideoProvider.UBU,
                    input = ubuMovie,
                    mediaUrl = UBU_SOURCE_URL,
                    format = NativeVideoFormat.HLS_TS,
                    isLive = false,
                ),
            )
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.UBU,
                    ubuMovie,
                    NativeFakeFetcher { _, _ -> throw RecipePageNotFoundException() },
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_FOUND))
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.UBU,
                    ubuMovie,
                    nativeFakeFetcher(UBU_PAGE_URL to "<html><body>wrong title page</body></html>"),
                ),
            ).isEqualTo(NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE))

            val otcsLive = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "live")
            assertThat(
                NativeVideoProviderRegistry.resolvePlayback(
                    NativeVideoProvider.OTCS,
                    otcsLive,
                    nativeFakeFetcher(OTCS_ROOT_URL to OTCS_ROOT_HTML),
                ),
            ).isEqualTo(
                NativePlaybackResolution.Ready(
                    provider = NativeVideoProvider.OTCS,
                    input = otcsLive,
                    mediaUrl = OTCS_STREAM_URL,
                    format = NativeVideoFormat.HLS_TS,
                    isLive = true,
                ),
            )
        }
}
