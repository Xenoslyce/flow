package io.github.aedev.flow.ui.components.music.sheet

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Link
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.LocalSongOrigin
import io.github.aedev.flow.data.localmedia.LocalSongOrigins
import io.github.aedev.flow.data.localmedia.MediaFileFormat
import io.github.aedev.flow.data.localmedia.localSongMetadata
import io.github.aedev.flow.data.localmedia.mediaStoreDataPath
import io.github.aedev.flow.data.localmedia.readMediaFileFormat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.player.webmusic.WebMusicStreams
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.quickactions.MediaDetailRows
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsGroup
import io.github.aedev.flow.ui.components.shared.shareMediaFiles
import io.github.aedev.flow.ui.screens.settings.localmedia.detailLabel
import io.github.aedev.flow.utils.formatDuration
import io.github.aedev.flow.utils.formatDurationMillis
import io.github.aedev.flow.utils.formatYouTubeRelativeTime
import io.github.aedev.flow.utils.shareLink
import io.github.aedev.flow.utils.youtubeMusicWatchUrl
import io.github.aedev.flow.utils.youtubeWatchUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

private const val LIBRARY_WAIT_MS = 10_000L
private const val AUDIO_TYPE = "audio/*"

/**
 * Fork: everything known about a song that is not a YouTube song, a file on the device or a
 * SoundCloud or Bandcamp song. [file] and its [path] and [format] are set for a file; [opened] and
 * [problem] say what the player last opened for a web song and what last stopped it.
 */
@Immutable
data class SongSourceFacts(
    val file: LocalMediaItem? = null,
    val path: String? = null,
    val format: MediaFileFormat = MediaFileFormat(),
    val origin: LocalSongOrigin = LocalSongOrigin.UNKNOWN,
    val opened: String? = null,
    val problem: String? = null,
)

/** Reads a [SongSourceFacts] for one song when its Details page opens. */
@HiltViewModel
class SongSourceDetailsViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LocalMediaRepository,
        private val origins: LocalSongOrigins,
        private val streams: WebMusicStreams,
    ) : ViewModel() {
        suspend fun facts(id: String): SongSourceFacts {
            if (ExternalMusicIds.isExternal(
                    id,
                )
            ) {
                return SongSourceFacts(opened = streams.openedAddress(id), problem = streams.lastProblem(id))
            }
            val mediaStoreId = LocalMediaIds.mediaStoreId(id) ?: return SongSourceFacts()
            val uri = LocalMediaIds.audioUri(id) ?: return SongSourceFacts()
            val file = withTimeoutOrNull(LIBRARY_WAIT_MS) { library.library.first() }?.music?.firstOrNull { it.id == mediaStoreId }
            val path = withContext(Dispatchers.IO) { context.mediaStoreDataPath(uri) }
            return SongSourceFacts(
                file = file,
                path = path,
                format = readMediaFileFormat(context, file?.contentUri?.let(Uri::parse) ?: uri),
                origin = origins.of(id),
            )
        }
    }

/** The Details page of a song from a file or a web source: where it really is, its every tag, and links to share. */
@Composable
internal fun SongSourceDetailsPage(
    track: MusicTrack,
    viewModel: SongSourceDetailsViewModel = hiltViewModel(key = "song_source_${track.videoId}"),
) {
    val facts by produceState<SongSourceFacts?>(null, track.videoId) { value = viewModel.facts(track.videoId) }
    MediaDetailRows(sourceDetailLines(track, facts ?: SongSourceFacts()))
    SongSourceShareRows(track, facts)
}

@Composable
private fun sourceDetailLines(
    track: MusicTrack,
    facts: SongSourceFacts,
): List<Pair<String, String>> {
    val context = LocalContext.current
    val kind = ExternalMusicIds.kindOf(track.videoId)
    val file = facts.file
    val song = file?.let { LocalSong(it, localSongMetadata(it)) }
    val lines = mutableListOf<Pair<String, String?>>()
    lines += stringResource(R.string.song_source_label) to stringResource(sourceName(kind, facts.origin))
    lines += stringResource(R.string.title_label) to (song?.title ?: track.title)
    val artistSource =
        song
            ?.artistSource
            ?.let {
                " ${stringResource(
                    R.string.metadata_separator,
                )} ${stringResource(it.detailLabel)}"
            }.orEmpty()
    lines += stringResource(R.string.artist_label) + artistSource to
        (song?.credits?.joinToString(", ")?.takeIf(String::isNotBlank) ?: track.artist.takeIf(String::isNotBlank))
    lines += stringResource(R.string.local_detail_album_artist) to song?.albumArtist?.takeIf(String::isNotBlank)
    lines += stringResource(R.string.album_label) to (file?.album?.takeIf(String::isNotBlank) ?: track.album.takeIf(String::isNotBlank))
    lines += stringResource(R.string.local_detail_disc) to file?.discNumber?.takeIf { it > 0 }?.toString()
    val trackNumber = file?.trackNumber?.takeIf { it > 0 }
    val trackTotal = file?.trackTotal ?: 0
    lines += stringResource(R.string.local_detail_track) to
        trackNumber?.let { number ->
            if (trackTotal > 0) stringResource(R.string.local_detail_track_of, number, trackTotal) else number.toString()
        }
    lines += stringResource(R.string.local_detail_genre) to file?.genre?.takeIf(String::isNotBlank)
    lines += stringResource(R.string.song_source_year) to (file?.year ?: track.year)?.takeIf { it > 0 }?.toString()
    lines += stringResource(R.string.duration) to
        (file?.durationMs?.takeIf { it > 0 }?.let(::formatDurationMillis) ?: track.duration.takeIf { it > 0 }?.let(::formatDuration))
    lines += stringResource(R.string.mime_type) to file?.mimeType?.takeIf(String::isNotBlank)
    lines += stringResource(R.string.codec_label) to facts.format.codec
    lines += stringResource(R.string.bitrate_label) to facts.format.bitrateKbps?.let { "$it ${stringResource(R.string.kbps)}" }
    lines += stringResource(R.string.sample_rate_label) to facts.format.sampleRateHz?.let { "$it ${stringResource(R.string.hz)}" }
    lines += stringResource(R.string.channels_label) to facts.format.channels?.toString()
    lines += stringResource(R.string.file_size) to file?.sizeBytes?.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) }
    lines += stringResource(R.string.song_source_file_name) to file?.fileName?.takeIf(String::isNotBlank)
    lines += stringResource(R.string.song_source_path) to (facts.path ?: file?.path?.takeIf(String::isNotBlank))
    lines += stringResource(R.string.song_source_content_uri) to file?.contentUri
    lines += stringResource(R.string.local_detail_added) to file?.dateAddedMs?.takeIf { it > 0 }?.let { formatYouTubeRelativeTime(it) }
    lines += stringResource(R.string.song_source_modified) to file?.modifiedMs?.takeIf { it > 0 }?.let { formatYouTubeRelativeTime(it) }
    lines += stringResource(R.string.local_detail_raw_id) to song?.rawIdentifier
    lines += stringResource(R.string.song_source_youtube_id) to facts.origin.youTubeId
    lines += stringResource(R.string.song_source_link) to facts.origin.sourceUrl
    lines += stringResource(R.string.song_source_page) to track.sourceUrl.takeIf { kind != null && it.isNotBlank() }
    webIds(track.videoId, kind).forEach { (label, value) -> lines += stringResource(label) to value }
    if (kind != null) {
        lines += stringResource(R.string.song_source_stream) to (facts.opened ?: stringResource(R.string.song_source_stream_unopened))
        lines += stringResource(R.string.song_source_problem) to facts.problem
    }
    lines += stringResource(R.string.song_source_song_id) to track.videoId
    return lines.mapNotNull { (label, value) -> value?.let { label to it } }
}

