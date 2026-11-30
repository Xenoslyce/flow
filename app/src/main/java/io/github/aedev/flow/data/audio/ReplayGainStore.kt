package io.github.aedev.flow.data.audio

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.playerPreferencesDataStore
import io.github.aedev.flow.di.ApplicationScope
import io.github.aedev.flow.player.audio.ReplayGain
import io.github.aedev.flow.player.audio.ReplayGainMode
import io.github.aedev.flow.player.audio.ReplayGainSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ReplayGainSettings] kept in player_preferences, so a settings backup carries them. Loaded eagerly:
 * the music service reads [settings] synchronously each time it sets the volume.
 */
@Singleton
class ReplayGainStore internal constructor(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) : this(context.playerPreferencesDataStore, scope)

    val settings: StateFlow<ReplayGainSettings> =
        store.data
            .map(::decode)
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, ReplayGainSettings())

    suspend fun setMode(mode: ReplayGainMode) {
        store.edit { it[MODE] = mode.name }
    }

    suspend fun setPreampDb(db: Float) {
        store.edit { it[PREAMP_DB] = db.coerceIn(ReplayGain.PREAMP_RANGE) }
    }

    suspend fun setUntaggedDb(db: Float) {
        store.edit { it[UNTAGGED_DB] = db.coerceIn(ReplayGain.UNTAGGED_RANGE) }
    }

    private fun decode(prefs: Preferences) =
        ReplayGainSettings(
            mode = ReplayGainMode.fromString(prefs[MODE]),
            preampDb = (prefs[PREAMP_DB] ?: 0f).coerceIn(ReplayGain.PREAMP_RANGE),
            untaggedDb = (prefs[UNTAGGED_DB] ?: 0f).coerceIn(ReplayGain.UNTAGGED_RANGE),
        )

    private companion object {
        val MODE = stringPreferencesKey("replaygain_mode")
        val PREAMP_DB = floatPreferencesKey("replaygain_preamp_db")
        val UNTAGGED_DB = floatPreferencesKey("replaygain_untagged_db")
    }
}
