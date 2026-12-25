/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * One official channel that may publish a series' episodes. Entries are verified per series
 * before they are added: a channel is listed only after its uploads were observed to carry
 * the rights holder's branding on the series' own episodes. Channel ids are the strong form
 * of the gate; a name-only entry is accepted only where the channel identity was verified
 * from its own uploads and no channel id was recorded yet.
 */
data class OfficialChannel(
    val name: String,
    val channelId: String? = null,
) {
    init {
        require(name.isNotBlank()) { "official channel needs a name" }
    }
}

/**
 * Curated registry of catalog series and the official channels that may publish their
 * episodes. This is declarative rights-holder configuration, never playback data: it names
 * channels only, never videos, links or expiring URLs, and every resolution still verifies
 * episode identity, channel and playability live.
 */
class OfficialEpisodeDirectory(
    val channelsByImdbId: Map<String, List<OfficialChannel>>,
) {
    fun channelsFor(imdbId: String): List<OfficialChannel> = channelsByImdbId[imdbId].orEmpty()

    fun hasSupport(imdbId: String): Boolean = channelsByImdbId.containsKey(imdbId)

    fun channelNamesFor(imdbId: String): List<String> = channelsFor(imdbId).map { it.name }

    companion object {
        /**
         * Verified 2026-12-19 against public uploads and playability metadata.
         *
         * - ALF tt0090390: the series' own channel publishes original-broadcast full episodes,
         *   and the licensed home-video distributor channel publishes the same season.
         * - Bluey tt7678620: the official broadcaster preschool channel publishes single full
         *   episodes, and the series' official channel publishes compilations only.
         * - We Bare Bears tt4839610 and Regular Show tt1710308: the network channels publish
         *   selected single full episodes plus clips and marathons; regional network channels
         *   are Turner-owned as well.
         * - Smiling Friends tt12074628 and Haha You Clowns tt38066553: the network channel
         *   publishes the series; Smiling Friends full episodes are not on the channel, and
         *   the smalls series is published there natively.
         * - Wonder Showzen tt0450357: the plausible rights-holder channels are listed so the
         *   resolver searches and reports honestly; no official uploads were observed.
         */
        val Default: OfficialEpisodeDirectory =
            OfficialEpisodeDirectory(
                mapOf(
                    "tt0090390" to
                        listOf(
                            OfficialChannel("ALF", "UC8yb7b0EzaZnQMJq3xb5Fqg"),
                            OfficialChannel("Shout! Studios", "UCpHaAKu74UHvcYCi2g_PvBQ"),
                        ),
                    "tt7678620" to
                        listOf(
                            OfficialChannel("Disney Jr.", "UCNcdbMyA59zE-Vk668bKWOg"),
                            OfficialChannel("Bluey - Official Channel"),
                            OfficialChannel("Disney Kids"),
                        ),
                    "tt4839610" to
                        listOf(
                            OfficialChannel("We Bare Bears", "UCphtEImj6-rPM1OlZYCij8Q"),
                            OfficialChannel("Cartoon Network", "UCMsgXPD3wzzt8RxHJmXH7hQ"),
                            OfficialChannel("Cartoon Network Africa"),
                            OfficialChannel("Cartoon Network Australia"),
                            OfficialChannel("Cartoon Network Asia"),
                            OfficialChannel("Cartoon Network UK"),
                            OfficialChannel("Cartoon Network New Zealand"),
                        ),
                    "tt1710308" to
                        listOf(
                            OfficialChannel("Regular Show"),
                            OfficialChannel("Cartoon Network", "UCMsgXPD3wzzt8RxHJmXH7hQ"),
                            OfficialChannel("Cartoon Network Africa"),
                            OfficialChannel("Cartoon Network Australia"),
                            OfficialChannel("Cartoon Network Asia"),
                            OfficialChannel("Cartoon Network UK"),
                            OfficialChannel("Cartoon Network New Zealand"),
                        ),
                    "tt12074628" to
                        listOf(
                            OfficialChannel("Adult Swim", "UCgPClNr5VSYC3syrDUIlzLw"),
                            OfficialChannel("Adult Swim Europe"),
                        ),
                    "tt38066553" to
                        listOf(
                            OfficialChannel("Adult Swim", "UCgPClNr5VSYC3syrDUIlzLw"),
                        ),
                    "tt0450357" to
                        listOf(
                            OfficialChannel("MTV2"),
                            OfficialChannel("MTV"),
                        ),
                ),
            )
    }
}
