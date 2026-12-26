package io.github.aedev.flow.ui.screens.settings.taste

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.recommendation.meaning.MeaningMemory
import io.github.aedev.flow.data.recommendation.models.MatchScore
import io.github.aedev.flow.data.recommendation.models.ModelState
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.roundToInt

/** Fork (Milestone 2): the on-device models' switches; turning one on downloads it once, turning it off deletes it. */
@HiltViewModel
class OnDeviceModelsViewModel
    @Inject
    constructor(
        private val moods: MoodMemory,
        private val meanings: MeaningMemory,
        private val playlists: PlaylistRepository,
    ) : ViewModel() {
        val mood = moods.state
        val meaning = meanings.state
        private val _report = MutableStateFlow<MatchReport?>(null)
        val report: StateFlow<MatchReport?> = _report.asStateFlow()
        private val _checking = MutableStateFlow(false)
        val checking: StateFlow<Boolean> = _checking.asStateFlow()

        init {
            moods.start()
            meanings.start()
        }

        fun setMood(on: Boolean) = if (on) moods.turnOn() else moods.turnOff()

        fun setMeaning(on: Boolean) = if (on) meanings.turnOn() else meanings.turnOff()

        /** Fork: runs the match check on both models, on your history; it reads only, and changes nothing. */
        fun check() {
            if (_checking.value) return
            _checking.value = true
            viewModelScope.launch {
                try {
                    val history = playlists.history.first()
                    val sound = withContext(Dispatchers.Default) { moods.checkMatches(history) }
                    val lyrics = meanings.checkMatches()
                    _report.value = MatchReport(sound.first, sound.second, lyrics.first, lyrics.second)
                } finally {
                    _checking.value = false
                }
            }
        }
    }

/** The match check's four results; each null when that model hasn't got to enough songs. */
data class MatchReport(
    val prints: MatchScore?,
    val scores: MatchScore?,
    val lyricsCentred: MatchScore?,
    val lyricsPlain: MatchScore?,
)

/** The mood-from-sound and lyrics-meaning switches, each with what it has read so far. */
internal fun SettingsListScope.onDeviceModels() {
    group(key = "taste.music.models") {
        row("taste.music.mood.row") { shape ->
            val models: OnDeviceModelsViewModel = hiltViewModel()
            val state by models.mood.collectAsState()
            ModelRow(
                shape,
                state,
                R.string.mood_model_title,
                R.string.mood_model_off,
                R.plurals.mood_model_on,
                R.string.mood_model_failed,
                models::setMood,
            )
        }
        row("taste.music.meaning.row") { shape ->
            val models: OnDeviceModelsViewModel = hiltViewModel()
            val state by models.meaning.collectAsState()
            ModelRow(
                shape,
                state,
                R.string.meaning_model_title,
                R.string.meaning_model_off,
                R.plurals.meaning_model_on,
                R.string.mood_model_failed,
                models::setMeaning,
            )
        }
        row("taste.music.models.check") { shape ->
            val models: OnDeviceModelsViewModel = hiltViewModel()
            val report by models.report.collectAsState()
            val checking by models.checking.collectAsState()
            FlowNavRow(
                title = stringResource(R.string.match_check_title),
                supportingText =
                    when {
                        checking -> stringResource(R.string.match_check_running)
                        report == null -> stringResource(R.string.match_check_idle)
                        else -> report?.let { matchLines(it) }
                    },
                onClick = models::check,
                showChevron = false,
                shape = shape,
            )
        }
    }
}

/** One line a method: its same-artist rate against chance and how many songs it was tried on. */
@Composable
private fun matchLines(report: MatchReport): String =
    listOf(
        R.string.match_check_prints to report.prints,
        R.string.match_check_scores to report.scores,
        R.string.match_check_lyrics_centred to report.lyricsCentred,
        R.string.match_check_lyrics_plain to report.lyricsPlain,
    ).map { (label, score) ->
        val name = stringResource(label)
        if (score == null) {
            stringResource(R.string.match_check_short, name)
        } else {
            stringResource(R.string.match_check_line, name, percent(score.rate), percent(score.chance), score.songs)
        }
    }.joinToString("\n")

private fun percent(share: Double): Int = (share * PERCENT).roundToInt()

private const val PERCENT = 100

@Composable
private fun ModelRow(
    shape: Shape,
    state: ModelState,
    @StringRes title: Int,
    @StringRes off: Int,
    @PluralsRes on: Int,
    @StringRes failed: Int,
    set: (Boolean) -> Unit,
) {
    val active = state is ModelState.On || state is ModelState.Downloading
    val detail =
        when (state) {
            ModelState.Off -> stringResource(off)
            is ModelState.Downloading -> stringResource(R.string.mood_model_downloading, state.percent)
            is ModelState.On -> pluralStringResource(on, state.count, state.count)
            ModelState.Failed -> stringResource(failed)
        }
    TasteMeterRow(
        title = stringResource(title),
        value = null,
        shape = shape,
        detail = detail,
        trailing = { Switch(checked = active, onCheckedChange = set) },
        onDpadClick = { set(!active) },
    )
}
