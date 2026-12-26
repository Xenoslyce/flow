/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * The contract one provider-native episode adapter implements. An adapter owns the whole
 * native route for its provider: it fetches the provider's public pages, verifies the exact
 * episode identity, validates actual media bytes
 * before claiming anything playable, and reports one of the four outcomes.
 */
fun interface ProviderNativeEpisodeAdapter {
    suspend fun resolveEpisodePlayback(
        title: OnlineTitle,
        episode: OnlineEpisodeRequest,
    ): ProviderNativeResolution
}

/**
 * The implemented native episode adapters, keyed by the provider ids of Flow's online
 * provider directory. An id with no entry has no implemented adapter and is reported as an
 * implementation gap. The app ships with no adapters.
 */
class ProviderNativeAdapterRegistry(
    private val adapters: Map<String, ProviderNativeEpisodeAdapter>,
    private val names: Map<String, String>,
) {
    fun adapterFor(providerId: String): ProviderNativeEpisodeAdapter? = adapters[providerId]

    fun adapterNameFor(providerId: String): String? = names[providerId]

    /** The provider ids that have an implemented adapter. */
    val adaptedProviderIds: Set<String> = adapters.keys

    companion object {
        val Empty: ProviderNativeAdapterRegistry = ProviderNativeAdapterRegistry(emptyMap(), emptyMap())
    }
}
