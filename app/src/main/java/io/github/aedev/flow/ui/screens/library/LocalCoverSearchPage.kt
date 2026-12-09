package io.github.aedev.flow.ui.screens.library

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.AUDIO_MEDIA_PATH
import io.github.aedev.flow.data.localmedia.LOCAL_ARTWORK_KEY_PREFIX
import io.github.aedev.flow.data.localmedia.LocalArtworkFetcher
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.covers.CoverArtClient
import io.github.aedev.flow.data.localmedia.covers.CoverCandidate
import io.github.aedev.flow.data.localmedia.covers.PickedCovers
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsDefaults
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsPageHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private val PagePadding = 16.dp
private val PageSpacing = 12.dp
private val LoadingHeight = 96.dp
private val ResultPadding = 8.dp

/** Fork: what the cover search page shows; [results] is null until a search has run. */
data class LocalCoverSearchState(
    val searching: Boolean = false,
    val results: List<CoverCandidate>? = null,
    val searchFailed: Boolean = false,
    val savingId: String? = null,
    val saveFailed: Boolean = false,
    val hasPick: Boolean = false,
    val done: Boolean = false,
)

@HiltViewModel
class LocalCoverSearchViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val client: CoverArtClient,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(LocalCoverSearchState())
        val state: StateFlow<LocalCoverSearchState> = mutableState.asStateFlow()
        private var searchJob: Job? = null

        fun load(item: LocalMediaItem) {
            viewModelScope.launch {
                val hasPick = withContext(Dispatchers.IO) { PickedCovers.has(context, item) }
                mutableState.update { it.copy(hasPick = hasPick, done = false) }
            }
        }

        /** The page closes once a cover is kept or removed; the next visit starts open again. */
        fun doneShown() = mutableState.update { it.copy(done = false) }

        fun search(
            artist: String,
            album: String,
            title: String,
        ) {
            searchJob?.cancel()
            searchJob =
                viewModelScope.launch {
                    mutableState.update { it.copy(searching = true, searchFailed = false, saveFailed = false) }
                    val found = runCatching { client.search(artist.trim(), album.trim(), title.trim()) }
                    mutableState.update {
                        it.copy(searching = false, results = found.getOrNull() ?: it.results, searchFailed = found.isFailure)
                    }
                }
        }

        fun pick(
            item: LocalMediaItem,
            candidate: CoverCandidate,
            wholeAlbum: Boolean,
        ) {
            if (mutableState.value.savingId != null) return
            viewModelScope.launch {
                mutableState.update { it.copy(savingId = candidate.releaseGroupId, saveFailed = false) }
                val saved =
                    runCatching {
                        val cover = client.download(candidate) ?: return@runCatching false
                        withContext(Dispatchers.IO) { PickedCovers.save(context, item, wholeAlbum, cover) }
                        true
                    }.getOrDefault(false)
                if (saved) forgetShownArtwork()
                mutableState.update { it.copy(savingId = null, saveFailed = !saved, done = saved) }
            }
        }

        fun remove(item: LocalMediaItem) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { PickedCovers.remove(context, item) }
                forgetShownArtwork()
                mutableState.update { it.copy(hasPick = false, done = true) }
            }
        }

        /** Songs' artwork is drawn from memory once loaded; dropping it makes every song look again. */
        private fun forgetShownArtwork() {
            LocalArtworkFetcher.forgetMisses()
            val cache = SingletonImageLoader.get(context).memoryCache ?: return
            cache.keys
                .filter {
                    (it.key.startsWith("content://media/") && AUDIO_MEDIA_PATH in it.key) ||
                        it.key.startsWith(LOCAL_ARTWORK_KEY_PREFIX)
                }.forEach(cache::remove)
        }
    }

/**
 * Fork: searches MusicBrainz for the song's album and keeps the cover the user taps, for the song
 * alone or its whole album. Nothing goes out until Search is pressed, and the file isn't touched.
 */
@Composable
internal fun LocalCoverSearchPage(
    item: LocalMediaItem,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val viewModel: LocalCoverSearchViewModel = hiltViewModel(key = "local_cover_${item.id}")
    val state by viewModel.state.collectAsStateWithLifecycle()
    var artist by rememberSaveable(item.id) { mutableStateOf(item.artist) }
    var album by rememberSaveable(item.id) { mutableStateOf(item.album) }
    var title by rememberSaveable(item.id) { mutableStateOf(item.title) }
    var wholeAlbum by rememberSaveable(item.id) { mutableStateOf(item.album.isNotBlank()) }
    LaunchedEffect(item.id) { viewModel.load(item) }
    LaunchedEffect(state.done) {
        if (state.done) {
            viewModel.doneShown()
            onClose()
        }
    }
    val runSearch = { viewModel.search(artist, album, title) }

    QuickActionsPageHeader(title = stringResource(R.string.local_cover_title), onBack = onBack, onClose = onClose)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PagePadding),
        verticalArrangement = Arrangement.spacedBy(PageSpacing),
    ) {
        CoverSearchField(artist, { artist = it }, R.string.artist_label, runSearch)
        CoverSearchField(album, { album = it }, R.string.album_label, runSearch)
        CoverSearchField(title, { title = it }, R.string.title_label, runSearch)
        Button(
            onClick = runSearch,
            enabled = !state.searching && (album.isNotBlank() || title.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.search)) }
        CoverScopeRow(wholeAlbum = wholeAlbum, onChange = { wholeAlbum = it })
        Text(
            stringResource(R.string.local_cover_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.hasPick) {
            TextButton(onClick = { viewModel.remove(item) }) { Text(stringResource(R.string.local_cover_remove)) }
        }
        CoverSearchResults(state, onPick = { viewModel.pick(item, it, wholeAlbum) })
    }
}

@Composable
private fun CoverSearchField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    onSearch: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CoverScopeRow(
    wholeAlbum: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val options = listOf(false to R.string.local_cover_scope_song, true to R.string.local_cover_scope_album)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = wholeAlbum == value,
                onClick = { onChange(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
            ) { Text(stringResource(label)) }
        }
    }
}

@Composable
private fun CoverSearchResults(
    state: LocalCoverSearchState,
    onPick: (CoverCandidate) -> Unit,
) {
    when {
        state.searching -> FlowLoadingIndicator(modifier = Modifier.fillMaxWidth().height(LoadingHeight))
        state.searchFailed -> CoverMessage(R.string.local_cover_search_failed)
        state.results?.isEmpty() == true -> CoverMessage(R.string.local_cover_empty)
    }
    if (state.saveFailed) CoverMessage(R.string.local_cover_save_failed)
    val results = state.results.orEmpty()
    if (state.searching || results.isEmpty()) return
    Text(stringResource(R.string.local_cover_pick_hint), style = MaterialTheme.typography.labelLarge)
    results.forEach { candidate ->
        CoverResultRow(
            candidate = candidate,
            saving = state.savingId == candidate.releaseGroupId,
            enabled = state.savingId == null,
            onClick = { onPick(candidate) },
        )
    }
}

@Composable
private fun CoverResultRow(
    candidate: CoverCandidate,
    saving: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(vertical = ResultPadding),
        horizontalArrangement = Arrangement.spacedBy(PageSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkThumbnail(
            thumbnailUrl = candidate.thumbnailUrl,
            size = QuickActionsDefaults.SquareArtworkSize,
            placeholder = Icons.Outlined.Album,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(candidate.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val details = listOf(candidate.artist, candidate.year, candidate.type).filter(String::isNotBlank)
            Text(
                if (saving) {
                    stringResource(
                        R.string.local_cover_saving,
                    )
                } else {
                    details.joinToString(" ${stringResource(R.string.metadata_separator)} ")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CoverMessage(
    @StringRes text: Int,
) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
