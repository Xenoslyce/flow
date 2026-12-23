/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.annotation.StringRes
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.browse.VideoEntryFormat

@StringRes
internal fun VideoEntryFormat.liveRecipeLabelRes(): Int? =
    when (this) {
        VideoEntryFormat.STANDARD -> null
        VideoEntryFormat.OFFICIAL_FULL_EPISODE -> R.string.video_format_official_full_episode
        VideoEntryFormat.OFFICIAL_FILM -> R.string.video_format_official_film
        VideoEntryFormat.OFFICIAL_REPLAY -> R.string.video_format_official_replay
        VideoEntryFormat.OFFICIAL_LIVE -> R.string.video_format_official_live
        VideoEntryFormat.ORIGINAL_VOD -> R.string.video_format_original_vod
        VideoEntryFormat.ORIGINAL_REPLAY -> R.string.video_format_original_replay
        VideoEntryFormat.ORIGINAL_LIVE -> R.string.video_format_original_live
        VideoEntryFormat.SHORT_FILM -> R.string.video_format_short_film
        VideoEntryFormat.SHORT_CLIP -> R.string.video_format_short_clip
        VideoEntryFormat.METADATA_ONLY -> R.string.video_format_metadata_only
    }
