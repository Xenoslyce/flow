/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class YouTubePublicPageParsersTest {
    @Test
    fun `extracts the assigned json with braces inside strings intact`() {
        val page =
            """
            <html><head><title>results</title></head><body>
            <script>var ytInitialData = {"a":{"b":"quoted } brace","c":1}};</script>
            <script>var ytInitialPlayerResponse = {"playabilityStatus":{"status":"OK"}};</script>
            </body></html>
            """.trimIndent()
        val data = YouTubePublicPages.extractAssignedJson(page, "ytInitialData")
        assertThat(data).isEqualTo("""{"a":{"b":"quoted } brace","c":1}}""")
        val player = YouTubePublicPages.extractAssignedJson(page, "ytInitialPlayerResponse")
        assertThat(player).isEqualTo("""{"playabilityStatus":{"status":"OK"}}""")
    }

    @Test
    fun `extract returns null for missing anchors and truncated objects`() {
        assertThat(YouTubePublicPages.extractAssignedJson("<html></html>", "ytInitialData")).isNull()
        val truncated = """<script>var ytInitialData = {"a":{"b":"open ended""""
        assertThat(YouTubePublicPages.extractAssignedJson(truncated, "ytInitialData")).isNull()
        val notAnAssignment = "ytInitialData something else entirely"
        assertThat(YouTubePublicPages.extractAssignedJson(notAnAssignment, "ytInitialData")).isNull()
    }

    @Test
    fun `parses search videos in result order with observed titles and channels`() {
        val page =
            searchPage(
                searchVideoRenderer("P1nydF443xM", "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.", "Disney Jr. ", "7:28"),
                searchVideoRenderer("bshREZx6vdY", "Season 1 Full Episodes | Bluey", "Bluey - Official Channel", "38:36"),
                searchVideoRenderer("zK9sx5Z7gvw", "2016 Bluey Pilot Part 2", "Clyde", null),
            )
        val data = YouTubePublicPages.extractAssignedJson(page, "ytInitialData")
        val videos = YouTubePublicPages.parseSearchVideos(data!!)
        assertThat(videos).hasSize(3)
        assertThat(videos[0].videoId).isEqualTo("P1nydF443xM")
        assertThat(videos[0].title).isEqualTo("Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.")
        assertThat(videos[0].channelName).isEqualTo("Disney Jr. ")
        assertThat(videos[0].durationSeconds).isEqualTo(448)
        assertThat(videos[1].durationSeconds).isEqualTo(2316)
        assertThat(videos[2].durationSeconds).isNull()
    }

    @Test
    fun `builds the public urls with encoded queries and the video type filter`() {
        val search = YouTubePublicPages.searchUrl("Bluey season 1 episode 1")
        assertThat(search).isEqualTo("https://www.youtube.com/results?search_query=Bluey%20season%201%20episode%201&sp=EgIQAQ%253D%253D")
        assertThat(YouTubePublicPages.watchUrl("P1nydF443xM")).isEqualTo("https://www.youtube.com/watch?v=P1nydF443xM")
        assertThat(YouTubePublicPages.oembedUrl("P1nydF443xM"))
            .isEqualTo("https://www.youtube.com/oembed?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3DP1nydF443xM&format=json")
    }

    @Test
    fun `parses oembed attribution`() {
        val body =
            """
            {"title":"Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
             "author_name":"Disney Jr. ","author_url":"https://www.youtube.com/@disneyjr",
             "provider_name":"YouTube"}
            """.trimIndent()
        val oembed = YouTubePublicPages.parseOEmbed(body)!!
        assertThat(oembed.title).isEqualTo("Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.")
        assertThat(oembed.authorName).isEqualTo("Disney Jr. ")
        assertThat(oembed.authorUrl).isEqualTo("https://www.youtube.com/@disneyjr")
        assertThat(YouTubePublicPages.parseOEmbed("not json")).isNull()
    }

    @Test
    fun `parses watch playability with region availability`() {
        val page =
            watchPage(
                watchPlayerResponse(
                    videoId = "P1nydF443xM",
                    title = "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                    author = "Disney Jr.",
                    channelId = DISNEY_JR_CHANNEL_ID,
                    lengthSeconds = 448,
                ),
            )
        val playerJson = YouTubePublicPages.extractAssignedJson(page, "ytInitialPlayerResponse")!!
        val details = YouTubePublicPages.parseWatchDetails(playerJson)!!
        assertThat(details.playabilityStatus).isEqualTo("OK")
        assertThat(details.title).isEqualTo("Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.")
        assertThat(details.author).isEqualTo("Disney Jr.")
        assertThat(details.channelId).isEqualTo(DISNEY_JR_CHANNEL_ID)
        assertThat(details.lengthSeconds).isEqualTo(448)
        assertThat(details.isLiveContent).isFalse()
        assertThat(details.isUnlisted).isFalse()
        assertThat(details.ownerChannelName).isEqualTo("Disney Jr.")
        assertThat(details.uploadDate).isEqualTo("2022-11-01")
        assertThat(details.usAvailable).isTrue()
        assertThat(details.availableCountries).containsExactly("US", "GB", "CA").inOrder()
    }

    @Test
    fun `watch details report unplayable, live and unlisted states`() {
        val unplayable =
            YouTubePublicPages.parseWatchDetails(
                watchPlayerResponse(
                    videoId = "gone",
                    title = "Gone",
                    author = "A",
                    channelId = "UC1",
                    lengthSeconds = 100,
                    playability = "UNPLAYABLE",
                ),
            )!!
        assertThat(unplayable.playabilityStatus).isEqualTo("UNPLAYABLE")

        val live =
            YouTubePublicPages.parseWatchDetails(
                watchPlayerResponse(
                    videoId = "live",
                    title = "Live",
                    author = "A",
                    channelId = "UC1",
                    lengthSeconds = 0,
                    isLiveContent = true,
                ),
            )!!
        assertThat(live.isLiveContent).isTrue()

        val unlisted =
            YouTubePublicPages.parseWatchDetails(
                watchPlayerResponse(
                    videoId = "hidden",
                    title = "Hidden",
                    author = "A",
                    channelId = "UC1",
                    lengthSeconds = 100,
                    isUnlisted = true,
                ),
            )!!
        assertThat(unlisted.isUnlisted).isTrue()

        val openRegion =
            YouTubePublicPages.parseWatchDetails(
                watchPlayerResponse(
                    videoId = "open",
                    title = "Open",
                    author = "A",
                    channelId = "UC1",
                    lengthSeconds = 100,
                    availableCountries = emptyList(),
                ),
            )!!
        assertThat(openRegion.usAvailable).isNull()
    }
}
