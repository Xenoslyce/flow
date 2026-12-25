package io.github.aedev.flow.ui.screens.recap

/** Keeps ranked titles and artwork behind the hidden label until the viewer chooses to reveal them. */
internal fun rankRowTitle(
    name: String,
    hideSpoilers: Boolean,
    hiddenLabel: String,
    unnamedLabel: String,
): String = if (hideSpoilers) hiddenLabel else name.ifBlank { unnamedLabel }

internal fun rankRowImageUrl(
    imageUrl: String,
    hideSpoilers: Boolean,
): String = if (hideSpoilers) "" else imageUrl

internal fun rankRowDetail(
    detail: String?,
    hideSpoilers: Boolean,
): String? = if (hideSpoilers) null else detail
