/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/**
 * The contract one provider-native episode adapter implements. An adapter owns the whole
 * native route for its provider: it fetches the provider's public pages through an
 * [EpisodeRouteFetcher], verifies the exact episode identity, validates actual media bytes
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
 * implementation gap.
 *
 * The b40c00b8 episode route is ArrowTV's own player family, so it is registered under the
 * `arrowtv` provider id and every resolution it produces is attributed to ArrowTV. 7Movies
 * (2beac6d9) deliberately has no entry: its own playback-token route is gated on browser
 * session state this app does not hold, and a resolution through ArrowTV's route must never
 * be mislabeled as a 7Movies one.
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

        /**
         * The default registry: the ArrowTV episode route adapter is registered, and the Reelix
         * episode route adapter is added only when its caller explicitly supplies a transport
         * for offline/verification use. Reelix has no supported playable media route and is not
         * part of automatic episode selection.
         */
        fun default(
            fetcher: EpisodeRouteFetcher,
            reelixFetcher: EpisodeRouteFetcher? = null,
        ): ProviderNativeAdapterRegistry =
            if (reelixFetcher == null) {
                forEpisodeSelection(fetcher)
            } else {
                ProviderNativeAdapterRegistry(
                    adapters =
                        mapOf(
                            PROVIDER_ARROWTV to ArrowTvEpisodeAdapter(fetcher),
                            PROVIDER_REELIX to ReelixEpisodeAdapter(reelixFetcher),
                        ),
                    names =
                        mapOf(
                            PROVIDER_ARROWTV to "ArrowTvEpisodeAdapter",
                            PROVIDER_REELIX to "ReelixEpisodeAdapter",
                        ),
                )
            }

        /**
         * The automatic episode-selection registry: only providers with a supported playable
         * route are contacted on Play, so a Reelix match can neither fetch its watch page nor
         * delay ArrowTV resolution or the official fallback.
         */
        fun forEpisodeSelection(fetcher: EpisodeRouteFetcher): ProviderNativeAdapterRegistry =
            ProviderNativeAdapterRegistry(
                adapters = mapOf(PROVIDER_ARROWTV to ArrowTvEpisodeAdapter(fetcher)),
                names = mapOf(PROVIDER_ARROWTV to "ArrowTvEpisodeAdapter"),
            )

        const val PROVIDER_ARROWTV = "arrowtv"
        const val PROVIDER_REELIX = "reelix"
    }
}
