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
import io.github.aedev.flow.data.video.browse.CombinedVideoCatalogProvider
import io.github.aedev.flow.data.video.browse.OkHttpRecipePageFetcher
import io.github.aedev.flow.data.video.browse.RecipePageClientProvider
import io.github.aedev.flow.data.video.browse.RecipePageFetcher
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.defaultRecipePageClientProvider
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
    }
}
