package io.github.aedev.flow.ui.components.music.sheet

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.JoinInner
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.QueuePlayNext
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.ui.components.layout.navigation.LocalMediaNavigator
import io.github.aedev.flow.ui.components.music.common.rememberTrackFacts
import io.github.aedev.flow.ui.components.music.common.shownArtist
import io.github.aedev.flow.ui.components.music.common.shownTitle
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.ChannelAvatarStack
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.quickactions.MediaDetailsPage
import io.github.aedev.flow.ui.components.shared.quickactions.MediaDetailsSubject
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsDefaults
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsGroup
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsHeader
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsPageHeader
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsPrimaryGroup
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsSheet
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsViewModel
import io.github.aedev.flow.ui.components.shared.quickactions.QuickPrimaryAction
import io.github.aedev.flow.ui.components.shared.quickactions.actionRow
import io.github.aedev.flow.ui.components.shared.quickactions.sharedQuickActionsViewModel
import io.github.aedev.flow.ui.screens.music.MusicPlayerViewModel
import io.github.aedev.flow.ui.screens.music.sharedMusicPlayerViewModel
import io.github.aedev.flow.utils.YouTubeLink
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private enum class SongMenuPage { Actions, Artists, Details, WriteTags, Save, Station }

/** The player's "Pause crossfade" row; [paused] while crossfade is off until the app restarts. */
@Immutable
class CrossfadePauseRow(
    val paused: Boolean,
    val onToggle: () -> Unit,
)

/**
 * A song's menu. [onAudioEffectsClick], [onSleepTimerClick], [crossfadePause] and [onCastClick] are
 * the player's own, so their rows appear only when the player passes them. [fileActions] is the
 * library's own: a device file's hide, cover and delete rows appear only when it passes them.
 */
