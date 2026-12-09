package io.github.aedev.flow.ui.components.music.sheet

import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.displayTitle
import io.github.aedev.flow.data.recommendation.music.station.StationDepth
import io.github.aedev.flow.data.recommendation.music.station.StationGap
import io.github.aedev.flow.data.recommendation.music.station.StationParams
import io.github.aedev.flow.data.recommendation.music.station.StationReach
import io.github.aedev.flow.data.recommendation.music.station.StationSeed
import io.github.aedev.flow.data.recommendation.music.station.StationSeedKind
import io.github.aedev.flow.data.recommendation.music.station.StationStart
import io.github.aedev.flow.ui.components.shared.FlowConnectedToggleGroup
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.FlowSelectionRow
import io.github.aedev.flow.ui.components.shared.FlowToggleOption
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsGroup
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsPageHeader
import io.github.aedev.flow.ui.screens.music.MusicPlayerViewModel
import kotlinx.coroutines.launch

/** One thing the station page can start from, with the row that names it. */
@Immutable
internal class StationSeedOption(
    val key: String,
    val seed: StationSeed,
    val title: String,
    val supporting: String?,
    val icon: ImageVector,
)

/**
 * A song's station seeds (OMEGA 10.1): the song, its artist, its album, a genre the library files
 * the artist under, and the liked songs. Seeds the song has no name for are left out.
 */
@Composable
internal fun rememberSongStationSeeds(
    track: MusicTrack,
    viewModel: MusicPlayerViewModel,
): List<StationSeedOption> {
    val genre by produceState<String?>(null, track.videoId) { value = viewModel.stationGenre(track) }
    val song = stringResource(R.string.station_seed_song)
    val artist = stringResource(R.string.station_seed_artist)
    val album = stringResource(R.string.station_seed_album)
    val genreTitle = stringResource(R.string.station_seed_genre)
    val liked = stringResource(R.string.station_seed_liked)
    val likedDesc = stringResource(R.string.station_seed_liked_desc)
    return remember(track, genre, song) {
        buildList {
            add(StationSeedOption("song", StationSeed.track(track), song, track.displayTitle, Icons.Outlined.MusicNote))
            StationSeed.artist(track).takeIf { it.name.isNotBlank() }?.let {
                add(StationSeedOption("artist", it, artist, it.name, Icons.Outlined.Person))
            }
            if (track.album.isNotBlank()) {
                add(StationSeedOption("album", StationSeed.album(track), album, track.album, Icons.Outlined.Album))
            }
            genre?.let { add(StationSeedOption("genre", StationSeed.genre(it), genreTitle, it, Icons.Outlined.LocalOffer)) }
            add(StationSeedOption("liked", StationSeed.Liked, liked, likedDesc, Icons.Outlined.FavoriteBorder))
        }
    }
}

/** An album's station seeds: the album itself, then the liked songs. */
@Composable
internal fun rememberAlbumStationSeeds(
    albumId: String,
    title: String,
): List<StationSeedOption> {
    val album = stringResource(R.string.station_seed_album)
    val liked = stringResource(R.string.station_seed_liked)
    val likedDesc = stringResource(R.string.station_seed_liked_desc)
    return remember(albumId, title, album) {
        listOf(
            StationSeedOption(
                "album",
                StationSeed(kind = StationSeedKind.ALBUM, id = albumId, name = title, album = title, albumId = albumId),
                album,
                title,
                Icons.Outlined.Album,
            ),
            StationSeedOption("liked", StationSeed.Liked, liked, likedDesc, Icons.Outlined.FavoriteBorder),
        )
    }
}

/**
 * Starts a station without an account: what it starts from, then how far it goes as labelled steps
 * on the segmented pill, with a line under the pill naming the steps that need nothing extra and
 * why any other cannot be filled (OMEGA 10.7, 10.8). [lead] plays first: the song the page was
 * opened on, kept where it is when it is already playing.
 */
