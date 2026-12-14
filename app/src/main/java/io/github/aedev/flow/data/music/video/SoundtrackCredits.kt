package io.github.aedev.flow.data.music.video

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.soundtrackCreditsDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "soundtrack_credits",
    scope = StoreScope.PROFILE_PRIVATE,
)

/**
 * A reported soundtrack placement for one track (ULTRA-060): credit-level only. A credit
 * without a verified scene time is shown as a credit, never as a jump or a now-playing claim.
 */
@Serializable
data class SoundtrackCredit(
    val trackVideoId: String,
    val filmTitle: String,
    val filmVideoId: String? = null,
    val source: String = "manual",
)

/**
 * Listener-held soundtrack credits (ULTRA-060): profile-private JSON, decode-never-throws
 * like the named-queue store. v1 entries are the listener's own/manual assertions; network
 * sources (MusicBrainz CC0 relationships) join through addCredit when their slice lands —
 * no source here claims scene timing it cannot prove.
 */
@Singleton
class SoundtrackCredits
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val store = context.applicationContext.soundtrackCreditsDataStore

        val all: Flow<List<SoundtrackCredit>> =
            store.data.map { prefs ->
                val raw = prefs[KEY_CREDITS]
                if (raw.isNullOrBlank()) {
                    emptyList()
                } else {
                    runCatching { Json.decodeFromString<List<SoundtrackCredit>>(raw) }.getOrDefault(emptyList())
                }
            }

        suspend fun creditsFor(trackVideoId: String): List<SoundtrackCredit> = all.first().filter { it.trackVideoId == trackVideoId }

        suspend fun addCredit(credit: SoundtrackCredit) {
            store.edit { prefs ->
                val current =
                    runCatching { Json.decodeFromString<List<SoundtrackCredit>>(prefs[KEY_CREDITS].orEmpty()) }
                        .getOrDefault(emptyList())
                prefs[KEY_CREDITS] = Json.encodeToString(current + credit)
            }
        }

        suspend fun removeCreditsFor(trackVideoId: String) {
            store.edit { prefs ->
                val current =
                    runCatching { Json.decodeFromString<List<SoundtrackCredit>>(prefs[KEY_CREDITS].orEmpty()) }
                        .getOrDefault(emptyList())
                prefs[KEY_CREDITS] = Json.encodeToString(current.filterNot { it.trackVideoId == trackVideoId })
            }
        }

        private companion object {
            val KEY_CREDITS = stringPreferencesKey("credits")
        }
    }
