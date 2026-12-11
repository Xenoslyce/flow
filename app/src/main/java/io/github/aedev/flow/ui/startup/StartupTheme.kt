package io.github.aedev.flow.ui.startup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.AppFontPreferences
import io.github.aedev.flow.data.local.LocalDataManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Flow Ultra): the stored theme, read from the moment the application is injected rather than
 * when the main activity is made. A cold start's splash holds until the theme is known, and run 138
 * measured that wait at 539 ms after the activity was made (docs/ultra/benchmarks.md). One reading
 * for the process, null until the first one lands, following every later change as the activity's
 * own collector did. A profile switch restarts the process, so it never outlives its profile.
 */
@Singleton
class StartupTheme
    @Inject
    constructor(
        @ApplicationContext context: Context,
        fonts: AppFontPreferences,
    ) {
        val settings: StateFlow<ThemeSettings?> =
            LocalDataManager(context)
                .themeSettings(fonts)
                .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, null)
    }
