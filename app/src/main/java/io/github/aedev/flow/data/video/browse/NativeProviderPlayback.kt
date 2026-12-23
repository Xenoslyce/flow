/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

enum class NativePlaybackFailure {
    UNKNOWN_PROVIDER,
    UNSUPPORTED_INPUT,
    INVALID_ID,
    NOT_FOUND,
    RIGHTS_REVIEW_REQUIRED,
    LICENSE_NOT_ALLOWED,
    GEO_RESTRICTED,
    EMBED_NOT_ALLOWED,
    AGE_RESTRICTED,
    RIGHTS_WINDOW_CLOSED,
    NOT_PUBLIC,
    REFUSED,
    NETWORK,
    INVALID_RESPONSE,
}

/**
 * Result of resolving one tapped catalog item. [Ready.mediaUrl] is freshly derived from the
 * provider page/API and may be an expiring URL; callers must use it immediately and never persist
 * it in a catalog or the repository.
 */
sealed interface NativePlaybackResolution {
    data class Ready(
        val provider: NativeVideoProvider,
        val input: VideoRecipeInput,
        val mediaUrl: String,
        val format: NativeVideoFormat,
        val isLive: Boolean,
        val ephemeralUrl: Boolean = false,
    ) : NativePlaybackResolution

    data class Failed(
        val reason: NativePlaybackFailure,
    ) : NativePlaybackResolution
}
