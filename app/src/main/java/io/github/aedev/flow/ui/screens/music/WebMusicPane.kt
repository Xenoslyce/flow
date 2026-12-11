package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowSearchField
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.utils.formatDuration

private val RowPadding = 16.dp
private val PaneBottomClearance = 96.dp
private const val MESSAGE_TYPE = "web_message"
private const val SONG_TYPE = "web_song"

/** The Web source with its own search, which runs only while this source is showing. */
@Composable
internal fun WebMusicSource(
    onSelectSource: (MusicSource) -> Unit,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    topPadding: Dp,
    viewModel: WebMusicViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    WebMusicPane(
        source = MusicSource.WEB,
        onSelectSource = onSelectSource,
        query = query,
        onQueryChange = viewModel::setQuery,
        results = results,
        onTrackPlay = onTrackPlay,
        onLongPressTrack = onLongPressTrack,
        topPadding = topPadding,
    )
}

/**
 * The Music tab's Web source: one search field over SoundCloud and Bandcamp, each source in its
 * own section that settles on its own. A tap plays that section's songs as the queue.
 */
@Composable
internal fun WebMusicPane(
    source: MusicSource,
    onSelectSource: (MusicSource) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    results: WebMusicResults,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    topPadding: Dp,
) {
    val soundCloudName = stringResource(R.string.web_music_soundcloud)
    val bandcampName = stringResource(R.string.web_music_bandcamp)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding, bottom = flowBottomContentPadding(PaneBottomClearance)),
    ) {
        item(key = "music_source", contentType = "music_source") {
            MusicSourceChips(
                source = source,
                onSelect = onSelectSource,
                modifier = Modifier.padding(start = RowPadding, end = RowPadding, bottom = 8.dp),
            )
        }
        item(key = "web_search", contentType = "web_search_field") {
            FlowSearchField(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.web_music_search_placeholder),
                onClear = { onQueryChange("") },
                modifier = Modifier.padding(horizontal = RowPadding, vertical = 8.dp),
            )
        }
        if (results.query.isEmpty()) {
            item(key = "web_hint", contentType = MESSAGE_TYPE) { WebMessage(stringResource(R.string.web_music_hint)) }
            return@LazyColumn
        }
        webSection("soundcloud", soundCloudName, results.soundCloud, onTrackPlay, onLongPressTrack)
        webSection("bandcamp", bandcampName, results.bandcamp, onTrackPlay, onLongPressTrack)
    }
}

private fun LazyListScope.webSection(
    key: String,
    name: String,
    result: WebSourceResult,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
) {
    if (result == WebSourceResult.Idle) return
    item(key = "${key}_header", contentType = "web_header") { FlowSectionHeader(name) }
    when (result) {
        WebSourceResult.Idle -> {
            Unit
        }

        WebSourceResult.Loading -> {
            item(key = "${key}_message", contentType = MESSAGE_TYPE) { WebMessage(stringResource(R.string.web_music_searching)) }
        }

        WebSourceResult.Failed -> {
            item(key = "${key}_message", contentType = MESSAGE_TYPE) { WebMessage(stringResource(R.string.web_music_failed, name)) }
        }

        is WebSourceResult.Songs -> {
            if (result.songs.isEmpty()) {
                item(key = "${key}_message", contentType = MESSAGE_TYPE) { WebMessage(stringResource(R.string.web_music_no_results)) }
            }
            itemsIndexed(result.songs, key = { _, song -> song.videoId }, contentType = { _, _ -> SONG_TYPE }) { index, song ->
                MediaRow(
                    title = song.title,
                    subtitle = song.artist,
                    supporting = song.duration.takeIf { it > 0 }?.let { formatDuration(it) },
                    supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    titleMaxLines = 1,
                    onClick = { onTrackPlay(result.songs[index], result.songs, name) },
                    onLongClick = { onLongPressTrack(song) },
                    modifier = Modifier.padding(horizontal = RowPadding),
                    thumbnail = { ArtworkThumbnail(thumbnailUrl = song.thumbnailUrl, placeholder = Icons.Outlined.MusicNote) },
                )
            }
        }
    }
}

@Composable
private fun WebMessage(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = RowPadding, vertical = 16.dp),
    )
}
