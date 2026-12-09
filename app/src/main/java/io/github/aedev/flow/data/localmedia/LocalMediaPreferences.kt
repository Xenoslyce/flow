package io.github.aedev.flow.data.localmedia

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.localMediaStore by safePreferencesDataStore(name = "local_media", scope = StoreScope.DEVICE)

/** What the local library hides, and how it is laid out. Defaults match what it always hid. */
data class LocalMediaSettings(
    /** Voice notes, recordings and chat app media, found by their folder names. */
    val hideAppAudio: Boolean = true,
    /** Songs shorter than this are hidden; 0 shows every length. */
    val minAudioSeconds: Int = DEFAULT_MIN_AUDIO_SECONDS,
    /** Folders the viewer hid, by MediaStore bucket id. */
    val hiddenFolderIds: Set<String> = emptySet(),
    /** Null follows the window: a list on phones, a grid on wider windows. */
    val videosAsGrid: Boolean? = null,
    /** Fork: artist spellings the viewer accepted on the name conflicts page, by artist identity. */
    val pinnedArtistNames: Map<String, String> = emptyMap(),
    /** Fork: artists the viewer chose to leave as they are, by identity; no longer listed. */
    val reviewedArtists: Set<String> = emptySet(),
) {
    companion object {
        const val DEFAULT_MIN_AUDIO_SECONDS = 60
        val MIN_AUDIO_CHOICES = listOf(0, 10, 30, 60)
    }
}

@Singleton
class LocalMediaPreferences
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private object Keys {
            val HIDE_APP_AUDIO = booleanPreferencesKey("hide_app_audio")
            val MIN_AUDIO_SECONDS = intPreferencesKey("min_audio_seconds")
            val HIDDEN_FOLDERS = stringSetPreferencesKey("hidden_folder_ids")
            val VIDEOS_AS_GRID = booleanPreferencesKey("videos_as_grid")
            val PINNED_ARTIST_NAMES = stringSetPreferencesKey("pinned_artist_names")
            val REVIEWED_ARTISTS = stringSetPreferencesKey("reviewed_artists")
            val REPAIR_BANNER_DISMISSED_AT = intPreferencesKey("repair_banner_dismissed_at")
        }

        val settings: Flow<LocalMediaSettings> =
            context.localMediaStore.data
                .map { prefs ->
                    LocalMediaSettings(
                        hideAppAudio = prefs[Keys.HIDE_APP_AUDIO] ?: true,
                        minAudioSeconds = prefs[Keys.MIN_AUDIO_SECONDS] ?: LocalMediaSettings.DEFAULT_MIN_AUDIO_SECONDS,
                        hiddenFolderIds = prefs[Keys.HIDDEN_FOLDERS].orEmpty(),
                        videosAsGrid = prefs[Keys.VIDEOS_AS_GRID],
                        pinnedArtistNames =
                            prefs[Keys.PINNED_ARTIST_NAMES]
                                .orEmpty()
                                .mapNotNull { entry ->
                                    entry.split(PIN_SEPARATOR, limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
                                }.toMap(),
                        reviewedArtists = prefs[Keys.REVIEWED_ARTISTS].orEmpty(),
                    )
                }.distinctUntilChanged()

        /** How many untagged downloads the repair banner showed when it was dismissed; 0 when never dismissed. */
        val repairBannerDismissedAt: Flow<Int> =
            context.localMediaStore.data
                .map { it[Keys.REPAIR_BANNER_DISMISSED_AT] ?: 0 }
                .distinctUntilChanged()

        suspend fun dismissRepairBanner(count: Int) = context.localMediaStore.edit { it[Keys.REPAIR_BANNER_DISMISSED_AT] = count }

        suspend fun setHideAppAudio(hide: Boolean) = context.localMediaStore.edit { it[Keys.HIDE_APP_AUDIO] = hide }

        suspend fun setMinAudioSeconds(seconds: Int) = context.localMediaStore.edit { it[Keys.MIN_AUDIO_SECONDS] = seconds }

        suspend fun setFolderHidden(
            folderId: String,
            hidden: Boolean,
        ) = context.localMediaStore.edit {
            val current = it[Keys.HIDDEN_FOLDERS].orEmpty()
            it[Keys.HIDDEN_FOLDERS] = if (hidden) current + folderId else current - folderId
        }

        suspend fun setVideosAsGrid(grid: Boolean) = context.localMediaStore.edit { it[Keys.VIDEOS_AS_GRID] = grid }

        /** Every row of the artist [key] shows [name], whatever its own tag spells. */
        suspend fun pinArtistName(
            key: String,
            name: String,
        ) = context.localMediaStore.edit { prefs ->
            val others = prefs[Keys.PINNED_ARTIST_NAMES].orEmpty().filterNot { it.startsWith(key + PIN_SEPARATOR) }
            prefs[Keys.PINNED_ARTIST_NAMES] = others.toSet() + (key + PIN_SEPARATOR + name)
            prefs[Keys.REVIEWED_ARTISTS] = prefs[Keys.REVIEWED_ARTISTS].orEmpty() + key
        }

        /** The artist [key] is left as it is and no longer listed as a conflict. */
        suspend fun leaveArtistName(key: String) =
            context.localMediaStore.edit { prefs ->
                prefs[Keys.REVIEWED_ARTISTS] = prefs[Keys.REVIEWED_ARTISTS].orEmpty() + key
            }

        private companion object {
            const val PIN_SEPARATOR = "\u0001"
        }
    }
