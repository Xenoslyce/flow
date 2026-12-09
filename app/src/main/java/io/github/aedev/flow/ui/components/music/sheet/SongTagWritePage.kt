package io.github.aedev.flow.ui.components.music.sheet

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.TagWriteOutcome
import io.github.aedev.flow.data.video.downloader.work.DownloadTagWriteDetails
import io.github.aedev.flow.data.video.downloader.work.TagWriteBlock
import io.github.aedev.flow.data.video.downloader.work.TagWriteField
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import io.github.aedev.flow.ui.components.shared.TextLineSkeleton
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsGroup
import io.github.aedev.flow.utils.formatDuration
import io.github.aedev.flow.utils.formatDurationMillis

/** The view model key both the entry row and the page use, so they share one load. */
private fun tagWriteKey(videoId: String) = "song_tag_write_$videoId"

/**
 * The Details page's "Write tags to file" row. It shows only when the song has a finished download,
 * and says how many of its tags differ from what the details resolve to.
 */
@Composable
internal fun SongTagWriteEntry(
    videoId: String,
    onOpen: () -> Unit,
    viewModel: SongTagWriteViewModel = hiltViewModel(key = tagWriteKey(videoId)),
) {
    LaunchedEffect(videoId) { viewModel.bind(videoId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val details = state.details ?: return
    val differing = details.fields.count { it.differs }
    val summary =
        if (differing > 0) {
            pluralStringResource(R.plurals.song_tag_write_differs, differing, differing)
        } else {
            stringResource(R.string.song_tag_write_matches)
        }
    QuickActionsGroup(
        title = null,
        rows =
            listOf(
                QuickActionRow("tag_write") { shape ->
                    FlowNavRow(
                        title = stringResource(R.string.song_tag_write_title),
                        supportingText = summary,
                        leadingIcon = Icons.Outlined.Spellcheck,
                        onClick = onOpen,
                        shape = shape,
                    )
                },
            ),
    )
}

/**
 * The song's file beside its resolved details, one row per tag. A tag that differs carries a switch:
 * on when the file does not know the value and the value is no guess, off when the file already says
 * something else or the value comes from the file name, so nothing changes that the viewer did not
 * choose. A length that disagrees with the record by more than a second is said, not hidden.
 */
@Composable
internal fun SongTagWritePage(
    videoId: String,
    viewModel: SongTagWriteViewModel = hiltViewModel(key = tagWriteKey(videoId)),
) {
    LaunchedEffect(videoId) { viewModel.bind(videoId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val details = state.details
    val labelStyle = MaterialTheme.typography.bodyLarge
    if (details == null) {
        if (!state.loading) return
        QuickActionsGroup(
            title = null,
            rows =
                List(FIELD_ROWS) { index ->
                    QuickActionRow("loading_$index") { shape ->
                        FlowNavRow(
                            title = "",
                            onClick = {},
                            showChevron = false,
                            shape = shape,
                            titleContent = { TextLineSkeleton(style = labelStyle) },
                        )
                    }
                },
        )
        return
    }
    val editable = details.block == null && !state.writing
    QuickActionsGroup(
        title = null,
        rows =
            buildList {
                details.block?.let { block ->
                    add(
                        QuickActionRow("block") { shape ->
                            FlowNavRow(
                                title = stringResource(block.label),
                                leadingIcon = Icons.Outlined.ErrorOutline,
                                onClick = {},
                                showChevron = false,
                                shape = shape,
                            )
                        },
                    )
                }
                details.fields.forEach { field ->
                    add(
                        QuickActionRow(field.field.name) { shape ->
                            TagFieldRow(
                                field = field,
                                checked = field.field in state.picked,
                                enabled = editable,
                                onToggle = { viewModel.toggle(field.field) },
                                shape = shape,
                            )
                        },
                    )
                }
                add(QuickActionRow("length") { shape -> LengthRow(details, shape) })
            },
    )
    QuickActionsGroup(
        title = null,
        rows =
            buildList {
                add(
                    QuickActionRow("write") { shape ->
                        FlowNavRow(
                            title = stringResource(if (state.writing) R.string.song_tag_write_writing else R.string.song_tag_write_action),
                            leadingIcon = Icons.Outlined.Spellcheck,
                            onClick = viewModel::write,
                            enabled = editable && state.picked.isNotEmpty(),
                            showChevron = false,
                            shape = shape,
                        )
                    },
                )
                state.outcome?.let { outcome ->
                    add(
                        QuickActionRow("outcome") { shape ->
                            FlowNavRow(
                                title = stringResource(outcome.label),
                                onClick = {},
                                showChevron = false,
                                shape = shape,
                            )
                        },
                    )
                }
            },
    )
}

@Composable
private fun TagFieldRow(
    field: TagWriteField,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    shape: Shape,
) {
    val label = stringResource(field.field.label)
    val absent = stringResource(R.string.value_absent)
    val inFile = field.inFile?.takeIf { it.isNotBlank() } ?: absent
    if (!field.differs) {
        FlowNavRow(
            title = field.resolved.value ?: inFile,
            supportingText = label,
            onClick = {},
            showChevron = false,
            shape = shape,
            trailingContent =
                if (field.resolved.value != null) {
                    { Icon(imageVector = Icons.Filled.Check, contentDescription = stringResource(R.string.song_tag_write_matches)) }
                } else {
                    null
                },
        )
        return
    }
    val supporting =
        if (field.resolved.isDerived) {
            stringResource(R.string.song_tag_write_from_name, label, inFile)
        } else {
            stringResource(R.string.song_tag_write_in_file, label, inFile)
        }
    FlowSwitchRow(
        title = field.resolved.value.orEmpty(),
        supportingText = supporting,
        checked = checked,
        onCheckedChange = { onToggle() },
        enabled = enabled,
        shape = shape,
    )
}

@Composable
private fun LengthRow(
    details: DownloadTagWriteDetails,
    shape: Shape,
) {
    val absent = stringResource(R.string.value_absent)
    val inFile = details.fileDurationMs?.let { formatDurationMillis(it) }
    val inRecord = details.recordDurationSeconds?.let { formatDuration(it) }
    val disagree = details.lengthsDisagree
    FlowNavRow(
        title =
            if (disagree) {
                stringResource(R.string.song_tag_write_length_disagree, inFile.orEmpty(), inRecord.orEmpty())
            } else {
                inFile ?: inRecord ?: absent
            },
        supportingText = stringResource(R.string.duration),
        leadingIcon = if (disagree) Icons.Outlined.ErrorOutline else null,
        onClick = {},
        showChevron = false,
        shape = shape,
    )
}

private const val FIELD_ROWS = 4

private val DownloadTagField.label: Int
    get() =
        when (this) {
            DownloadTagField.ARTIST -> R.string.artist_label
            DownloadTagField.ALBUM -> R.string.album_label
            else -> R.string.title_label
        }

private val TagWriteBlock.label: Int
    get() =
        when (this) {
            TagWriteBlock.PICKED_FOLDER -> R.string.song_tag_write_block_picked
            TagWriteBlock.SEVERAL_FILES -> R.string.song_tag_write_block_several
            TagWriteBlock.FILE_MISSING -> R.string.song_tag_write_block_missing
        }

private val TagWriteOutcome.label: Int
    get() =
        when (this) {
            TagWriteOutcome.TAGGED -> R.string.song_tag_write_done
            TagWriteOutcome.NOTHING_TO_DO -> R.string.song_tag_write_nothing
            TagWriteOutcome.UNSUPPORTED -> R.string.song_tag_write_unsupported
            TagWriteOutcome.FAILED -> R.string.song_tag_write_failed
        }
