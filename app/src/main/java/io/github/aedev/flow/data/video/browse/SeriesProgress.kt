package io.github.aedev.flow.data.video.browse

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private val Context.seriesProgressDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_series_progress",
    scope = StoreScope.PROFILE_PRIVATE,
)

/**
 * Fork (Jan 2, Milestone 2 B2): the episode after [current] in [episodes], by season and number; null after the last one.
 * Specials (season 0) follow each other and never run on into the first season.
 */
internal fun nextEpisode(
    episodes: List<OnlineEpisode>,
    current: OnlineEpisodeRequest,
): OnlineEpisodeRequest? =
    episodes
        .filter { it.episode >= 1 && (it.season == 0) == (current.season == 0) }
        .map { OnlineEpisodeRequest(it.season, it.episode) }
        .distinct()
        .sortedWith(compareBy({ it.season }, { it.episode }))
        .firstOrNull { it.season > current.season || (it.season == current.season && it.episode > current.episode) }

/** The official YouTube upload a plan resolved, as the video player takes it; null for any other kind of playback. */
internal fun ResolvedEpisodePlayback.watchVideo(): Video? {
    if (playbackKind != EpisodePlaybackKind.YOUTUBE_WATCH) return null
    val id = videoId ?: return null
    return Video(
        id = id,
        title = title,
        channelName = attribution,
        channelId = attributionId,
        thumbnailUrl = "",
        duration = durationSeconds,
        viewCount = 0,
        uploadDate = "",
    )
}

/** Fork (Jan 2, Milestone 2 B2): the episode you were last on in each series, so reopening the show lands on it. */
@Singleton
class SeriesProgressStore internal constructor(
    private val store: DataStore<Preferences>,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context.seriesProgressDataStore)

    suspend fun lastEpisode(titleKey: String): OnlineEpisodeRequest? = decode(store.data.first()[key(titleKey)])

    suspend fun record(
        titleKey: String,
        episode: OnlineEpisodeRequest,
    ) {
        store.edit { it[key(titleKey)] = "${episode.season}:${episode.episode}" }
    }

    private fun key(titleKey: String) = stringPreferencesKey("episode:$titleKey")

    private fun decode(raw: String?): OnlineEpisodeRequest? {
        val (season, episode) = raw?.split(':')?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 2 } ?: return null
        return if (season >= 0 && episode >= 1) OnlineEpisodeRequest(season, episode) else null
    }
}
