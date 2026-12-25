/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

class OfficialEpisodeResolverTest {
    private val bluey =
        catalogSeries(
            "tt7678620",
            "Bluey",
            82728,
            1 to "Magic Xylophone",
            2 to "Hospital",
            3 to "Keepy Uppy",
            5 to "Shadowlands",
        )
    private val alf = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.", 2 to "Strangers in the Night", 3 to "Looking For Lucky")
    private val clowns = catalogSeries("tt38066553", "Haha You Clowns", 256748, 1 to "Movie Night", 2 to "Viral", 3 to "Bomber Jacket")
    private val bears = catalogSeries("tt4839610", "We Bare Bears", 63401, 1 to "Our Stuff", 2 to "Viral Video", 7 to "Burrito")
    private val regularShow = catalogSeries("tt1710308", "Regular Show", 31132, 1 to "The Power", 2 to "Just Set Up the Chairs")

    @Test
    fun `resolves the verified official episode and records every near miss`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer(
                                        "P1nydF443xM",
                                        "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                        "Disney Jr. ",
                                        "7:28",
                                    ),
                                    searchVideoRenderer(
                                        "bshREZx6vdY",
                                        "Season 1 Full Episodes | Bluey",
                                        "Bluey - Official Channel",
                                        "38:36",
                                    ),
                                    searchVideoRenderer(
                                        "EJkn-r-rJJY",
                                        "Keepy Uppy / Magic Xylophone / Shadowlands | S1 E1 | Full Episode | Bluey",
                                        "Disney Jr. ",
                                        "20:31",
                                    ),
                                    searchVideoRenderer("fanvid01", "Magic Xylophone full episode Bluey", "Cartoon Clips Fan", "7:31"),
                                ),
                            )
                        }

                        url == "https://www.youtube.com/watch?v=P1nydF443xM" -> {
                            OnlineHttpResponse(
                                200,
                                watchPage(
                                    watchPlayerResponse(
                                        videoId = "P1nydF443xM",
                                        title = "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                        author = "Disney Jr.",
                                        channelId = DISNEY_JR_CHANNEL_ID,
                                        lengthSeconds = 448,
                                        ownerChannelName = "Disney Jr.",
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(bluey, OnlineEpisodeRequest(1, 1))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.RESOLVED)
            assertThat(result.resolved!!.source).isEqualTo(EpisodePlaybackSourceKind.OFFICIAL_FALLBACK)
            assertThat(result.resolved.videoId).isEqualTo("P1nydF443xM")
            assertThat(result.resolved.watchUrl).isEqualTo("https://www.youtube.com/watch?v=P1nydF443xM")
            assertThat(result.resolved.channelId).isEqualTo(DISNEY_JR_CHANNEL_ID)
            assertThat(result.resolved.channelName).isEqualTo("Disney Jr.")
            assertThat(result.resolved.durationSeconds).isEqualTo(448)
            assertThat(result.resolved.usAvailable).isTrue()
            assertThat(result.queries).containsExactly("Bluey season 1 episode 1")
            assertThat(result.rejections.map { it.reason })
                .containsExactly(OfficialEpisodeRejectionReason.COMPILATION, OfficialEpisodeRejectionReason.CHANNEL_NOT_OFFICIAL)
                .inOrder()
            assertThat(result.rejections.first().videoId).isEqualTo("EJkn-r-rJJY")
            assertThat(http.requests).hasSize(2)
        }

    @Test
    fun `selects the exact requested episode and never the neighbor`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer(
                                        "d5o5qSiC87A",
                                        "Strangers In The Night | ALF | Original Broadcast FULL Episode: S1 Ep2",
                                        "ALF",
                                        "24:50",
                                    ),
                                    searchVideoRenderer("R7E0E7g9zSI", "\u201cA.L.F.\u201d | ALF | FULL Episode: S1 Ep1", "ALF", "20:59"),
                                    searchVideoRenderer(
                                        "11YZp2MZ6ig",
                                        "Pilot | ALF | Original Broadcast FULL Episode: S1 Ep1",
                                        "ALF",
                                        "24:19",
                                    ),
                                    searchVideoRenderer(
                                        "mislabeled1",
                                        "Strangers in the Night | ALF | FULL Episode: S1 Ep3",
                                        "ALF",
                                        "21:40",
                                    ),
                                ),
                            )
                        }

                        url == "https://www.youtube.com/watch?v=d5o5qSiC87A" -> {
                            OnlineHttpResponse(
                                200,
                                watchPage(
                                    watchPlayerResponse(
                                        videoId = "d5o5qSiC87A",
                                        title = "Strangers In The Night | ALF | Original Broadcast FULL Episode: S1 Ep2",
                                        author = "ALF",
                                        channelId = ALF_CHANNEL_ID,
                                        lengthSeconds = 1490,
                                        uploadDate = "2025-06-10",
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(alf, OnlineEpisodeRequest(1, 2))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.RESOLVED)
            assertThat(result.resolved!!.videoId).isEqualTo("d5o5qSiC87A")
            assertThat(result.rejections.map { it.videoId }).containsExactly("mislabeled1")
            assertThat(result.rejections.first().reason).isEqualTo(OfficialEpisodeRejectionReason.CONFLICTING_EPISODE_MARKER)
            assertThat(http.requests.filter { it.contains("/watch?v=") }).containsExactly("https://www.youtube.com/watch?v=d5o5qSiC87A")
        }

    @Test
    fun `a same-named video numbered as a different episode is rejected at the watch page too`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer("watchtrap1", "Strangers in the Night | ALF | FULL Episode", "ALF", "21:48"),
                                ),
                            )
                        }

                        url == "https://www.youtube.com/watch?v=watchtrap1" -> {
                            OnlineHttpResponse(
                                200,
                                watchPage(
                                    watchPlayerResponse(
                                        videoId = "watchtrap1",
                                        title = "Strangers in the Night | ALF | FULL Episode: S1 Ep1",
                                        author = "ALF",
                                        channelId = ALF_CHANNEL_ID,
                                        lengthSeconds = 1308,
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(alf, OnlineEpisodeRequest(1, 2))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.PROVIDER_REJECTED)
            assertThat(result.resolved).isNull()
            assertThat(result.rejections.first().reason).isEqualTo(OfficialEpisodeRejectionReason.CONFLICTING_EPISODE_MARKER)
            assertThat(result.detail).contains("near-miss")
        }

    @Test
    fun `previews and clips never resolve and are reported as rejections`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer(
                                        "CCRZRju5xJE",
                                        "Haha, You Clowns | EARLY PREVIEW: Viral | adult swim",
                                        "Adult Swim",
                                        "0:47",
                                    ),
                                    searchVideoRenderer(
                                        "lmTYfAYuDZk",
                                        "Dad's Viral Weatherman Moment | Haha, You Clowns | adult swim",
                                        "Adult Swim",
                                        "2:30",
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(clowns, OnlineEpisodeRequest(1, 2))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.PROVIDER_REJECTED)
            assertThat(result.resolved).isNull()
            assertThat(result.rejections.first().reason).isEqualTo(OfficialEpisodeRejectionReason.PREVIEW_OR_CLIP)
            assertThat(result.queries).hasSize(3)
            assertThat(http.requests.filter { it.contains("/results?") }).hasSize(3)
            assertThat(http.requests.filter { it.contains("/watch?v=") }).isEmpty()
        }

    @Test
    fun `numbered short-form episodes resolve by series ordinal`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer(
                                        "wK24a9vQ7Q0",
                                        "HAHA YOU CLOWNS 01: Movie Night | adult swim smalls",
                                        "Adult Swim",
                                        "2:17",
                                    ),
                                    searchVideoRenderer(
                                        "n4sbe74vk9E",
                                        "HAHA YOU CLOWNS 02: Pool Party | adult swim smalls",
                                        "Adult Swim",
                                        "2:29",
                                    ),
                                ),
                            )
                        }

                        url == "https://www.youtube.com/watch?v=wK24a9vQ7Q0" -> {
                            OnlineHttpResponse(
                                200,
                                watchPage(
                                    watchPlayerResponse(
                                        videoId = "wK24a9vQ7Q0",
                                        title = "HAHA YOU CLOWNS 01: Movie Night | adult swim smalls",
                                        author = "Adult Swim",
                                        channelId = ADULT_SWIM_CHANNEL_ID,
                                        lengthSeconds = 137,
                                        ownerChannelName = "Adult Swim",
                                        uploadDate = "2025-10-20",
                                        availableCountries = emptyList(),
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(clowns, OnlineEpisodeRequest(1, 1))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.RESOLVED)
            assertThat(result.resolved!!.videoId).isEqualTo("wK24a9vQ7Q0")
            assertThat(result.resolved.durationSeconds).isEqualTo(137)
            assertThat(result.resolved.usAvailable).isNull()
            assertThat(result.queries).containsExactly("Haha You Clowns season 1 episode 1").inOrder()
        }

    @Test
    fun `a full-episode upload without a marker resolves by name`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer(
                                        "PKYTAuAaoqU",
                                        "FULL EPISODE: Burrito | We Bare Bears | Cartoon Network",
                                        "Cartoon Network",
                                        "11:35",
                                    ),
                                    searchVideoRenderer(
                                        "wfGV0ealIvo",
                                        "Our Stuff - We Bare Bears | Cartoon Network | Cartoons for Kids",
                                        "We Bare Bears",
                                        "4:01",
                                    ),
                                ),
                            )
                        }

                        url == "https://www.youtube.com/watch?v=PKYTAuAaoqU" -> {
                            OnlineHttpResponse(
                                200,
                                watchPage(
                                    watchPlayerResponse(
                                        videoId = "PKYTAuAaoqU",
                                        title = "FULL EPISODE: Burrito | We Bare Bears | Cartoon Network",
                                        author = "Cartoon Network",
                                        channelId = CARTOON_NETWORK_CHANNEL_ID,
                                        lengthSeconds = 695,
                                        ownerChannelName = "Cartoon Network",
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(bears, OnlineEpisodeRequest(1, 7))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.RESOLVED)
            assertThat(result.resolved!!.videoId).isEqualTo("PKYTAuAaoqU")
            assertThat(result.resolved.channelId).isEqualTo(CARTOON_NETWORK_CHANNEL_ID)
            assertThat(http.requests).hasSize(2)
        }

    @Test
    fun `fan uploads are rejected by the official channel gate`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer("bfrbLH8fiFU", "The Power FULL EPISODE | REGULAR SHOW", "Ace From Space", "11:06"),
                                    searchVideoRenderer(
                                        "RPivdpV39xg",
                                        "The Power | Regular Show | Season 1 | Cartoon Network",
                                        "Regular Show",
                                        "3:58",
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(regularShow, OnlineEpisodeRequest(1, 1))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.PROVIDER_REJECTED)
            val reasons = result.rejections.map { it.reason }
            assertThat(reasons).contains(OfficialEpisodeRejectionReason.CHANNEL_NOT_OFFICIAL)
            assertThat(reasons).contains(OfficialEpisodeRejectionReason.IDENTITY_UNCONFIRMED)
            assertThat(result.detail).contains("rejected")
        }

    @Test
    fun `an unplayable watch page is rejected and the episode stays unresolved`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer(
                                        "blocked01",
                                        "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                        "Disney Jr. ",
                                        "7:28",
                                    ),
                                ),
                            )
                        }

                        url == "https://www.youtube.com/watch?v=blocked01" -> {
                            OnlineHttpResponse(
                                200,
                                watchPage(
                                    watchPlayerResponse(
                                        videoId = "blocked01",
                                        title = "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                        author = "Disney Jr.",
                                        channelId = DISNEY_JR_CHANNEL_ID,
                                        lengthSeconds = 448,
                                        playability = "UNPLAYABLE",
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(bluey, OnlineEpisodeRequest(1, 1))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.PROVIDER_REJECTED)
            assertThat(result.rejections.first().reason).isEqualTo(OfficialEpisodeRejectionReason.UNPLAYABLE)
        }

    @Test
    fun `series without a directory entry are unsupported and never searched`() =
        runTest {
            val http = RecordingHttpClient { url -> error("unexpected $url") }
            val stranger = catalogSeries("tt9999999", "Stranger Things", 9999999, 1 to "Chapter One")
            val result = OfficialEpisodeResolver(http).resolve(stranger, OnlineEpisodeRequest(1, 1))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.UNSUPPORTED_SERIES)
            assertThat(http.requests).isEmpty()
        }

    @Test
    fun `transport failures report an error instead of a verdict`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    if (url.startsWith("https://www.youtube.com/results?")) throw IOException("timeout")
                    error("unexpected $url")
                }
            val result = OfficialEpisodeResolver(http).resolve(bluey, OnlineEpisodeRequest(1, 1))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.ERROR)
            assertThat(result.failures).hasSize(3)
        }

    @Test
    fun `a source that holds no candidate for the episode reports it missing`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(
                                200,
                                searchPage(
                                    searchVideoRenderer(
                                        "ZBJyNU_YlpY",
                                        "Desmond's House | SMILING FRIENDS | adult swim",
                                        "Adult Swim",
                                        "2:21",
                                    ),
                                    searchVideoRenderer(
                                        "6kS_yUX0zmc",
                                        "Charlie Bailing On Work | Smiling Friends | adult swim",
                                        "Adult Swim",
                                        "19:39",
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val smilingFriends = catalogSeries("tt12074628", "Smiling Friends", 126506, 1 to "Desmond's Big Day Out")
            val result = OfficialEpisodeResolver(http).resolve(smilingFriends, OnlineEpisodeRequest(1, 1))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.MISSING_EPISODE)
            assertThat(result.rejections).isEmpty()
            assertThat(result.detail).contains("No official candidate")
            assertThat(result.queries).hasSize(3)
        }

    @Test
    fun `watch checks are bounded and repeated candidates are not refetched`() =
        runTest {
            val searchBody =
                searchPage(
                    searchVideoRenderer("ranked01", "Hospital | S1 E2 | Full Episode | Bluey | Disney Jr.", "Disney Jr. ", "7:10"),
                    searchVideoRenderer("ranked02", "Hospital | S1 E2 | Full Episode | Bluey", "Disney Jr. ", "7:11"),
                    searchVideoRenderer("ranked03", "Hospital | S1 E2 | Full Episode | Bluey | Disney", "Disney Jr. ", "7:12"),
                    searchVideoRenderer("ranked04", "Hospital | S1 E2 | Full Episode | Bluey | Disney Jr", "Disney Jr. ", "7:13"),
                    searchVideoRenderer("ranked05", "Hospital | S1 E2 | Full Episode | Bluey | Disney J", "Disney Jr. ", "7:14"),
                )
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.startsWith("https://www.youtube.com/results?") -> {
                            OnlineHttpResponse(200, searchBody)
                        }

                        url.contains("/watch?v=ranked") -> {
                            OnlineHttpResponse(
                                200,
                                watchPage(
                                    watchPlayerResponse(
                                        videoId = url.substringAfter("v="),
                                        title = "Hospital | S1 E2 | Full Episode | Bluey | Disney Jr.",
                                        author = "Disney Jr.",
                                        channelId = DISNEY_JR_CHANNEL_ID,
                                        lengthSeconds = 430,
                                    ),
                                ),
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val result = OfficialEpisodeResolver(http).resolve(bluey, OnlineEpisodeRequest(1, 2))

            assertThat(result.status).isEqualTo(OfficialEpisodeStatus.RESOLVED)
            assertThat(result.resolved!!.videoId).isEqualTo("ranked01")
            assertThat(http.requests.filter { it.contains("/watch?v=") }).hasSize(1)
        }
}
