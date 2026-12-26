/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import javax.inject.Inject
import javax.inject.Singleton

/** The Reelix episode route transport (host-side evaluation record d4c2f0a9). */
@Singleton
class OkHttpReelixRouteFetcher
    @Inject
    constructor() :
    EpisodeRouteFetcher by PolicyBoundEpisodeRouteFetcher(EpisodeRoutePolicy.Reelix)
