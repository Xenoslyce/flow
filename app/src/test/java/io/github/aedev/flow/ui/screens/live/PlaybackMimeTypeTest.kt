/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.MimeTypes
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlaybackMimeTypeTest {
    @Test
    fun `both hls aliases translate to the media3 hls mime`() {
        assertThat(media3PlaybackMimeType(HLS_WIRE_MIME_TYPE)).isEqualTo(MimeTypes.APPLICATION_M3U8)
        assertThat(media3PlaybackMimeType("application/x-mpegURL")).isEqualTo(MimeTypes.APPLICATION_M3U8)
        assertThat(media3PlaybackMimeType("application/x-mpegurl")).isEqualTo(MimeTypes.APPLICATION_M3U8)
        assertThat(media3PlaybackMimeType("application/vnd.apple.mpegurl; charset=utf-8"))
            .isEqualTo(MimeTypes.APPLICATION_M3U8)
        assertThat(media3PlaybackMimeType(MimeTypes.APPLICATION_M3U8)).isEqualTo(MimeTypes.APPLICATION_M3U8)
    }

    @Test
    fun `mp4 keeps its media3 mime and unknown mime passes through`() {
        assertThat(media3PlaybackMimeType("video/mp4")).isEqualTo(MimeTypes.VIDEO_MP4)
        assertThat(media3PlaybackMimeType("video/webm")).isEqualTo("video/webm")
    }
}
