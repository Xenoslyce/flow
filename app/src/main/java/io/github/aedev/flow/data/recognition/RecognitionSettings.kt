package io.github.aedev.flow.data.recognition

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

private val Context.recognitionDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_recognition",
    scope = StoreScope.DEVICE,
)

/** Fork-only recognition choices. Device scoped: never backed up, synced or written to settings sync. */
@Singleton
class RecognitionSettings
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) {
        private val store = context.applicationContext.recognitionDataStore

        val odesliLinks: StateFlow<Boolean> =
            store.data
                .map { it[KEY_ODESLI_LINKS] != false }
                .stateIn(scope, SharingStarted.Eagerly, true)

        val continuous: StateFlow<Boolean> =
            store.data
                .map { it[KEY_CONTINUOUS] == true }
                .stateIn(scope, SharingStarted.Eagerly, false)

        suspend fun continuousEnabled(): Boolean = store.data.first()[KEY_CONTINUOUS] == true

        suspend fun setContinuousEnabled(enabled: Boolean) {
            store.edit { prefs ->
                if (enabled) {
                    prefs[KEY_CONTINUOUS] = true
                } else {
                    prefs.remove(KEY_CONTINUOUS)
                }
            }
        }

        suspend fun linksEnabled(): Boolean = store.data.first()[KEY_ODESLI_LINKS] != false

        suspend fun setLinksEnabled(enabled: Boolean) {
            store.edit { prefs ->
                if (enabled) {
                    prefs.remove(KEY_ODESLI_LINKS)
                } else {
                    prefs[KEY_ODESLI_LINKS] = false
                }
            }
        }

        private companion object {
            val KEY_ODESLI_LINKS = booleanPreferencesKey("odesli_links")
            val KEY_CONTINUOUS = booleanPreferencesKey("continuous")
        }
    }
