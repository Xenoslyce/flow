/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.MimeTypes

/** The HLS MIME alias provider manifests and routes use on the wire. */
internal const val HLS_WIRE_MIME_TYPE = "application/vnd.apple.mpegurl"

/** Maps wire MIME aliases to the canonical values Media3 expects on a MediaItem. */
internal fun media3PlaybackMimeType(mimeType: String): String =
    when (MimeTypes.normalizeMimeType(mimeType.substringBefore(';').trim())) {
        HLS_WIRE_MIME_TYPE, MimeTypes.APPLICATION_M3U8 -> MimeTypes.APPLICATION_M3U8
        MimeTypes.VIDEO_MP4 -> MimeTypes.VIDEO_MP4
        else -> mimeType
    }
