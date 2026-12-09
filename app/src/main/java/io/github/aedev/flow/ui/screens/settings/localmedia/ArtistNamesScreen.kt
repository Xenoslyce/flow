package io.github.aedev.flow.ui.screens.settings.localmedia

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalArtistSource
import io.github.aedev.flow.data.localmedia.LocalNameChoice
import io.github.aedev.flow.ui.components.settings.SettingsPage
import io.github.aedev.flow.ui.components.settings.info
import io.github.aedev.flow.ui.components.settings.notice
import io.github.aedev.flow.ui.components.shared.FlowNavRow

/** One listed artist as the page shows it: the proposed spelling, every spelling seen, and the two choices. */
private data class ArtistNameRow(
    val choice: LocalNameChoice,
    val spellings: String,
    val accept: String,
)

/**
 * The artist names page: how many songs got their artist from each kind of source, then every
 * artist whose rows disagree, grouped by where the proposed spelling came from. It is read-only
 * apart from pinning one artist's spelling or setting it aside; files are never written.
 */
@Composable
internal fun ArtistNamesScreen(
    onBack: (() -> Unit)?,
    highlight: String?,
    viewModel: ArtistNamesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val separator = " ${stringResource(R.string.metadata_separator)} "
    val sources =
        state.sourceCounts.entries
            .sortedBy { it.key?.ordinal ?: Int.MAX_VALUE }
            .map { (source, count) ->
                Triple(
                    source?.name ?: NO_SOURCE,
                    stringResource(source?.sourceTitle ?: R.string.local_names_no_artist),
                    pluralStringResource(R.plurals.local_names_songs, count, count),
                )
            }
    val multiCreditTitle = stringResource(R.string.local_names_multi_credit)
    val multiCredit = pluralStringResource(R.plurals.local_names_songs, state.multiCreditSongs, state.multiCreditSongs)
    val joinedTitle = stringResource(R.string.local_names_joined)
    val joined = pluralStringResource(R.plurals.local_names_songs, state.joinedAlbumSongs, state.joinedAlbumSongs)
    val leave = stringResource(R.string.local_names_leave)
    val rows =
        state.conflicts.map { choice ->
            val songs = state.songCounts[choice.key] ?: 0
            val spellings =
                choice.candidates.map { candidate ->
                    listOf(
                        candidate.name,
                        stringResource(candidate.source.detailLabel),
                        pluralStringResource(R.plurals.local_names_songs, candidate.rows, candidate.rows),
                    ).joinToString(separator)
                }
            ArtistNameRow(choice, spellings.joinToString("\n"), pluralStringResource(R.plurals.local_names_accept, songs, songs))
        }

    SettingsPage(
        title = stringResource(R.string.settings_artist_names_title),
        onBack = onBack,
        highlight = highlight,
    ) {
        notice(key = "artist_names.intro", text = { stringResource(R.string.local_names_intro) })
        group(key = "artist_names.sources", header = R.string.local_names_sources_header) {
            sources.forEach { (key, title, value) -> info(key = "artist_names.source.$key", title = title, value = value) }
            if (state.multiCreditSongs > 0) info(key = "artist_names.multi_credit", title = multiCreditTitle, value = multiCredit)
            if (state.joinedAlbumSongs > 0) info(key = "artist_names.joined", title = joinedTitle, value = joined)
        }
        if (!state.loading && rows.isEmpty()) {
            notice(key = "artist_names.none", text = { stringResource(R.string.local_names_none) })
        }
        rows.groupBy { it.choice.source }.forEach { (source, entries) ->
            group(key = "artist_names.conflicts.${source.name}", header = source.sourceTitle) {
                entries.forEach { entry ->
                    val key = entry.choice.key
                    info(key = "artist_names.name.$key", title = entry.choice.name, value = entry.spellings, icon = Icons.Outlined.Person)
                    row("artist_names.accept.$key") { shape ->
                        FlowNavRow(
                            title = entry.accept,
                            onClick = { viewModel.accept(entry.choice) },
                            showChevron = false,
                            leadingIcon = Icons.Outlined.Check,
                            shape = shape,
                        )
                    }
                    row("artist_names.leave.$key") { shape ->
                        FlowNavRow(title = leave, onClick = { viewModel.leave(entry.choice) }, showChevron = false, shape = shape)
                    }
                }
            }
        }
    }
}

private const val NO_SOURCE = "none"

/** The page's name for each kind of source, as a heading or a count's title. */
internal val LocalArtistSource.sourceTitle: Int
    get() =
        when (this) {
            LocalArtistSource.ALBUM_ARTIST -> R.string.local_source_album_artist
            LocalArtistSource.CREDITS -> R.string.local_source_credits
            LocalArtistSource.TAG -> R.string.local_source_tag
            LocalArtistSource.ARTIST_CHANNEL -> R.string.local_source_artist_channel
            LocalArtistSource.CHANNEL -> R.string.local_source_channel
        }

/** How one row says where its artist came from, after the word Artist. */
internal val LocalArtistSource.detailLabel: Int
    get() =
        when (this) {
            LocalArtistSource.ALBUM_ARTIST -> R.string.local_detail_from_album_artist
            LocalArtistSource.CREDITS -> R.string.local_detail_from_credits
            LocalArtistSource.TAG -> R.string.local_detail_from_tag
            LocalArtistSource.ARTIST_CHANNEL -> R.string.local_detail_from_artist_channel
            LocalArtistSource.CHANNEL -> R.string.local_detail_from_channel
        }
