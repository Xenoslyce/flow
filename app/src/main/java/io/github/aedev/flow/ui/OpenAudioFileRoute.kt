package io.github.aedev.flow.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalTrackOrder
import io.github.aedev.flow.data.localmedia.OpenedAudioFile
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.GlobalPlayerState
import io.github.aedev.flow.ui.screens.library.MediaAccess
import io.github.aedev.flow.ui.screens.library.musicAccess
import io.github.aedev.flow.ui.screens.music.sharedMusicPlayerViewModel
import io.github.aedev.flow.ui.screens.player.VideoPlayerViewModel
import io.github.aedev.flow.utils.UltraTrace
import io.github.aedev.flow.utils.traced
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val OPEN_AUDIO_FILE_ROUTE = "openAudioFile?uri={uri}"

/** The route that plays an audio file another app opened in Flow, with the rest of its folder in track order. */
internal fun openAudioFileRoute(uri: Uri): String = "openAudioFile?uri=${Uri.encode(uri.toString())}"

/** An opened file's folder as a queue: [start] is the opened song. */
data class OpenedQueue(
    val tracks: List<MusicTrack>,
    val start: Int,
    val title: String,
)

@HiltViewModel
class OpenAudioFileViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val library: LocalMediaRepository,
    ) : ViewModel() {
        /** The opened file's queue, or null when MediaStore can't tell which song it is. */
        suspend fun queue(uri: Uri): OpenedQueue? =
            withContext(Dispatchers.IO) {
                // The player opens songs by their MediaStore id, which needs music access.
                if (context.musicAccess() != MediaAccess.FULL) return@withContext null
                val id = OpenedAudioFile.mediaStoreId(context, uri) ?: return@withContext null
                val mediaId = LocalMediaIds.of(id)
                val music = library.library.first().music
                val opened = music.firstOrNull { it.mediaId == mediaId }
                if (opened == null) {
                    // A song the library leaves out, such as a voice recording, still plays alone.
                    val name = OpenedAudioFile.displayName(context.contentResolver, uri).orEmpty()
                    val track =
                        MusicTrack(
                            videoId = mediaId,
                            title = name.substringBeforeLast('.'),
                            artist = "",
                            thumbnailUrl = "",
                            duration = 0,
                        )
                    return@withContext OpenedQueue(listOf(track), start = 0, title = name)
                }
                val folder = music.filter { it.folderId == opened.folderId }.sortedWith(LocalTrackOrder.byTrack)
                OpenedQueue(
                    tracks = folder.map { it.toMusicTrack() },
                    start = folder.indexOfFirst { it.mediaId == mediaId }.coerceAtLeast(0),
                    title = opened.folderName,
                )
            }
    }

/** Plays the opened file, then leaves at once, as a widget's playback route does. */
internal fun NavGraphBuilder.openAudioFileRoutes(
    navController: NavHostController,
    defaultStartRoute: String,
    playerViewModel: VideoPlayerViewModel,
    onMusicStarted: () -> Unit,
) {
    composable(
        route = OPEN_AUDIO_FILE_ROUTE,
        arguments = listOf(navArgument("uri") { type = NavType.StringType }),
    ) { entry ->
        val uri = entry.arguments?.getString("uri")?.let(Uri::parse)
        val musicPlayerViewModel = sharedMusicPlayerViewModel()
        val opener: OpenAudioFileViewModel = hiltViewModel()
        val context = LocalContext.current
        LaunchedEffect(uri) {
            val queue = uri?.let { traced(UltraTrace.OPEN_FILE) { opener.queue(it) } }
            if (queue == null) {
                Toast.makeText(context, R.string.open_audio_file_not_found, Toast.LENGTH_LONG).show()
            } else {
                // The music player stays hidden while a video is loaded, so it closes first.
                if (playerViewModel.uiState.value.cachedVideo != null) GlobalPlayerState.requestDismiss()
                musicPlayerViewModel.loadAndPlayTrack(queue.tracks[queue.start], queue.tracks, queue.title)
                onMusicStarted()
            }
            withFrameNanos { }
            navController.popTransientRouteOrNavigateStart(defaultStartRoute)
        }
    }
}
