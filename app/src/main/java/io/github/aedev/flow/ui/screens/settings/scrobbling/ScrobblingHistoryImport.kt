package io.github.aedev.flow.ui.screens.settings.scrobbling

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.scrobble.history.HistoryImportResult
import io.github.aedev.flow.data.scrobble.history.HistoryImportState
import io.github.aedev.flow.data.scrobble.history.ListeningHistoryImport
import io.github.aedev.flow.ui.components.settings.SettingsGroupScope
import io.github.aedev.flow.ui.components.settings.isNew
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.screens.settings.index.ScrobblingIndex
import javax.inject.Inject

/** Fork: picks Last.fm export files and teaches the music engine from them. */
internal fun SettingsGroupScope.historyImport() = entryRow(ScrobblingIndex.historyImport) { shape -> HistoryImportRow(shape) }

@HiltViewModel
internal class HistoryImportViewModel
    @Inject
    constructor(
        private val history: ListeningHistoryImport,
    ) : ViewModel() {
        val state = history.state

        fun import(uris: List<Uri>) = history.startLastFm(uris)
    }

@Composable
private fun HistoryImportRow(
    shape: Shape,
    viewModel: HistoryImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), viewModel::import)
    FlowNavRow(
        title = stringResource(R.string.scrobbling_history_import),
        supportingText = state.summary(),
        leadingIcon = Icons.Outlined.History,
        showChevron = false,
        enabled = !state.running,
        shape = shape,
        titleBadge = ScrobblingIndex.historyImport.isNew(),
        onClick = { picker.launch(arrayOf("*/*")) },
    )
}

internal val HistoryImportState.running: Boolean
    get() = this is HistoryImportState.Reading || this is HistoryImportState.Fetching || this is HistoryImportState.Matching

/** Where the last import stands, or null before any import ran. */
@Composable
internal fun HistoryImportState.progress(): String? = if (this == HistoryImportState.Idle) null else summary()

@Composable
private fun HistoryImportState.summary(): String =
    when (this) {
        HistoryImportState.Idle -> {
            stringResource(R.string.scrobbling_history_import_summary)
        }

        HistoryImportState.Reading -> {
            stringResource(R.string.scrobbling_history_import_reading)
        }

        is HistoryImportState.Fetching -> {
            if (pages == 0) {
                stringResource(R.string.scrobbling_history_import_connecting)
            } else {
                stringResource(R.string.scrobbling_history_import_fetching, page, pages)
            }
        }

        is HistoryImportState.Matching -> {
            pluralStringResource(R.plurals.scrobbling_history_import_matching, total, done, total)
        }

        is HistoryImportState.Done -> {
            result.summary()
        }

        HistoryImportState.Failed -> {
            stringResource(R.string.scrobbling_history_import_failed)
        }
    }

@Composable
private fun HistoryImportResult.summary(): String {
    val parts =
        buildList {
            if (plays > 0) add(pluralStringResource(R.plurals.scrobbling_history_import_plays, plays, plays))
            if (songs > 0) add(pluralStringResource(R.plurals.scrobbling_history_import_songs, songs, songs))
            if (artists > 0) add(pluralStringResource(R.plurals.scrobbling_history_import_artists, artists, artists))
            if (loved > 0) add(pluralStringResource(R.plurals.scrobbling_history_import_loved, loved, loved))
            if (known > 0) add(pluralStringResource(R.plurals.scrobbling_history_import_known, known, known))
            if (unreadable > 0) add(pluralStringResource(R.plurals.scrobbling_history_import_unreadable, unreadable, unreadable))
            if (partial) add(stringResource(R.string.scrobbling_history_import_partial))
        }
    return parts.joinToString().ifEmpty { stringResource(R.string.scrobbling_history_import_nothing) }
}