@Composable
internal fun StationPage(
    options: List<StationSeedOption>,
    lead: MusicTrack?,
    viewModel: MusicPlayerViewModel,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var seedKey by rememberSaveable { mutableStateOf(options.first().key) }
    var depth by rememberSaveable { mutableStateOf(StationDepth.DEFAULT) }
    var starting by remember { mutableStateOf(false) }
    var tooSmall by remember { mutableStateOf<Int?>(null) }
    val option = options.firstOrNull { it.key == seedKey } ?: options.first()
    val reach by produceState<StationReach?>(null, option.seed) { value = viewModel.stationReach(listOf(option.seed)) }
    val labels = StationDepth.entries.associateWith { stringResource(it.labelRes()) }

    QuickActionsPageHeader(title = stringResource(R.string.station_title), onBack = onBack, onClose = onClose)
    QuickActionsGroup(
        title = stringResource(R.string.station_seed_header),
        rows =
            options.map { item ->
                QuickActionRow(item.key) { shape ->
                    FlowSelectionRow(
                        title = item.title,
                        selected = item.key == option.key,
                        onClick = {
                            seedKey = item.key
                            tooSmall = null
                        },
                        supportingText = item.supporting,
                        leadingIcon = item.icon,
                        shape = shape,
                    )
                }
            },
    )
    FlowSectionHeader(text = stringResource(R.string.station_depth_header))
    FlowConnectedToggleGroup(
        options = StationDepth.entries.map { FlowToggleOption(it, labels.getValue(it)) },
        selected = depth,
        onSelected = {
            depth = it
            tooSmall = null
        },
        enabled = !starting,
        modifier = Modifier.padding(horizontal = PagePadding),
    )
    reach?.let { known ->
        Text(
            text = reachLine(known, depth, labels),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = TextPadding, vertical = 10.dp),
        )
    }
    tooSmall?.let { found ->
        Text(
            text = stringResource(R.string.station_too_small, found, StationParams.MIN_VIABLE_POOL),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = TextPadding, vertical = 4.dp),
        )
    }
    QuickActionsGroup(
        title = null,
        rows =
            listOf(
                QuickActionRow("start") { shape ->
                    FlowNavRow(
                        title = stringResource(R.string.station_start),
                        supportingText = stringResource(if (starting) R.string.station_starting else R.string.station_start_desc),
                        leadingIcon = Icons.Outlined.Radio,
                        showChevron = false,
                        enabled = !starting,
                        shape = shape,
                        onClick = {
                            starting = true
                            tooSmall = null
                            scope.launch {
                                val result =
                                    try {
                                        viewModel.startStation(listOf(option.seed), depth, lead)
                                    } finally {
                                        starting = false
                                    }
                                when (result) {
                                    is StationStart.TooSmall -> {
                                        tooSmall = result.found
                                    }

                                    is StationStart.Started -> {
                                        if (result.filledDepth != result.depth) {
                                            val message =
                                                context.getString(
                                                    R.string.station_started_short,
                                                    context.getString(result.filledDepth.labelRes()),
                                                )
                                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                        }
                                        onClose()
                                    }
                                }
                            }
                        },
                    )
                },
            ),
    )
}

/** The steps [reach] fills without anything extra, then why each other one cannot be filled. */
@Composable
private fun reachLine(
    reach: StationReach,
    depth: StationDepth,
    labels: Map<StationDepth, String>,
): String {
    val ready = StationDepth.entries.filter { reach.reaches(it) }.joinToString { labels.getValue(it) }
    val parts = mutableListOf(stringResource(R.string.station_reach_ready, ready))
    reach.gaps.entries
        .groupBy({ it.value }, { labels.getValue(StationDepth.ofHop(it.key)) })
        .forEach { (gap, steps) -> parts += stringResource(gap.labelRes(), steps.joinToString()) }
    val stopsAt = reach.stopsAt(depth)
    if (stopsAt != depth) parts += stringResource(R.string.station_stops_at, labels.getValue(stopsAt))
    return parts.joinToString(" ")
}

private fun StationDepth.labelRes(): Int =
    when (this) {
        StationDepth.THIS_ARTIST -> R.string.station_depth_this_artist
        StationDepth.RELATED -> R.string.station_depth_related
        StationDepth.WIDER -> R.string.station_depth_wider
        StationDepth.EXPLORE -> R.string.station_depth_explore
    }

private fun StationGap.labelRes(): Int =
    when (this) {
        StationGap.NO_VIDEO_ID -> R.string.station_gap_no_video_id
        StationGap.OFFLINE -> R.string.station_gap_offline
        StationGap.GRAPH_UNAVAILABLE -> R.string.station_gap_graph_unavailable
        StationGap.NO_GENRE -> R.string.station_gap_no_genre
    }

private val PagePadding = 16.dp
private val TextPadding = 20.dp
