package io.github.aedev.flow.data.scrobble.override

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.playerPreferencesDataStore
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedChannel
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedVideo
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [MusicOverrides] kept in player_preferences, so a settings backup and the settings sync
 * whitelist both carry it without code of their own. Loaded eagerly: the media services read
 * [overrides] synchronously when a listen starts.
 */
@Singleton
class MusicOverrideStore internal constructor(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) : this(context.playerPreferencesDataStore, scope)

    val overrides: StateFlow<MusicOverrides> =
        store.data
            .map { MusicOverrides.decode(it[KEY]) }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, MusicOverrides())

    /** The song a listen of [track] scrobbles as when its video or channel is marked; null otherwise. */
    fun songIfMarked(track: MusicTrack): MusicTrack? =
        if (overrides.value.marks(track.videoId, track.channelId)) VideoAsSong.song(track) else null

    /**
     * What a listen scrobbles as: the song itself, or for a video from a video list, which never
     * scrobbles (#1657), the video read as a song when it or its channel is marked.
     */
    fun scrobbleTrack(
        track: MusicTrack?,
        fromVideoList: Boolean,
    ): MusicTrack? = if (fromVideoList) track?.let(::songIfMarked) else track

    suspend fun setVideo(
        video: MarkedVideo,
        marked: Boolean,
    ) = update { it.withVideo(video, marked) }

    suspend fun setChannel(
        channel: MarkedChannel,
        marked: Boolean,
    ) = update { it.withChannel(channel, marked) }

    // An empty list is written, never removed: settings sync is last-writer-wins per key, and a
    // missing key would let another device's older list come back.
    private suspend fun update(change: (MusicOverrides) -> MusicOverrides) {
        store.edit { prefs -> prefs[KEY] = MusicOverrides.encode(change(MusicOverrides.decode(prefs[KEY]))) }
    }

    private companion object {
        val KEY = stringPreferencesKey(MusicOverrides.KEY)
    }
}
