package io.github.aedev.flow.ui.components.shared.quickactions

import android.content.ClipData
import android.os.Build
import android.text.format.Formatter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.isTopicChannel
import io.github.aedev.flow.data.music.record.TrackConfidence
import io.github.aedev.flow.data.music.record.TrackFacts
import io.github.aedev.flow.data.music.record.TrackRecord
import io.github.aedev.flow.data.music.record.TrackRecords
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.innertube.models.MediaInfo
import io.github.aedev.flow.ui.components.music.common.rememberTrackFacts
import io.github.aedev.flow.ui.components.music.common.shownArtist
import io.github.aedev.flow.ui.components.music.common.shownTitle
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.TextLineSkeleton
import io.github.aedev.flow.ui.components.shared.rememberDateDisplaySettings
import io.github.aedev.flow.ui.components.shared.rememberDateLabels
import io.github.aedev.flow.utils.DateContext
import io.github.aedev.flow.utils.formatDuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.NumberFormat
import javax.inject.Inject

/**
 * What the Details page knows about an item before anything is fetched. [track] is set for a song,
 * whose title and artist then come from its record like every other surface.
 */
data class MediaDetailsSubject(
    val videoId: String,
    val title: String,
    val author: String,
    val album: String? = null,
    val channelId: String? = null,
    val viewCount: Long? = null,
    val likeCount: Long? = null,
    val uploadDate: String? = null,
    val timestamp: Long? = null,
    val timestampIsExact: Boolean = false,
    val durationSeconds: Int? = null,
    val whyShown: String? = null,
    val track: MusicTrack? = null,
)

data class MediaDetailsState(
    val info: MediaInfo? = null,
    val durationSeconds: Int? = null,
    val isLoading: Boolean = true,
)

/** Loads an item's media info once per item and keeps it, so reopening Details asks nothing again. */
@HiltViewModel
class MediaDetailsViewModel
    @Inject
    constructor() : ViewModel() {
        private val cache = HashMap<String, MediaDetailsState>()
        private val _state = MutableStateFlow(MediaDetailsState())
        val state: StateFlow<MediaDetailsState> = _state.asStateFlow()

        fun load(subject: MediaDetailsSubject) {
            cache[subject.videoId]?.let {
                _state.value = it
                return
            }
            _state.value = MediaDetailsState(durationSeconds = subject.durationSeconds?.takeIf { it > 0 })
            viewModelScope.launch {
                val info = runCatching { InnertubeMusicService.getMediaInfo(subject.videoId) }.getOrNull()
                val duration =
                    info?.durationSeconds?.takeIf { it > 0 }
                        ?: subject.durationSeconds?.takeIf { it > 0 }
                val loaded = MediaDetailsState(info = info, durationSeconds = duration, isLoading = false)
                cache[subject.videoId] = loaded
                _state.value = loaded
                subject.track?.let { track -> info?.let { TrackRecords.write(it.recordFor(track)) } }
            }
        }
    }

/**
 * What a watch page adds to a song's record: its length, and the owner's name as the artist only
 * when the owner is the song's own auto-generated "- Topic" channel, whose watch page names the
 * artist. Any other owner is the uploader, not who the artist is, so it adds nothing.
 */
internal fun MediaInfo.recordFor(track: MusicTrack): TrackRecord {
    val ownChannel = track.channelId.isNotBlank() && authorId == track.channelId && isTopicChannel(track.artist)
    return TrackRecord.of(
        videoId = track.videoId,
        title = null,
        artist = author.takeIf { ownChannel },
        durationSeconds = durationSeconds,
        confidence = TrackConfidence.LISTED,
        atMs = System.currentTimeMillis(),
    )
}

/**
 * The Details page: each fact as a row that copies its value. The rows are fixed from the first
 * frame, each at one line's height, and a value still loading draws as a bone in its place, so
 * nothing is inserted or moves when the details arrive; a value still missing then reads as a dash.
 */
