package io.github.aedev.flow.ui.screens.settings.taste

import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import java.text.DateFormat
import java.util.Date

/** Fork (Milestone 2, A9): the next-song model's last check against "what usually comes next", for the taste screen. */
@Immutable
data class NextSongSummary(
    val on: Boolean,
    val modelHits: Int,
    val transitionHits: Int,
    val tested: Int,
    val trainedAtMs: Long,
)

/** Whether the next-song model is feeding radio, when it last trained and how it scored; or that it hasn't trained yet. */
internal fun SettingsListScope.nextSongModel(summary: NextSongSummary?) {
    group(key = "taste.music.next_song") {
        row("taste.music.next_song.row") { shape ->
            val detail =
                when {
                    summary == null -> {
                        stringResource(R.string.next_song_model_waiting)
                    }

                    summary.tested < MIN_TESTED -> {
                        stringResource(R.string.next_song_model_too_few)
                    }

                    else -> {
                        val trained = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(summary.trainedAtMs))
                        stringResource(
                            if (summary.on) R.string.next_song_model_on else R.string.next_song_model_off,
                            summary.modelHits,
                            summary.transitionHits,
                            summary.tested,
                            trained,
                        )
                    }
                }
            TasteMeterRow(title = stringResource(R.string.next_song_model_title), value = null, shape = shape, detail = detail)
        }
    }
    onDeviceModels()
    flowDj()
}

/** The replay's own floor: fewer later plays than this can't show a win either way. */
private const val MIN_TESTED = 200