private fun sourceName(
    kind: MusicSourceKind?,
    origin: LocalSongOrigin,
): Int =
    when {
        kind == MusicSourceKind.SOUNDCLOUD -> R.string.web_music_soundcloud
        kind == MusicSourceKind.BANDCAMP -> R.string.web_music_bandcamp
        origin.byFlow -> R.string.song_source_flow_download
        origin.youTubeId != null -> R.string.song_source_youtube_download
        else -> R.string.song_source_device_file
    }

/** The ids inside a web song's id, which its site's own pages and API use. */
private fun webIds(
    id: String,
    kind: MusicSourceKind?,
): List<Pair<Int, String>> =
    when (kind) {
        MusicSourceKind.SOUNDCLOUD -> {
            listOfNotNull(
                ExternalMusicIds.soundCloudTrackId(id)?.let {
                    R.string.song_source_track_id to
                        it.toString()
                },
            )
        }

        MusicSourceKind.BANDCAMP -> {
            ExternalMusicIds
                .bandcampIds(id)
                ?.let { (band, track) ->
                    listOf(R.string.song_source_track_id to track.toString(), R.string.song_source_band_id to band.toString())
                }.orEmpty()
        }

        null -> {
            emptyList()
        }
    }

/** One way to share the song: the file itself, or a link to it. */
private class ShareChoice(
    val key: String,
    val title: String,
    val link: String?,
)

@Composable
private fun SongSourceShareRows(
    track: MusicTrack,
    facts: SongSourceFacts?,
) {
    val context = LocalContext.current
    val kind = ExternalMusicIds.kindOf(track.videoId)
    val youTubeId = facts?.origin?.youTubeId
    val page = track.sourceUrl.takeIf { kind != null && it.isNotBlank() }
    val choices =
        listOfNotNull(
            facts?.file?.let { ShareChoice("file", stringResource(R.string.song_source_share_file), null) },
            page?.let {
                val site =
                    stringResource(
                        if (kind ==
                            MusicSourceKind.BANDCAMP
                        ) {
                            R.string.web_music_bandcamp
                        } else {
                            R.string.web_music_soundcloud
                        },
                    )
                ShareChoice("page", stringResource(R.string.song_source_share_site, site), it)
            },
            youTubeId?.let { ShareChoice("ytm", stringResource(R.string.song_source_share_youtube_music), youtubeMusicWatchUrl(it)) },
            youTubeId?.let { ShareChoice("yt", stringResource(R.string.song_source_share_youtube), youtubeWatchUrl(it)) },
            facts?.origin?.sourceUrl?.takeIf { url -> youTubeId == null || youTubeId !in url }?.let {
                ShareChoice("origin", stringResource(R.string.song_source_share_origin), it)
            },
        )
    if (choices.isEmpty()) return
    QuickActionsGroup(
        title = stringResource(R.string.share),
        rows =
            choices.map { choice ->
                QuickActionRow(choice.key) { shape ->
                    FlowNavRow(
                        title = choice.title,
                        supportingText = choice.link,
                        leadingIcon = if (choice.link == null) Icons.Outlined.AudioFile else Icons.Outlined.Link,
                        onClick = {
                            val link = choice.link
                            val file = facts?.file
                            when {
                                link != null -> {
                                    shareLink(context, link, track.title)
                                }

                                file != null -> {
                                    context.shareMediaFiles(
                                        listOf(Uri.parse(file.contentUri)),
                                        file.mimeType.ifBlank { AUDIO_TYPE },
                                    )
                                }
                            }
                        },
                        shape = shape,
                    )
                }
            },
    )
}