@Composable
fun MusicQuickActionsSheet(
    track: MusicTrack,
    onDismiss: () -> Unit,
    onAudioEffectsClick: (() -> Unit)? = null,
    onSleepTimerClick: (() -> Unit)? = null,
    crossfadePause: CrossfadePauseRow? = null,
    onCastClick: (() -> Unit)? = null,
    onArtworkClick: (() -> Unit)? = null,
    fileActions: SongFileActions? = null,
    viewModel: MusicPlayerViewModel = sharedMusicPlayerViewModel(),
    quickActions: QuickActionsViewModel = sharedQuickActionsViewModel(),
) {
    var page by rememberSaveable(track.videoId) { mutableStateOf(SongMenuPage.Actions) }
    val facts = rememberTrackFacts(track)
    val toActions = { page = SongMenuPage.Actions }
    val youTubeArtists by produceState(track.menuArtists(), track) { value = viewModel.resolveArtists(track) }
    // Fork: a file's, SoundCloud's or Bandcamp's song goes to its own artist and album pages.
    val sourcePages = rememberSongSourcePages(track)
    val artists = sourcePages?.artists ?: youTubeArtists
    val avatars by produceState(emptyMap<String, String>(), artists) {
        value = quickActions.channelAvatars(artists.mapNotNull { it.id })
    }
    if (page == SongMenuPage.Save) {
        SaveSongSheet(track = track, onDismiss = onDismiss)
        return
    }

    QuickActionsSheet(
        onDismiss = onDismiss,
        page = page,
        onBack =
            when (page) {
                SongMenuPage.Actions -> null
                SongMenuPage.WriteTags -> ({ page = SongMenuPage.Details })
                else -> toActions
            },
    ) { sheet ->
        val close = sheet::close
        when (page) {
            SongMenuPage.Details -> {
                QuickActionsPageHeader(title = stringResource(R.string.details_metadata), onBack = toActions, onClose = close)
                // Fork: a file or a SoundCloud or Bandcamp song has no YouTube media info; its own page says where it really is.
                if (MusicIds.isOffYouTube(track.videoId)) {
                    SongSourceDetailsPage(track)
                    CreativeCreditsSection(track)
                    return@QuickActionsSheet
                }
                MediaDetailsPage(
                    subject =
                        MediaDetailsSubject(
                            videoId = track.videoId,
                            title = track.title,
                            author = track.artist,
                            album = track.album,
                            channelId = track.channelId,
                            viewCount = track.views,
                            durationSeconds = track.duration,
                            track = track,
                        ),
                )
                CreativeCreditsSection(track)
                SongTagWriteEntry(videoId = track.videoId, onOpen = { page = SongMenuPage.WriteTags })
            }

            SongMenuPage.WriteTags -> {
                QuickActionsPageHeader(
                    title = stringResource(R.string.song_tag_write_title),
                    onBack = { page = SongMenuPage.Details },
                    onClose = close,
                )
                SongTagWritePage(videoId = track.videoId)
            }

            SongMenuPage.Artists -> {
                MusicArtistsPage(artists = artists, avatars = avatars, onBack = toActions, onClose = close)
            }

            SongMenuPage.Station -> {
                StationPage(
                    options = rememberSongStationSeeds(track, viewModel),
                    lead = track,
                    viewModel = viewModel,
                    onBack = toActions,
                    onClose = close,
                    mixRadio = { viewModel.startRadio(track, youTubeMix = true) }.takeIf { viewModel.canStartRadio(track) },
                )
            }

            else -> {
                QuickActionsHeader(
                    title = facts.shownTitle().orEmpty(),
                    subtitle = facts.shownArtist() ?: stringResource(R.string.value_absent),
                ) {
                    ArtworkThumbnail(
                        thumbnailUrl = track.listThumbnailUrl,
                        size = QuickActionsDefaults.SquareArtworkSize,
                        placeholder = Icons.Default.MusicNote,
                    )
                }
                val isOffYouTube = MusicIds.isOffYouTube(track.videoId)
                SongPrimaryActions(
                    track,
                    viewModel,
                    canDownload = !isOffYouTube,
                    onSave = { sheet.hideThen { page = SongMenuPage.Save } },
                    onDismiss = close,
                )
                QuickActionsGroup(
                    title = stringResource(R.string.playback_header),
                    rows =
                        playbackRows(
                            track,
                            viewModel,
                            quickActions,
                            PlayerRows(onAudioEffectsClick, onSleepTimerClick, crossfadePause, onCastClick),
                            close,
                            onStation = { page = SongMenuPage.Station },
                        ),
                )
                // A file or a web song goes to its own source's pages, once they are found.
                if (!isOffYouTube || sourcePages != null) {
                    QuickActionsGroup(
                        title = stringResource(R.string.quick_action_go_to),
                        rows =
                            goToRows(
                                track = sourcePages?.let { track.copy(albumId = it.albumId, album = it.albumTitle) } ?: track,
                                artists = artists,
                                avatars = artists.mapNotNull { avatars[it.id] },
                                onOpenArtists = { page = SongMenuPage.Artists },
                                onDismiss = close,
                            ),
                    )
                }
                QuickActionsGroup(
                    title = stringResource(R.string.recommendations_header),
                    rows = feedbackRows(track, viewModel, quickActions, close),
                )
                // Fork: a device file's own rows, only when the library handed them over.
                QuickActionsGroup(
                    title = null,
                    rows =
                        songFileActionRows(
                            bundle = fileActions,
                            visibility =
                                songFileActionVisibility(
                                    isLocal = LocalMediaIds.isLocal(track.videoId),
                                    bundle = fileActions,
                                ),
                            sheet = sheet,
                        ),
                )
                QuickActionsGroup(
                    title = stringResource(R.string.more_header),
                    rows =
                        buildList {
                            onArtworkClick?.let { open ->
                                add(
                                    QuickActionRow("artwork") { shape ->
                                        FlowNavRow(
                                            title = stringResource(R.string.artwork_sheet_title),
                                            supportingText = stringResource(R.string.artwork_sheet_menu_summary),
                                            leadingIcon = Icons.Outlined.Palette,
                                            onClick = {
                                                close()
                                                open()
                                            },
                                            shape = shape,
                                        )
                                    },
                                )
                            }
                            add(
                                QuickActionRow("details") { shape ->
                                    FlowNavRow(
                                        title = stringResource(R.string.details_metadata),
                                        leadingIcon = Icons.Outlined.Info,
                                        onClick = { page = SongMenuPage.Details },
                                        shape = shape,
                                    )
                                },
                            )
                        },
                )
            }
        }
    }
}

/** What a song menu's download slot offers: nothing, a download, or removing the download. */
internal enum class DownloadSlotAction { Hidden, Download, RemoveDownload }

internal fun downloadSlotAction(
    canDownload: Boolean,
    isDownloaded: Boolean,
): DownloadSlotAction =
    when {
        !canDownload -> DownloadSlotAction.Hidden
        isDownloaded -> DownloadSlotAction.RemoveDownload
        else -> DownloadSlotAction.Download
    }

