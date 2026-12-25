/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * Host-side evaluation records for the earlier desktop episode recipes, captured on
 * 2026-12-19 with bounded public requests. These record what each route family looks like on
 * the wire, for reuse review; they state technical facts only.
 */
internal object ProviderRouteEvaluationRecords {
    /**
     * b40c00b8, ArrowTV: the episode-addressed TV JSON route behind ArrowTV's watch pages
     * answers per-episode metadata and an fMP4 HLS master behind its documented public embed
     * referer contract. Segment bytes validate as fMP4 boxes while the response content type
     * masquerades as an image, which is why the implemented adapter validates bytes and never
     * content types. Episode-exact media was byte-verified for five of the seven priority
     * shows' S1E1 and three Bluey season-one episodes; missing episodes answer 404 with no
     * silent fallback. Wired as ArrowTvEpisodeAdapter for the `arrowtv` provider id.
     */
    const val ARROW_TV_RECIPE_ID = "b40c00b8"

    /**
     * 2beac6d9, 7Movies: the documented rows/resolve direct-file route no longer exists on
     * current episode pages. The page now grants a playback token that native POSTs cannot
     * obtain (403 for every tested request, including valid episodes) and hands playback to
     * the same player family as b40c00b8 inside a cross-origin frame. The token endpoint's
     * browser session gate is a technical constraint: no adapter can be implemented from that
     * page route without it, so 7Movies stays an implementation gap and is never credited
     * with an ArrowTV-route resolution.
     */
    const val SEVEN_MOVIES_RECIPE_ID = "2beac6d9"

    /**
     * Reelix (reelix.ac, host-side evaluation record d4c2f0a9): the provider server-renders its
     * exact-episode watch pages, and the watch node's own data attributes carry machine-checkable
     * identity (data-type, data-id, data-season, data-episode, data-episode-title) plus the
     * data-embed-url/data-embed-id server options addressed to that exact episode. Verified for
     * ALF S1E2 on 2026-12-25 (HTTP 200, title "Strangers in the Night"). A wrong season and
     * episode answers the season-one fallback page instead (2026-12-19), which the data
     * attributes expose, so the silent substitution is detectable rather than confirmable.
     * Every embed server (vidrock, vidlink, multiembed probed 2026-12-25; vidbolt, vsembed,
     * vidy probed 2026-12-25 as new hosts) is client-rendered: no static media URL exists in
     * any plain-HTTP body, so the route ships as an exact-identity gate with no playback claim
     * until a verified direct media route exists. Wired as ReelixEpisodeAdapter for the
     * `reelix` provider id.
     */
    const val REELIX_ROUTE_ID = "d4c2f0a9"

    const val EVALUATION_DATE = "2026-12-19"
}
