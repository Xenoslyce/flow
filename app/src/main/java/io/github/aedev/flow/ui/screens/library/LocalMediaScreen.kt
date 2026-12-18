package io.github.aedev.flow.ui.screens.library

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QueuePlayNext
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.localmedia.toVideo
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.layout.navigation.FlowTab
import io.github.aedev.flow.ui.components.library.LibraryKindHeader
import io.github.aedev.flow.ui.components.library.LibrarySelection
import io.github.aedev.flow.ui.components.music.sheet.LocalMusicMenus
import io.github.aedev.flow.ui.components.music.sheet.SongFileActions
import io.github.aedev.flow.ui.components.shared.FlowErrorState
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator
import io.github.aedev.flow.ui.components.shared.FlowSelectionAction
import io.github.aedev.flow.ui.components.shared.FlowSelectionToolbar
import io.github.aedev.flow.ui.components.shared.FlowSidePanes
import io.github.aedev.flow.ui.components.shared.MediaKind
import io.github.aedev.flow.ui.components.shared.dismissKeyboardOnPress
import io.github.aedev.flow.ui.components.shared.flowGridColumns
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsSheet
import io.github.aedev.flow.ui.components.shared.quickactions.sharedQuickActionsViewModel
import io.github.aedev.flow.ui.components.shared.rememberFlowPaneState
import io.github.aedev.flow.ui.screens.music.sharedMusicPlayerViewModel

private val FolderPaneWidth = 360.dp

