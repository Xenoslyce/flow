package io.github.aedev.flow.data.recommendation.music

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.MusicSection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dailyMixEditionDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "daily_mix_edition",
    scope = StoreScope.PROFILE_PRIVATE,
)

private val DailyMixJson = Json { ignoreUnknownKeys = true }

private val EditionKey = stringPreferencesKey("edition")

/**
 * The Daily Mixes the music home built today, kept across process death so a mix page opens with
 * the songs and order the home showed without reading the home's state (which would keep the
 * home loading behind the page). An edition is tied to the day it was built: the next day it is
 * cleared rather than served or silently re-indexed (ULTRA-042).
 */
@Singleton
class DailyMixStore internal constructor(
    private val store: DataStore<Preferences>?,
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context.dailyMixEditionDataStore)

    /** In-memory store for previews and tests that do not persist. */
    constructor() : this(null)

    private val _mixes = MutableStateFlow<List<MusicSection>>(emptyList())
    val mixes: StateFlow<List<MusicSection>> = _mixes.asStateFlow()

    /** Saves today's edition: the songs and their order stay as built until the date changes. */
    suspend fun publish(mixes: List<MusicSection>) {
        _mixes.value = mixes
        val backing = store ?: return
        val edition =
            StoredEdition(
                dateEpochDay = today().toEpochDay(),
                builtAtMs = System.currentTimeMillis(),
                sections = mixes.map { it.stored() },
            )
        backing.edit { prefs -> prefs[EditionKey] = DailyMixJson.encodeToString(edition) }
    }

    /**
     * Today's stored edition in its built order, or empty when there is none for today. An
     * edition from an earlier day (or one that no longer parses) is cleared, never returned.
     */
    suspend fun todayMixes(): List<MusicSection> {
        val backing = store ?: return _mixes.value
        val raw =
            backing.data.first()[EditionKey] ?: run {
                _mixes.value = emptyList()
                return emptyList()
            }
        val edition = runCatching { DailyMixJson.decodeFromString<StoredEdition>(raw) }.getOrNull()
        if (edition == null || edition.dateEpochDay != today().toEpochDay()) {
            backing.edit { it.remove(EditionKey) }
            _mixes.value = emptyList()
            return emptyList()
        }
        val sections = edition.sections.map { it.toSection() }
        _mixes.value = sections
        return sections
    }

    private fun MusicSection.stored() =
        StoredSection(
            title = title,
            subtitle = subtitle,
            label = label,
            thumbnailUrl = thumbnailUrl,
            seedId = seedId,
            isArtistSeed = isArtistSeed,
            tracks = tracks,
        )
}

@Serializable
private data class StoredEdition(
    val dateEpochDay: Long,
    val builtAtMs: Long,
    val sections: List<StoredSection>,
)

@Serializable
private data class StoredSection(
    val title: String,
    val subtitle: String? = null,
    val label: String? = null,
    val thumbnailUrl: String? = null,
    val seedId: String? = null,
    val isArtistSeed: Boolean = false,
    val tracks: List<MusicTrack>,
)

private fun StoredSection.toSection() =
    MusicSection(
        title = title,
        subtitle = subtitle,
        label = label,
        thumbnailUrl = thumbnailUrl,
        seedId = seedId,
        isArtistSeed = isArtistSeed,
        tracks = tracks,
    )
