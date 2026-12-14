package io.github.aedev.flow.data.music.video

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.forkCrossMediaDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_cross_media",
    scope = StoreScope.DEVICE,
)

/**
 * Fork-only cross-media direction switches and manual performance overrides (ULTRA-060).
 * Device scoped like the other fork switches: never backed up, transferred, exported or
 * synced. Both directions default off, independently; consumers check before consulting
 * overrides, and declining a direction must never teach either engine.
 */
@Singleton
class ForkCrossMedia
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) {
        private val store = context.applicationContext.forkCrossMediaDataStore

        val musicToVideo: StateFlow<Boolean> =
            store.data
                .map { it[KEY_MUSIC_TO_VIDEO] == true }
                .stateIn(scope, SharingStarted.Eagerly, false)

        val videoToMusic: StateFlow<Boolean> =
            store.data
                .map { it[KEY_VIDEO_TO_MUSIC] == true }
                .stateIn(scope, SharingStarted.Eagerly, false)

        suspend fun isMusicToVideoEnabled(): Boolean = store.data.first()[KEY_MUSIC_TO_VIDEO] == true

        suspend fun isVideoToMusicEnabled(): Boolean = store.data.first()[KEY_VIDEO_TO_MUSIC] == true

        suspend fun setMusicToVideo(value: Boolean) {
            store.edit { prefs ->
                if (value) {
                    prefs[KEY_MUSIC_TO_VIDEO] = true
                } else {
                    prefs.remove(KEY_MUSIC_TO_VIDEO)
                }
            }
        }

        suspend fun setVideoToMusic(value: Boolean) {
            store.edit { prefs ->
                if (value) {
                    prefs[KEY_VIDEO_TO_MUSIC] = true
                } else {
                    prefs.remove(KEY_VIDEO_TO_MUSIC)
                }
            }
        }

        /** The listener-chosen performance video for [songVideoId], if any. */
        suspend fun performanceOverride(songVideoId: String): String? = overrides()[songVideoId]

        suspend fun overrides(): Map<String, String> {
            val raw = store.data.first()[KEY_OVERRIDES] ?: return emptyMap()
            return runCatching { Json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
        }

        suspend fun setPerformanceOverride(
            songVideoId: String,
            performanceVideoId: String,
        ) {
            store.edit { prefs ->
                val current =
                    runCatching {
                        Json.decodeFromString<Map<String, String>>(
                            prefs[KEY_OVERRIDES].orEmpty(),
                        )
                    }.getOrDefault(emptyMap())
                prefs[KEY_OVERRIDES] = Json.encodeToString(current + (songVideoId to performanceVideoId))
            }
        }

        suspend fun clearPerformanceOverrides() {
            store.edit { it.remove(KEY_OVERRIDES) }
        }

        private companion object {
            val KEY_MUSIC_TO_VIDEO = booleanPreferencesKey("music_to_video")
            val KEY_VIDEO_TO_MUSIC = booleanPreferencesKey("video_to_music")
            val KEY_OVERRIDES = stringPreferencesKey("performance_overrides")
        }
    }
