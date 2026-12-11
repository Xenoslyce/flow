package io.github.aedev.flow.ui.components.music.sheet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.ui.components.shared.rememberShareLinksWithoutText
import io.github.aedev.flow.utils.shareAudioFile
import io.github.aedev.flow.utils.shareLink
import io.github.aedev.flow.utils.shareSongIntent

/**
 * Raises the system share sheet for a song, with the same message wherever it is shared from.
 * Fork: a device file shares the file itself, and a SoundCloud or Bandcamp song its own page; a web
 * song that kept no page address shares nothing rather than a YouTube link that leads nowhere.
 */
@Composable
fun rememberSongShareAction(): (MusicTrack) -> Unit {
    val context = LocalContext.current
    val linkOnly = rememberShareLinksWithoutText()
    return remember(context) {
        { track: MusicTrack ->
            val file = LocalMediaIds.audioUri(track.videoId)
            when {
                file != null -> {
                    shareAudioFile(context, file, track.title)
                }

                ExternalMusicIds.isExternal(track.videoId) -> {
                    if (track.sourceUrl.isNotBlank()) shareLink(context, track.sourceUrl, track.title, linkOnly.value)
                }

                else -> {
                    context.startActivity(shareSongIntent(context, track.videoId, track.title, track.artist, linkOnly.value))
                }
            }
        }
    }
}