@Composable
private fun SongPrimaryActions(
    track: MusicTrack,
    viewModel: MusicPlayerViewModel,
    canDownload: Boolean,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val downloadedIds by remember(viewModel) {
        viewModel.uiState.map { it.downloadedTrackIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(emptySet())
    val isDownloaded = track.videoId in downloadedIds
    // This song's own like state: uiState.isLiked holds only the song that is playing.
    val liked by remember(track.videoId, viewModel) {
        viewModel.trackLikedState(track.videoId)
    }.collectAsStateWithLifecycle(false)
    val likeRow = songLikeRowState(liked)
    val slotAction = downloadSlotAction(canDownload, isDownloaded)
    val confirmDelete by viewModel.downloadsConfirmDelete.collectAsStateWithLifecycle()
    var confirmRemove by remember { mutableStateOf(false) }
    val shareSong = rememberSongShareAction()
    QuickActionsPrimaryGroup(
        listOfNotNull(
            QuickPrimaryAction(
                icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                label = stringResource(R.string.add_to_playlist),
                onClick = onSave,
            ),
            QuickPrimaryAction(
                icon = Icons.Outlined.FavoriteBorder,
                checkedIcon = Icons.Filled.Favorite,
                label = stringResource(likeRow.labelRes),
                checked = likeRow.liked,
                onClick = {
                    viewModel.toggleLike(track)
                    onDismiss()
                },
            ),
            // Fork: a file is on the phone already, and SoundCloud and Bandcamp songs only stream.
            QuickPrimaryAction(
                icon = Icons.Outlined.Download,
                checkedIcon = Icons.Filled.DownloadDone,
                label =
                    stringResource(
                        if (slotAction == DownloadSlotAction.RemoveDownload) R.string.remove_download else R.string.download,
                    ),
                checked = isDownloaded,
                onClick = {
                    when (slotAction) {
                        DownloadSlotAction.Download -> {
                            viewModel.downloadTrack(track)
                            onDismiss()
                        }

                        DownloadSlotAction.RemoveDownload -> {
                            if (confirmDelete) {
                                confirmRemove = true
                            } else {
                                viewModel.removeDownload(track)
                                onDismiss()
                            }
                        }

                        DownloadSlotAction.Hidden -> {
                            Unit
                        }
                    }
                },
            ).takeIf { slotAction != DownloadSlotAction.Hidden },
            QuickPrimaryAction(
                icon = Icons.Outlined.Share,
                label = stringResource(R.string.share),
                onClick = {
                    shareSong(track)
                    onDismiss()
                },
            ),
        ),
    )
    if (confirmRemove) {
        FlowAlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.delete_download_dialog_title)) },
            text = { Text(stringResource(R.string.delete_download_dialog_text, track.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        viewModel.removeDownload(track)
                        onDismiss()
                    },
                ) { Text(text = stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The rows only the player's own menu shows. */
private class PlayerRows(
    val onAudioEffectsClick: (() -> Unit)?,
    val onSleepTimerClick: (() -> Unit)?,
    val crossfadePause: CrossfadePauseRow?,
    val onCastClick: (() -> Unit)?,
)

@Composable
private fun playbackRows(
    track: MusicTrack,
    viewModel: MusicPlayerViewModel,
    quickActions: QuickActionsViewModel,
    player: PlayerRows,
    onDismiss: () -> Unit,
    onStation: () -> Unit,
): List<QuickActionRow> {
    val navigator = LocalMediaNavigator.current
    // Fork: listener-held soundtrack credits (ULTRA-060); display-only rows, no timing claimed.
    val soundtrackCredits by quickActions.creditsFor(track.videoId).collectAsStateWithLifecycle(emptyList())
    return buildList {
        if (viewModel.canStartRadio(track)) {
            // Fork: one Start radio. A tap plays this song's radio now; the dial picks what it starts from and how far it goes.
            add(
                QuickActionRow("radio") { shape ->
                    FlowNavRow(
                        title = stringResource(R.string.start_radio),
                        supportingText = stringResource(R.string.start_radio_desc),
                        leadingIcon = Icons.Outlined.Radio,
                        onClick = {
                            viewModel.startRadio(track)
                            onDismiss()
                        },
                        trailingContent = {
                            IconButton(onClick = onStation) {
                                Icon(Icons.Outlined.Tune, contentDescription = stringResource(R.string.radio_options))
                            }
                        },
                        shape = shape,
                    )
                },
            )
        }
        add(
            actionRow(
                "play_next",
                Icons.Outlined.QueuePlayNext,
                stringResource(R.string.play_next),
                stringResource(R.string.play_next_desc),
            ) {
                viewModel.playNext(track)
                onDismiss()
            },
        )
        add(
            actionRow(
                "add_to_queue",
                Icons.AutoMirrored.Outlined.PlaylistPlay,
                stringResource(R.string.add_to_queue),
                stringResource(R.string.add_to_queue_desc),
            ) {
                viewModel.addToQueue(track)
                onDismiss()
            },
        )
        radioCopyRow(track, viewModel, onDismiss)?.let(::add)
        soundtrackCredits.forEach { credit ->
            add(
                actionRow(
                    "soundtrack_${credit.filmTitle}",
                    Icons.Outlined.Movie,
                    stringResource(R.string.music_appears_in, credit.filmTitle),
                    stringResource(R.string.music_appears_in_desc),
                ) {
                    credit.filmVideoId?.let { navigator.openLink(YouTubeLink.Video(it, isMusic = false)) }
                    onDismiss()
                },
            )
        }
        if (!MusicIds.isOffYouTube(track.videoId)) {
            add(
                actionRow(
                    "watch_video",
                    Icons.Outlined.SmartDisplay,
                    stringResource(R.string.music_watch_video),
                    stringResource(R.string.music_watch_video_desc),
                ) {
                    quickActions.watchVideo(track) { navigator.openLink(YouTubeLink.Video(it, isMusic = false)) }
                    onDismiss()
                },
            )
        }
        player.onCastClick?.let { open ->
            add(
                actionRow("cast", Icons.Outlined.Cast, stringResource(R.string.cast_to_tv), stringResource(R.string.cast_to_tv_desc)) {
                    open()
                    onDismiss()
                },
            )
        }
        player.onAudioEffectsClick?.let { open ->
            add(
                actionRow("audio_effects", Icons.Outlined.GraphicEq, stringResource(R.string.audio_effects)) {
                    open()
                    onDismiss()
                },
            )
        }
        player.onSleepTimerClick?.let { open ->
            add(
                actionRow("sleep_timer", Icons.Outlined.Bedtime, stringResource(R.string.sleep_timer)) {
                    open()
                    onDismiss()
                },
            )
        }
        player.crossfadePause?.let { row ->
            add(
                if (row.paused) {
                    actionRow("crossfade_pause", Icons.Outlined.JoinInner, stringResource(R.string.crossfade_resume)) {
                        row.onToggle()
                        onDismiss()
                    }
                } else {
                    actionRow(
                        "crossfade_pause",
                        Icons.Outlined.JoinInner,
                        stringResource(R.string.crossfade_pause),
                        stringResource(R.string.crossfade_pause_desc),
                    ) {
                        row.onToggle()
                        onDismiss()
                    }
                },
            )
        }
    }
}

/** The artist, avatars stacked like a collaboration card when there are several, then the album. */
@Composable
private fun goToRows(
    track: MusicTrack,
    artists: List<MusicArtist>,
    avatars: List<String>,
    onOpenArtists: () -> Unit,
    onDismiss: () -> Unit,
): List<QuickActionRow> {
    val navigator = LocalMediaNavigator.current
    val ringColor = MaterialTheme.colorScheme.surfaceContainerHigh
    return buildList {
        if (artists.isNotEmpty()) {
            val several = artists.size > 1
            add(
                QuickActionRow("artist") { shape ->
                    FlowNavRow(
                        title = if (several) artists.joinToString { it.name } else artists.first().name.ifBlank { track.artist },
                        onClick = {
                            if (several) {
                                onOpenArtists()
                            } else {
                                navigator.openArtist(artists.first().id.orEmpty())
                                onDismiss()
                            }
                        },
                        shape = shape,
                        showChevron = several,
                        leadingContent = {
                            ChannelAvatarStack(
                                urls = avatars,
                                contentDescription = null,
                                avatarSize = QuickActionsDefaults.AvatarSize,
                                ringColor = ringColor,
                            )
                        },
                    )
                },
            )
        }
        val albumId = track.albumId
        if (!albumId.isNullOrBlank()) {
            add(
                actionRow("album", Icons.Outlined.Album, track.album.ifBlank { stringResource(R.string.view_album) }) {
                    navigator.openAlbum(albumId)
                    onDismiss()
                },
            )
        }
    }
}