@Composable
fun LocalMediaScreen(
    onBackClick: (() -> Unit)?,
    initialKind: MediaKind = MediaKind.Videos,
    onPlayVideos: (items: List<LocalMediaItem>, startIndex: Int, shuffle: Boolean) -> Unit,
    onPlayMusic: (tracks: List<MusicTrack>, startIndex: Int, shuffle: Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the download repair page, from the banner and the empty music list. */
    onOpenTagRepair: () -> Unit = {},
    /** Opens an artist at its own page; null keeps the browser's own artist pane. */
    onOpenArtistPage: ((String) -> Unit)? = null,
    /** Opens an album at its own page; null keeps the browser's own album pane. */
    onOpenAlbumPage: ((String) -> Unit)? = null,
    viewModel: LocalMediaViewModel = hiltViewModel(),
) {
    val builtState by viewModel.uiState.collectAsStateWithLifecycle()
    val chosen by viewModel.chosen.collectAsStateWithLifecycle()
    val state = remember(builtState, chosen) { builtState.withMusicQuery(chosen) }
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val search by viewModel.searchState.collectAsStateWithLifecycle()
    val untaggedDownloads by viewModel.untaggedDownloads.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val quickActions = sharedQuickActionsViewModel()
    val musicPlayer = sharedMusicPlayerViewModel()
    val musicMenus = LocalMusicMenus.current
    val isVideos = state.selection.kind == MediaKind.Videos
    LaunchedEffect(initialKind) {
        if (initialKind == MediaKind.Music && state.selection.kind != MediaKind.Music) viewModel.showMusic()
    }

    var accessCheck by remember { mutableIntStateOf(0) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val videoAccess = remember(accessCheck) { context.videoAccess() }
    val musicAccess = remember(accessCheck) { context.musicAccess() }
    val access = if (isVideos) videoAccess else musicAccess
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            askedOnce = true
            accessCheck++
            viewModel.refresh()
        }
    val askForAccess = { permissionLauncher.launch(localMediaPermissions()) }
    LaunchedEffect(Unit) { if (videoAccess == MediaAccess.NONE && musicAccess == MediaAccess.NONE && !askedOnce) askForAccess() }
    // Access granted in app settings arrives while this screen is paused; look again on return.
    LifecycleResumeEffect(Unit) {
        val before = context.videoAccess() to context.musicAccess()
        if (before != (videoAccess to musicAccess)) {
            accessCheck++
            viewModel.refresh()
        }
        onPauseOrDispose {}
    }

    var menuItem by remember { mutableStateOf<LocalMediaItem?>(null) }
    var coverItem by remember { mutableStateOf<LocalMediaItem?>(null) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable(stateSaver = LocalSelectionIdsSaver) { mutableStateOf<Set<String>>(emptySet()) }
    val exitSelection = {
        selectionMode = false
        selectedIds = emptySet()
    }
    val deleteFiles = rememberLocalFileDelete(quickActions, onDeleted = exitSelection)
    val shareFiles = { items: List<LocalMediaItem> -> context.shareLocalFiles(items) }
    val fileActions =
        LocalFileActions(
            onToggleLike = { viewModel.toggleLike(it.mediaId) },
            isLiked = { state.musicEntries.firstOrNull { entry -> entry.localItem?.mediaId == it.mediaId }?.liked == true },
            onPlayNext = { if (it.isVideo) quickActions.playVideoNext(it.toVideo()) else musicPlayer.playNext(it.toMusicTrack()) },
            onAddToQueue = { if (it.isVideo) quickActions.addVideoToQueue(it.toVideo()) else musicPlayer.addToQueue(it.toMusicTrack()) },
            onStartRadio = { if (!it.isVideo) musicPlayer.startRadio(it.toMusicTrack()) },
            onShare = shareFiles,
            onHideFolder = { item ->
                viewModel.hideFolder(item.folderId)
                quickActions.announce(context.getString(R.string.local_folder_hidden, item.folderName))
            },
            onDelete = deleteFiles,
            deleteMovesToTrash = deleteMovesToTrash,
        )

    val openFolder = state.openFolder
    val openMusicDetail = state.openArtist?.name ?: state.openAlbum?.title ?: state.openGenre?.name
    val closeMusicDetail = {
        viewModel.openArtist(null)
        viewModel.openAlbum(null)
        viewModel.openGenre(null)
    }
    BackHandler(enabled = selectionMode || openFolder != null || openMusicDetail != null) {
        when {
            selectionMode -> exitSelection()
            openFolder != null -> viewModel.openFolder(null)
            else -> closeMusicDetail()
        }
    }

    val panes = rememberFlowPaneState()
    val twoPaneFolders = state.selection.view == LocalView.FOLDERS && panes.showsSidePane
    val searching =
        state.selection.filters.query
            .isNotBlank()
    // Beside the folder pane a search covers every folder, not the one opened for the viewer.
    LaunchedEffect(twoPaneFolders, state.folders, searching) {
        when {
            !twoPaneFolders -> Unit
            searching -> if (openFolder != null) viewModel.openFolder(null)
            openFolder == null -> state.folders.firstOrNull()?.let { viewModel.openFolder(it.id) }
        }
    }
    val wideWindow = flowGridColumns(compact = 1, medium = 2, expanded = 2) > 1
    val asGrid = isVideos && (state.settings.videosAsGrid ?: wideWindow)
    val currentIds = if (isVideos) state.items.map { it.mediaId } else state.musicEntries.map { it.id }
    val effectiveSelectedIds = prunedSelection(selectedIds, currentIds)
    val effectiveCount = effectiveSelectedIds.size
    val selectedMusic = selectedMusicEntries(state.musicEntries, effectiveSelectedIds)
    val selectedFiles =
        if (isVideos) {
            selectedVideoFiles(state.items, effectiveSelectedIds)
        } else {
            selectedDeviceFiles(state.musicEntries, effectiveSelectedIds)
        }
    val selection =
        LibrarySelection(selectionMode, effectiveSelectedIds) { id ->
            selectedIds =
                if (id in selectedIds) selectedIds - id else selectedIds + id
        }
    val contentActions =
        LocalContentActions(
            onPlay = { items, index, shuffle -> onPlayVideos(items, index, shuffle) },
            onPlayMusic = { entries, index, shuffle -> onPlayMusic(entries.map { it.track }, index, shuffle) },
            onPlayLocalSongs = { songs, index, shuffle ->
                onPlayMusic(songs.map(LocalSong::track), index, shuffle)
            },
            onToggleLike = viewModel::toggleLike,
            onLongClick = { menuItem = it },
            onOpenFolder = viewModel::openFolder,
            onOpenArtist = onOpenArtistPage ?: viewModel::openArtist,
            onOpenAlbum = onOpenAlbumPage ?: viewModel::openAlbum,
            onOpenGenre = viewModel::openGenre,
            onManageHidden = onOpenSettings,
            onOpenTagRepair = onOpenTagRepair,
            onLongClickDownload = { track ->
                val file = state.musicEntries.firstOrNull { it.track.videoId == track.videoId }?.localItem
                musicMenus.openSongWithFileActions(
                    track,
                    file?.let { item ->
                        SongFileActions(
                            folderName = item.folderName,
                            onHideFolder = {
                                viewModel.hideFolder(item.folderId)
                                quickActions.announce(context.getString(R.string.local_folder_hidden, item.folderName))
                            },
                            onDelete = { deleteFiles(listOf(item)) },
                            onFindCover = { coverItem = item },
                            deleteMovesToTrash = deleteMovesToTrash,
                        )
                    },
                )
            },
        )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            LocalMediaTopBar(
                title =
                    when {
                        selectionMode -> pluralStringResource(R.plurals.selected_count_template, effectiveCount, effectiveCount)
                        openMusicDetail != null -> openMusicDetail
                        openFolder != null && !twoPaneFolders -> openFolder.name
                        else -> stringResource(R.string.local_media_title)
                    },
                onBack =
                    when {
                        selectionMode -> exitSelection
                        openMusicDetail != null -> closeMusicDetail
                        openFolder != null && !twoPaneFolders -> ({ viewModel.openFolder(null) })
                        else -> onBackClick
                    },
                selectionMode = selectionMode,
                canSelect = canEnterSelection(state, hasAccess = access != MediaAccess.NONE),
                showGridToggle = isVideos && access != MediaAccess.NONE,
                asGrid = asGrid,
                onSelect = { selectionMode = true },
                onSelectAll = {
                    val shown =
                        if (isVideos) {
                            state.items.mapTo(HashSet()) { it.mediaId }
                        } else {
                            state.musicEntries.mapTo(HashSet()) { it.id }
                        }
                    selectedIds = if (selectedIds.containsAll(shown)) emptySet() else shown
                },
                onToggleGrid = { viewModel.setVideosAsGrid(!asGrid) },
                onOpenSettings = onOpenSettings,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                LibraryKindHeader(
                    query = chosen.filters.query,
                    onQueryChange = { query -> viewModel.updateFilters { it.copy(query = query) } },
                    placeholder = stringResource(R.string.local_search_hint),
                    selectedKind = state.selection.kind,
                    onKindSelected = {
                        exitSelection()
                        viewModel.selectKind(it)
                    },
                )
                if (access != MediaAccess.NONE) {
                    val musicFolder = state.openFolder != null && !isVideos
                    LocalMediaFilterBar(
                        isVideos = isVideos,
                        view = state.selection.view,
                        filters = state.selection.filters.forFolder(musicFolder),
                        onViewChange = viewModel::selectView,
                        onFiltersChange = viewModel::updateFilters,
                        modifier = Modifier.padding(bottom = 4.dp),
                        defaultSort = defaultSortFor(musicFolder),
                        musicSource = state.selection.musicSource,
                        onMusicSourceChange = {
                            exitSelection()
                            viewModel.selectMusicSource(it)
                        },
                    )
                }
                Crossfade(
                    targetState = state.selection.kind,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "local_kind",
                    modifier = Modifier.weight(1f).dismissKeyboardOnPress { focusManager.clearFocus() },
                ) {
                    when {
                        access == MediaAccess.NONE -> {
                            val activity = context as? Activity
                            LocalMediaPermissionState(
                                canAsk = !askedOnce || activity?.canStillAsk() == true,
                                onGrant = askForAccess,
                                onOpenSettings = context::openAppPermissionSettings,
                            )
                        }

                        state.isLoading -> {
                            FlowLoadingIndicator()
                        }

                        state.failed -> {
                            FlowErrorState(error = stringResource(R.string.local_load_failed), onRetry = viewModel::refresh)
                        }

                        else -> {
                            val banner: (@Composable () -> Unit)? =
                                when {
                                    isVideos && access == MediaAccess.PARTIAL -> {
                                        ({ PartialAccessBanner(onManage = askForAccess) })
                                    }

                                    !isVideos && untaggedDownloads > 0 -> {
                                        (
                                            {
                                                RepairDownloadsBanner(
                                                    count = untaggedDownloads,
                                                    onReview = onOpenTagRepair,
                                                    onDismiss = viewModel::dismissRepairBanner,
                                                )
                                            }
                                        )
                                    }

                                    else -> {
                                        null
                                    }
                                }
                            val content: @Composable () -> Unit = {
                                LocalMediaContent(
                                    state = state,
                                    showFolders = state.listsFolders && !twoPaneFolders,
                                    asGrid = asGrid,
                                    selection = selection,
                                    actions = contentActions,
                                    isRefreshing = isRefreshing,
                                    onRefresh = viewModel::refresh,
                                    banner = banner,
                                    scrollToTopRoute = if (onBackClick == null) FlowTab.LocalMedia.route else null,
                                    search = search,
                                )
                            }
                            if (twoPaneFolders) {
                                FlowSidePanes(
                                    panes = panes,
                                    sidePaneWidth = FolderPaneWidth,
                                    sidePane = { LocalFolderList(state, isVideos, onOpenFolder = viewModel::openFolder) },
                                    mainPane = content,
                                )
                            } else {
                                content()
                            }
                        }
                    }
                }
            }
            FlowSelectionToolbar(
                visible = selectionMode && effectiveSelectedIds.isNotEmpty(),
                summary = pluralStringResource(R.plurals.selected_count_template, effectiveCount, effectiveCount),
                actions =
                    buildList {
                        add(
                            FlowSelectionAction(Icons.Outlined.PlayArrow, stringResource(R.string.play)) {
                                if (isVideos) {
                                    onPlayVideos(selectedFiles, 0, false)
                                } else {
                                    onPlayMusic(selectedMusic.map { it.track }, 0, false)
                                }
                                exitSelection()
                            },
                        )
                        add(
                            FlowSelectionAction(Icons.Outlined.QueuePlayNext, stringResource(R.string.add_to_queue)) {
                                if (isVideos) {
                                    selectedFiles.forEach(fileActions.onAddToQueue)
                                } else {
                                    selectedMusic.forEach { musicPlayer.addToQueue(it.track) }
                                }
                                exitSelection()
                            },
                        )
                        if (selectedFiles.isNotEmpty()) {
                            add(
                                FlowSelectionAction(Icons.Outlined.Share, stringResource(R.string.share)) {
                                    shareFiles(selectedFiles)
                                },
                            )
                            add(
                                FlowSelectionAction(Icons.Outlined.Delete, stringResource(R.string.action_delete)) {
                                    deleteFiles(selectedFiles)
                                },
                            )
                        }
                    },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    menuItem?.let { item -> LocalFileMenu(item = item, actions = fileActions, onDismiss = { menuItem = null }) }

    // The song sheet's Find cover lands here, on the same page the file menu opens.
    coverItem?.let { item ->
        QuickActionsSheet(onDismiss = { coverItem = null }) { sheet ->
            LocalCoverSearchPage(item = item, onBack = { coverItem = null }, onClose = sheet::close)
        }
    }
}

private val LocalSelectionIdsSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })
