/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeResolver
import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeAdapter
import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeRouteResolver
import io.github.aedev.flow.data.video.browse.CombinedVideoCatalogProvider
import io.github.aedev.flow.data.video.browse.EpisodePlaybackFacade
import io.github.aedev.flow.data.video.browse.EpisodeRouteFetcher
import io.github.aedev.flow.data.video.browse.EpisodeRouteResolver
import io.github.aedev.flow.data.video.browse.OkHttpEpisodeRouteFetcher
import io.github.aedev.flow.data.video.browse.OkHttpOnlineHttpClient
import io.github.aedev.flow.data.video.browse.OkHttpRecipePageFetcher
import io.github.aedev.flow.data.video.browse.OkHttpReelixRouteFetcher
import io.github.aedev.flow.data.video.browse.OnlineMediaSearch
import io.github.aedev.flow.data.video.browse.ProviderNativeAdapterRegistry
import io.github.aedev.flow.data.video.browse.RecipePageClientProvider
import io.github.aedev.flow.data.video.browse.RecipePageFetcher
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.defaultRecipePageClientProvider
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class VideoBrowseModule {
    @Binds
    @Singleton
    abstract fun bindVideoCatalogProvider(implementation: CombinedVideoCatalogProvider): VideoCatalogProvider

    @Binds
    @Singleton
    abstract fun bindRecipePageFetcher(implementation: OkHttpRecipePageFetcher): RecipePageFetcher

    @Binds
    @Singleton
    abstract fun bindVideoRecipeResolver(implementation: AnantPlayRecipeResolver): VideoRecipeResolver

    companion object {
        @Provides
        @Singleton
        fun provideRecipePageClientProvider(): RecipePageClientProvider = defaultRecipePageClientProvider()

        @Provides
        @Singleton
        fun provideOnlineMediaSearch(
            @MetadataClient client: OkHttpClient,
        ): OnlineMediaSearch = OnlineMediaSearch.fromOkHttp(client)

        @Provides
        @Singleton
        fun provideEpisodeRouteFetcher(fetcher: OkHttpEpisodeRouteFetcher): EpisodeRouteFetcher = fetcher

        @Provides
        @Singleton
        fun provideEpisodePlaybackFacade(
            @MetadataClient client: OkHttpClient,
            routeFetcher: OkHttpEpisodeRouteFetcher,
            reelixRouteFetcher: OkHttpReelixRouteFetcher,
        ): EpisodePlaybackFacade =
            EpisodePlaybackFacade(
                http = OkHttpOnlineHttpClient(client),
                nativeAdapters = ProviderNativeAdapterRegistry.default(routeFetcher, reelixRouteFetcher),
            )

        @Provides
        @Singleton
        fun provideEpisodeRouteResolver(routeFetcher: EpisodeRouteFetcher): EpisodeRouteResolver =
            ArrowTvEpisodeRouteResolver(ArrowTvEpisodeAdapter(routeFetcher))
    }
}
