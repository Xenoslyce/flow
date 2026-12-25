/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * Watch-page fixtures mirroring the server-rendered Reelix markup captured on the wire:
 * the exact S1E2 page (2026-12-25) and the observed season-one fallback page for a wrong
 * season and episode (2026-12-19). Attribute shapes, embed option hosts, URL forms and
 * entity encoding follow the captures; ids and titles carry the captured fixture values.
 */
internal object ReelixWatchPageFixtures {
    private val cardNoise =
        """
        <div class="card" data-type="tv" data-id="17463" data-title="Futurama" data-slug="futurama-2Kb2iz8yMlr" data-year="1999" data-rating="7.6" data-sizes="(max-width: 767px) 136px, 172px"></div>
        <div class="card" data-type="tv" data-id="615" data-title="That&#39;s So Raven" data-year="2003" data-sizes="(max-width: 767px) 136px, 172px"></div>
        """.trimIndent()

    /** The exact ALF S1E2 watch page (captured 2026-12-25, trimmed to its structural nodes). */
    fun alfExactS1e2(): String =
        """
        <html><head><title>ALF</title></head><body>
        <div class="watch" data-type="tv" data-id="4658" data-title="ALF" data-season="1" data-episode="2" data-episode-title="Strangers in the Night">
          <div class="servers">
            <button data-embed-id="vidbolt" data-embed-url="https://vidbolt.xyz/embed/tv/4658/1/2"></button>
            <button data-embed-id="vsembed" data-embed-url="https://vsembed.su/embed/tv/4658/1/2"></button>
            <button data-embed-id="vidy" data-embed-url="https://www.vidy.st/tv/4658/1/2"></button>
            <button data-embed-id="vidrock" data-embed-url="https://vidrock.net/tv/4658/1/2"></button>
            <button data-embed-id="vidlink" data-embed-url="https://vidlink.pro/tv/4658/1/2"></button>
            <button data-embed-id="superembed" data-embed-url="https://multiembed.mov/?video_id=4658&amp;tmdb=1&amp;s=1&amp;e=2"></button>
          </div>
        </div>
        $cardNoise
        </body></html>
        """.trimIndent()

    /** The season-one fallback page a wrong S99E99 request receives (captured 2026-12-19). */
    fun silentFallbackS1e1(): String =
        """
        <html><head><title>ALF</title></head><body>
        <div class="watch" data-type="tv" data-id="4658" data-title="ALF" data-season="1" data-episode="1" data-episode-title="A.L.F.">
          <div class="servers">
            <button data-embed-id="vsembed" data-embed-url="https://vsembed.su/embed/tv/4658/1/1"></button>
            <button data-embed-id="vidy" data-embed-url="https://www.vidy.st/tv/4658/1/1"></button>
            <button data-embed-id="vidbolt" data-embed-url="https://vidbolt.xyz/embed/tv/4658/1/1"></button>
            <button data-embed-id="vidrock" data-embed-url="https://vidrock.net/tv/4658/1/1"></button>
            <button data-embed-id="vidlink" data-embed-url="https://vidlink.pro/tv/4658/1/1"></button>
            <button data-embed-id="superembed" data-embed-url="https://multiembed.mov/?video_id=4658&amp;tmdb=1&amp;s=1&amp;e=1"></button>
          </div>
        </div>
        $cardNoise
        </body></html>
        """.trimIndent()

    /** Watch node for the exact episode whose embed options all still address S1E1. */
    fun exactNodeWithStaleEmbeds(): String =
        """
        <html><head><title>ALF</title></head><body>
        <div class="watch" data-type="tv" data-id="4658" data-title="ALF" data-season="1" data-episode="2" data-episode-title="Strangers in the Night">
          <div class="servers">
            <button data-embed-id="vidrock" data-embed-url="https://vidrock.net/tv/4658/1/1"></button>
            <button data-embed-id="vidlink" data-embed-url="https://vidlink.pro/tv/4658/1/1"></button>
          </div>
        </div>
        </body></html>
        """.trimIndent()

    /** A watch node with a different TMDB id than the request. */
    fun wrongTitle(): String =
        """
        <html><body>
        <div class="watch" data-type="tv" data-id="67242" data-title="Danger Force" data-season="1" data-episode="2" data-episode-title="Strangers in the Night"></div>
        <div class="servers"><button data-embed-id="vidrock" data-embed-url="https://vidrock.net/tv/67242/1/2"></button></div>
        </body></html>
        """.trimIndent()

    /** A watch node whose episode title names a different episode with its own marker. */
    fun conflictingMarkerTitle(): String =
        """
        <html><body>
        <div class="watch" data-type="tv" data-id="4658" data-title="ALF" data-season="1" data-episode="2" data-episode-title="S01E03 - Looking for Lucky"></div>
        <div class="servers"><button data-embed-id="vidrock" data-embed-url="https://vidrock.net/tv/4658/1/2"></button></div>
        </body></html>
        """.trimIndent()

    /** A watch node whose episode title is neither the catalog name nor the marker. */
    fun unrelatedTitle(): String =
        """
        <html><body>
        <div class="watch" data-type="tv" data-id="4658" data-title="ALF" data-season="1" data-episode="2" data-episode-title="Something Else"></div>
        <div class="servers"><button data-embed-id="vidrock" data-embed-url="https://vidrock.net/tv/4658/1/2"></button></div>
        </body></html>
        """.trimIndent()

    /** A page with no watch node at all (markup change or non-watch route answer). */
    fun noWatchNode(): String =
        """
        <html><body><div class="grid">$cardNoise</div></body></html>
        """.trimIndent()

    /** A movie-shaped watch node: the route answered, but not with an episode page. */
    fun moviePage(): String =
        """
        <html><body>
        <div class="watch" data-type="movie" data-id="4658" data-title="ALF" data-episode-title="Strangers in the Night"></div>
        <div class="servers"><button data-embed-id="vidrock" data-embed-url="https://vidrock.net/movie/4658"></button></div>
        </body></html>
        """.trimIndent()
}
