package io.github.aedev.flow.ui.screens.music

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.music.header.MusicSectionHeader
import io.github.aedev.flow.ui.components.music.section.MusicShelfContentType
import io.github.aedev.flow.ui.components.music.section.MusicTrackCardShelf

/**
 * The search results that lead the list: the device's matching songs, and the song a pasted
 * SoundCloud or Bandcamp link names. A song from search plays alone, as YouTube's results do, so
 * the radio carries on from it.
 */
internal fun LazyListScope.sourcesLeadResults(
    results: MusicSourcesResults,
    onPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    if (results.device.isNotEmpty()) {
        item(key = "sources_device", contentType = MusicShelfContentType.TrackCards) {
            val name = stringResource(R.string.music_source_on_device)
            MusicTrackCardShelf(
                title = name,
                tracks = results.device,
                keyNamespace = "sources_device",
                onTrackClick = { onPlay(it, listOf(it), name) },
                onTrackMenu = onTrackMenu,
            )
        }
    }
    if (results.aboutIt.isNotEmpty()) {
        item(key = "sources_meaning", contentType = MusicShelfContentType.TrackCards) {
            val name = stringResource(R.string.meaning_search_title)
            MusicTrackCardShelf(
                title = name,
                tracks = results.aboutIt,
                keyNamespace = "sources_meaning",
                onTrackClick = { onPlay(it, listOf(it), name) },
                onTrackMenu = onTrackMenu,
            )
        }
    }
    if (results.isLink) webShelves(results, onPlay, onTrackMenu)
}

/** SoundCloud's and Bandcamp's answers to a typed search; a pasted link's answer leads the list instead. */
internal fun LazyListScope.sourcesWebResults(
    results: MusicSourcesResults,
    onPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    if (!results.isLink) webShelves(results, onPlay, onTrackMenu)
}

private fun LazyListScope.webShelves(
    results: MusicSourcesResults,
    onPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    webShelf("sources_soundcloud", R.string.web_music_soundcloud, results.soundCloud, onPlay, onTrackMenu)
    webShelf("sources_bandcamp", R.string.web_music_bandcamp, results.bandcamp, onPlay, onTrackMenu)
}

/** One web source: its songs, or a line saying it is still looking or could not be reached. */
private fun LazyListScope.webShelf(
    key: String,
    @StringRes nameRes: Int,
    result: WebSourceResult,
    onPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    when (result) {
        WebSourceResult.Idle -> {
            Unit
        }

        WebSourceResult.Loading, WebSourceResult.Failed -> {
            item(key = key, contentType = MusicShelfContentType.ChipStatus) {
                val name = stringResource(nameRes)
                val status =
                    if (result == WebSourceResult.Loading) {
                        stringResource(R.string.web_music_searching)
                    } else {
                        stringResource(R.string.web_music_failed, name)
                    }
                MusicSectionHeader(title = name, subtitle = status)
            }
        }

        is WebSourceResult.Songs -> {
            if (result.songs.isEmpty()) return
            item(key = key, contentType = MusicShelfContentType.TrackCards) {
                val name = stringResource(nameRes)
                MusicTrackCardShelf(
                    title = name,
                    tracks = result.songs,
                    keyNamespace = key,
                    onTrackClick = { onPlay(it, listOf(it), name) },
                    onTrackMenu = onTrackMenu,
                )
            }
        }
    }
}
