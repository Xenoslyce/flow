package io.github.aedev.flow.ui.components.music.sheet

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.pages.SourcePage
import io.github.aedev.flow.ui.components.layout.navigation.LocalMediaNavigator
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsDefaults
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsGroup
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsHeader
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsPrimaryGroup
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsSheet
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsViewModel
import io.github.aedev.flow.ui.components.shared.quickactions.QuickPrimaryAction
import io.github.aedev.flow.ui.components.shared.quickactions.actionRow
import io.github.aedev.flow.ui.components.shared.quickactions.sharedQuickActionsViewModel
import io.github.aedev.flow.ui.components.shared.rememberShareLinksWithoutText
import io.github.aedev.flow.ui.screens.music.CollectionPlayMode
import io.github.aedev.flow.ui.screens.music.MusicCollectionActionsViewModel
import io.github.aedev.flow.ui.screens.music.MusicPlayerViewModel
import io.github.aedev.flow.ui.screens.music.sharedMusicPlayerViewModel
import io.github.aedev.flow.utils.shareLink

/** An album or playlist's menu: play, shuffle or start a radio from it, keep it, share it or open it. */
@Composable
fun MusicCollectionQuickActionsSheet(
    item: MusicCollectionActionItem,
    onDismiss: () -> Unit,
    viewModel: MusicCollectionActionsViewModel = hiltViewModel(),
    player: MusicPlayerViewModel = sharedMusicPlayerViewModel(),
    quickActions: QuickActionsViewModel = sharedQuickActionsViewModel(),
) {
    val context = LocalContext.current
    val navigator = LocalMediaNavigator.current
    val shareLinkOnly by rememberShareLinksWithoutText()
    val isSaved by viewModel.isSaved.collectAsStateWithLifecycle()
    LaunchedEffect(item.id) { viewModel.loadSaved(item.id) }
    val announce: (Int) -> Unit = { quickActions.announce(it) }
    var stationOpen by rememberSaveable(item.id) { mutableStateOf(false) }
    // Fork: a device, SoundCloud or Bandcamp album is never saved, has no YouTube station, and
    // shares its own site's page, which a device album has none of.
    val source = SourcePage.parse(item.id)

    QuickActionsSheet(
        onDismiss = onDismiss,
        page = stationOpen,
        onBack = if (stationOpen) ({ stationOpen = false }) else null,
    ) { sheet ->
        fun start(mode: CollectionPlayMode) {
            viewModel.play(item, mode, announce) { first, queue, asRadio ->
                if (asRadio && collectionRadioRoute(item) == CollectionRadioRoute.STATION) {
                    // A source collection's first song has no YouTube radio to seed: the station gathers
                    // its own queue seeded from it, as the tuning dial's station entry does.
                    player.startRadio(first)
                } else {
                    player.loadAndPlayTrack(
                        first,
                        queue,
                        sourceName = item.title,
                        asRadio = asRadio,
                        radioPlaylistId = collectionRadioPlaylistId(item).takeIf { asRadio },
                    )
                }
            }
        }

        fun play(mode: CollectionPlayMode) {
            start(mode)
            sheet.close()
        }

        // A source album's station seeds come from its fetched songs, read only once the dial opens.
        val sourceTracks by produceState<List<MusicTrack>?>(null, item.id, stationOpen) {
            value =
                if (stationOpen && source != null && item.isAlbum) {
                    viewModel.collectionTracks(item)
                } else {
                    null
                }
        }
        LaunchedEffect(stationOpen, sourceTracks) {
            if (stationOpen && source != null && sourceTracks?.isEmpty() == true) {
                announce(R.string.quick_action_failed)
                stationOpen = false
            }
        }

        if (stationOpen) {
            if (source == null) {
                StationPage(
                    options = rememberAlbumStationSeeds(item.id, item.title),
                    lead = null,
                    viewModel = player,
                    onBack = { stationOpen = false },
                    onClose = sheet::close,
                    mixRadio = { start(CollectionPlayMode.Radio) },
                )
            } else {
                // No YouTube radio to mix for a source album: the dial offers the station's depths
                // alone, led by the album's first song. Until it loads, the main page stays up.
                sourceTracks?.firstOrNull()?.let { first ->
                    StationPage(
                        options = rememberSourceAlbumStationSeeds(first),
                        lead = first,
                        viewModel = player,
                        onBack = { stationOpen = false },
                        onClose = sheet::close,
                    )
                }
            }
            if (source == null || !sourceTracks.isNullOrEmpty()) return@QuickActionsSheet
        }

        QuickActionsHeader(title = item.title, subtitle = item.subtitle) {
            ArtworkThumbnail(
                thumbnailUrl = item.thumbnailUrl,
                size = QuickActionsDefaults.SquareArtworkSize,
                placeholder = Icons.Outlined.Album,
            )
        }
        QuickActionsPrimaryGroup(
            listOf(
                QuickPrimaryAction(
                    icon = Icons.Filled.PlayArrow,
                    label = stringResource(R.string.play),
                    onClick = { play(CollectionPlayMode.Play) },
                ),
                QuickPrimaryAction(
                    icon = Icons.Outlined.Shuffle,
                    label = stringResource(R.string.shuffle),
                    onClick = { play(CollectionPlayMode.Shuffle) },
                ),
                QuickPrimaryAction(
                    icon = Icons.Outlined.Radio,
                    label = stringResource(R.string.start_radio),
                    onClick = { play(CollectionPlayMode.Radio) },
                ),
            ),
        )
        val savedLabel = stringResource(R.string.saved_to_library)
        QuickActionsGroup(
            title = null,
            rows =
                listOfNotNull(
                    if (source == null) {
                        QuickActionRow("library") { shape ->
                            FlowNavRow(
                                title = if (isSaved) savedLabel else stringResource(R.string.add_to_library),
                                leadingIcon = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                onClick = { viewModel.toggleSaved(item, announce) },
                                showChevron = false,
                                stateDescription = if (isSaved) savedLabel else null,
                                shape = shape,
                            )
                        }
                    } else {
                        null
                    },
                    // A station needs songs the album can name, so a playlist keeps only its radio.
                    // Fork: the album's radio and its station are one Start radio, picked here.
                    if (showsCollectionTuningDial(item)) {
                        QuickActionRow("station") { shape ->
                            FlowNavRow(
                                title = stringResource(R.string.radio_options),
                                supportingText = stringResource(R.string.radio_options_desc),
                                leadingIcon = Icons.Outlined.Tune,
                                onClick = { stationOpen = true },
                                shape = shape,
                            )
                        }
                    } else {
                        null
                    },
                    if (source?.onDevice != true) {
                        actionRow("share", Icons.Outlined.Share, stringResource(R.string.share)) {
                            if (source == null) {
                                shareLink(context, item.shareUrl, item.title, shareLinkOnly)
                            } else {
                                viewModel.shareSourcePage(item, announce) { shareLink(context, it, item.title, shareLinkOnly) }
                            }
                            sheet.close()
                        }
                    } else {
                        null
                    },
                    QuickActionRow("open") { shape ->
                        FlowNavRow(
                            title = stringResource(R.string.open),
                            leadingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                            onClick = {
                                if (item.isAlbum) navigator.openAlbum(item.id) else navigator.openMusicPlaylist(item.id)
                                sheet.close()
                            },
                            shape = shape,
                        )
                    },
                ),
        )
    }
}
