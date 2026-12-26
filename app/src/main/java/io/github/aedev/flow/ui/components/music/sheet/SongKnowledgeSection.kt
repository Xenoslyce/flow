package io.github.aedev.flow.ui.components.music.sheet

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.meaning.MeaningMemory
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.data.recommendation.music.mood.MoodProfiles
import io.github.aedev.flow.data.recommendation.music.mood.MoodReading
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsGroup
import io.github.aedev.flow.utils.formatYouTubeRelativeTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Fork (Milestone 2): what Flow itself knows of one song, read off this phone: your plays, its sound, its lyrics. */
@Immutable
internal data class SongKnowledge(
    val plays: Int = 0,
    val lastPlayedAt: Long = 0L,
    val moodOn: Boolean = false,
    val mood: MoodReading? = null,
    val soundsLike: List<MusicTrack> = emptyList(),
    val meaningOn: Boolean = false,
    val lyricsRead: Boolean = false,
    val lyricsLike: List<MusicTrack> = emptyList(),
)

@HiltViewModel
internal class SongKnowledgeViewModel
    @Inject
    constructor(
        private val brain: MusicBrainEngine,
        private val moods: MoodMemory,
        private val meanings: MeaningMemory,
        private val playlists: PlaylistRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow<SongKnowledge?>(null)
        val state: StateFlow<SongKnowledge?> = _state.asStateFlow()
        private var shown: String? = null

        fun prepare(track: MusicTrack) {
            if (shown == track.videoId) return
            shown = track.videoId
            viewModelScope.launch {
                val memory = runCatching { brain.radioMemory(listOf(track))[track.videoId] }.getOrNull()
                val history = runCatching { playlists.history.first() }.getOrDefault(emptyList())
                _state.value =
                    SongKnowledge(
                        plays = memory?.playsById ?: 0,
                        lastPlayedAt = memory?.lastPlayedAtById ?: 0L,
                        moodOn = moods.state.value is ModelState.On,
                        mood = moods.reading(track),
                        soundsLike = withContext(Dispatchers.Default) { moods.soundsLike(track, history, ALIKE_SHOWN) },
                        meaningOn = meanings.state.value is ModelState.On,
                        lyricsRead = meanings.knows(track.videoId),
                        lyricsLike = meanings.lyricsLike(track, ALIKE_SHOWN),
                    )
            }
        }

        private companion object {
            const val ALIKE_SHOWN = 3
        }
    }

/**
 * The song menu's About section: how often you've played it, the mood and sounds the mood model heard in it with your
 * songs that sound closest, and whether the lyrics model has read it with your songs whose lyrics read closest. Each
 * line says plainly when a model is off or hasn't got to the song yet; both work on songs as you play them.
 */
@Composable
internal fun SongKnowledgeSection(
    track: MusicTrack,
    viewModel: SongKnowledgeViewModel = hiltViewModel(key = "song_knowledge_${track.videoId}"),
) {
    LaunchedEffect(track.videoId) { viewModel.prepare(track) }
    val known by viewModel.state.collectAsStateWithLifecycle()
    val about = known ?: return
    val classes = stringArrayResource(R.array.mood_model_classes)
    val label = { id: Int -> classes.getOrNull(MoodProfiles.CLASSES.indexOf(id)).orEmpty() }
    val rows =
        buildList {
            add(
                infoRow(
                    "song_knowledge_plays",
                    Icons.Outlined.History,
                    if (about.plays > 0) {
                        pluralStringResource(R.plurals.song_knowledge_plays, about.plays, about.plays)
                    } else {
                        stringResource(R.string.song_knowledge_no_plays)
                    },
                    about.lastPlayedAt.takeIf { it > 0L }?.let {
                        stringResource(
                            R.string.song_knowledge_last_played,
                            formatYouTubeRelativeTime(it),
                        )
                    },
                ),
            )
            val mood = about.mood
            add(
                when {
                    !about.moodOn -> {
                        infoRow("song_knowledge_mood", Icons.Outlined.GraphicEq, stringResource(R.string.song_knowledge_mood_off))
                    }

                    mood == null -> {
                        infoRow("song_knowledge_mood", Icons.Outlined.GraphicEq, stringResource(R.string.song_knowledge_mood_unheard))
                    }

                    else -> {
                        infoRow(
                            "song_knowledge_mood",
                            Icons.Outlined.GraphicEq,
                            mood.mood?.let {
                                val name = label(it).removeSuffix(MUSIC_SUFFIX).lowercase()
                                stringResource(if (mood.strong) R.string.song_knowledge_mood else R.string.song_knowledge_mood_leans, name)
                            } ?: stringResource(R.string.song_knowledge_mood_none),
                            mood.sounds
                                .map(label)
                                .filter(String::isNotEmpty)
                                .takeIf { it.isNotEmpty() }
                                ?.let { stringResource(R.string.song_knowledge_sounds, it.joinToString(", ")) },
                        )
                    }
                },
            )
            if (about.soundsLike.isNotEmpty()) {
                val names = about.soundsLike.joinToString(" · ") { it.title }
                add(
                    infoRow(
                        "song_knowledge_sounds_like",
                        Icons.Outlined.GraphicEq,
                        stringResource(R.string.song_knowledge_sounds_like),
                        names,
                    ),
                )
            }
            add(
                when {
                    !about.meaningOn -> {
                        infoRow("song_knowledge_lyrics", Icons.Outlined.MusicNote, stringResource(R.string.song_knowledge_lyrics_off))
                    }

                    !about.lyricsRead -> {
                        infoRow("song_knowledge_lyrics", Icons.Outlined.MusicNote, stringResource(R.string.song_knowledge_lyrics_unread))
                    }

                    about.lyricsLike.isEmpty() -> {
                        infoRow("song_knowledge_lyrics", Icons.Outlined.MusicNote, stringResource(R.string.song_knowledge_lyrics_read))
                    }

                    else -> {
                        infoRow(
                            "song_knowledge_lyrics",
                            Icons.Outlined.MusicNote,
                            stringResource(R.string.song_knowledge_lyrics_like),
                            about.lyricsLike.joinToString(" · ") { it.title },
                        )
                    }
                },
            )
        }
    QuickActionsGroup(title = stringResource(R.string.song_knowledge_title), rows = rows)
}

/** Fork: the Details page's own sections under its media info: what Flow knows of the song, then its credits. */
@Composable
internal fun SongAboutSections(track: MusicTrack) {
    SongKnowledgeSection(track)
    CreativeCreditsSection(track)
}

/** YAMNet names its moods "Happy music", "Sad music" and so on; the row says just the mood. */
private const val MUSIC_SUFFIX = " music"

/** A row that only tells, so it carries no chevron and does nothing on a tap. */
private fun infoRow(
    key: String,
    icon: ImageVector,
    title: String,
    supporting: String? = null,
): QuickActionRow =
    QuickActionRow(key) { shape ->
        FlowNavRow(
            title = title,
            supportingText = supporting,
            leadingIcon = icon,
            onClick = {},
            showChevron = false,
            shape = shape,
        )
    }