@Composable
fun MediaDetailsPage(
    subject: MediaDetailsSubject,
    viewModel: MediaDetailsViewModel = hiltViewModel(),
    quickActions: QuickActionsViewModel = sharedQuickActionsViewModel(),
) {
    LaunchedEffect(subject.videoId) { viewModel.load(subject) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val facts = subject.track?.let { rememberTrackFacts(it) }
    DetailRows(lines = mediaDetailLines(subject, state, facts), quickActions = quickActions)
}

/** Facts as rows of a details page, each copying its value when tapped. */
@Composable
fun MediaDetailRows(
    details: List<Pair<String, String>>,
    quickActions: QuickActionsViewModel = sharedQuickActionsViewModel(),
) = DetailRows(lines = details.map { (label, value) -> DetailLine(label, value) }, quickActions = quickActions)

/** One fact of a details page: [value] null while it is still loading. */
private class DetailLine(
    val label: String,
    val value: String?,
)

@Composable
private fun DetailRows(
    lines: List<DetailLine>,
    quickActions: QuickActionsViewModel,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val absent = stringResource(R.string.value_absent)
    val titleStyle = MaterialTheme.typography.bodyLarge
    val loading: @Composable () -> Unit = { TextLineSkeleton(style = titleStyle) }
    QuickActionsGroup(
        title = null,
        rows =
            lines.map { line ->
                QuickActionRow(key = line.label) { shape ->
                    val value = line.value
                    val copyable = value != null && value != absent
                    FlowNavRow(
                        title = value.orEmpty(),
                        supportingText = line.label,
                        onClick = {
                            if (!copyable) return@FlowNavRow
                            scope.launch {
                                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(line.label, value)))
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                    quickActions.announce(R.string.copied_to_clipboard, line.label)
                                }
                            }
                        },
                        shape = shape,
                        trailingContent = {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.alpha(if (copyable) 1f else 0f),
                            )
                        },
                        titleContent = if (value == null) loading else null,
                    )
                }
            },
    )
}

/**
 * The fixed rows, in order: title, why shown (when the item came with a reason), artist, album
 * (for a song), views, likes, dislikes, subscribers, length, upload date, video id, channel id,
 * quality, itag, mime type, bitrate, sample rate, file size. Which rows appear depends only on the
 * subject, known at the first frame; a value null while loading, a dash once it is known missing.
 */
@Composable
private fun mediaDetailLines(
    subject: MediaDetailsSubject,
    state: MediaDetailsState,
    facts: TrackFacts?,
): List<DetailLine> {
    val context = LocalContext.current
    val dateSettings = rememberDateDisplaySettings()
    val dateLabels = rememberDateLabels()
    val numbers = NumberFormat.getIntegerInstance()
    val absent = stringResource(R.string.value_absent)
    val info = state.info
    val lines = mutableListOf<DetailLine>()

    // A fact the subject or the watch page may give: still loading until the page answers.
    fun line(
        label: String,
        value: String?,
    ) {
        val known = value?.takeIf { it.isNotBlank() }
        lines += DetailLine(label, known ?: if (state.isLoading) null else absent)
    }
    if (facts != null) {
        lines += DetailLine(stringResource(R.string.title_label), facts.shownTitle())
    } else {
        line(stringResource(R.string.title_label), info?.title ?: subject.title)
    }
    subject.whyShown?.let { lines += DetailLine(stringResource(R.string.details_why_shown), it) }
    if (facts != null) {
        lines += DetailLine(stringResource(R.string.artist_label), facts.shownArtist())
        lines += DetailLine(stringResource(R.string.album_label), subject.album?.takeIf { it.isNotBlank() } ?: absent)
    } else {
        line(stringResource(R.string.artist_label), info?.author ?: subject.author)
    }
    line(stringResource(R.string.views), (info?.viewCount?.toLong() ?: subject.viewCount?.takeIf { it > 0 })?.let(numbers::format))
    line(stringResource(R.string.likes), (info?.like?.toLong() ?: subject.likeCount?.takeIf { it > 0 })?.let(numbers::format))
    line(stringResource(R.string.dislikes), info?.dislike?.let { numbers.format(it.toLong()) })
    line(stringResource(R.string.subscribers), info?.subscribers)
    line(stringResource(R.string.duration), state.durationSeconds?.let { formatDuration(it) })
    line(
        stringResource(R.string.uploaded),
        info?.uploadDate?.let { dateSettings.format(it, DateContext.WATCH, dateLabels) }
            ?: subject.uploadDate?.takeIf { it.isNotBlank() }?.let {
                dateSettings.format(
                    it,
                    DateContext.WATCH,
                    dateLabels,
                    subject.timestamp ?: 0L,
                    subject.timestampIsExact,
                )
            },
    )
    lines += DetailLine(stringResource(R.string.video_id_label), subject.videoId)
    line(stringResource(R.string.channel_id), info?.authorId ?: subject.channelId?.takeIf { it.isNotBlank() })
    line(stringResource(R.string.quality), info?.qualityLabel)
    line(stringResource(R.string.itag), info?.videoId_tag?.toString())
    line(stringResource(R.string.mime_type), info?.mimeType)
    line(stringResource(R.string.bitrate_label), info?.bitrate?.let { "${numbers.format(it / 1000)} ${stringResource(R.string.kbps)}" })
    line(
        stringResource(R.string.sample_rate_label),
        info?.sampleRate?.let { "${numbers.format(it.toLong())} ${stringResource(R.string.hz)}" },
    )
    line(stringResource(R.string.file_size), info?.contentLength?.toLongOrNull()?.let { Formatter.formatShortFileSize(context, it) })
    return lines
}
