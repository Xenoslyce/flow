/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.musictitles

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

private val Context.forkMusicTitlesDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_music_titles",
    scope = StoreScope.DEVICE,
)

/**
 * Fork-only opt-in for seeding the music brain from song-title topics. Device scoped like the other fork
 * switches: never backed up, transferred, exported or synced. Off by default, and consumers must check it
 * before touching the overlay so the stock engine keeps its existing behaviour.
 */
@Singleton
class ForkMusicTitleSeeding
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) {
        private val store = context.applicationContext.forkMusicTitlesDataStore

        val enabled: StateFlow<Boolean> =
            store.data
                .map { it[KEY_ENABLED] == true }
                .stateIn(scope, SharingStarted.Eagerly, false)

        suspend fun isEnabled(): Boolean = store.data.first()[KEY_ENABLED] == true

        suspend fun setEnabled(value: Boolean) {
            store.edit { prefs ->
                if (value) {
                    prefs[KEY_ENABLED] = true
                } else {
                    prefs.remove(KEY_ENABLED)
                }
            }
        }

        private companion object {
            val KEY_ENABLED = booleanPreferencesKey("enabled")
        }
    }
