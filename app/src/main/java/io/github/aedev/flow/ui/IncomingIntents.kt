package io.github.aedev.flow.ui

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import io.github.aedev.flow.R
import io.github.aedev.flow.applock.AppLock
import io.github.aedev.flow.data.live.LiveLinks
import io.github.aedev.flow.data.localmedia.OpenedAudioFile
import io.github.aedev.flow.data.playlist.PlaylistImport
import io.github.aedev.flow.data.playlist.PlaylistTransfer
import io.github.aedev.flow.data.profile.SwitchIntentQueue
import io.github.aedev.flow.data.recognition.odesli.StreamingLinkResolver
import io.github.aedev.flow.notification.NotificationHelper
import io.github.aedev.flow.player.GlobalPlayerState
import io.github.aedev.flow.ui.components.library.message
import io.github.aedev.flow.ui.components.settings.SettingsDestination
import io.github.aedev.flow.ui.components.settings.SettingsTarget
import io.github.aedev.flow.ui.screens.update.UPDATE_ROUTE
import io.github.aedev.flow.utils.PLAYLIST_FILE_MIME_TYPE
import io.github.aedev.flow.utils.StreamingLink
import io.github.aedev.flow.utils.UltraTrace
import io.github.aedev.flow.utils.parseStreamingLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What MainActivity is started or re-delivered with: a link, a widget or notification route, a share or a playlist file. */
internal class IncomingIntents(
    private val activity: ComponentActivity,
    private val links: IncomingLinks,
    private val playlistTransfer: dagger.Lazy<PlaylistTransfer>,
    private val appLock: AppLock,
    private val streamingLinks: dagger.Lazy<StreamingLinkResolver>,
) {
    private val held = mutableListOf<Pair<Intent, Boolean>>()
    private var heldJob: Job? = null

    /**
     * Opens [intent] once Flow is unlocked, so nothing opens or starts playing behind the lock (#1858).
     * It also waits while the lock setting is still being read at start.
     */
    fun handleWhenUnlocked(
        intent: Intent,
        isRestoringState: Boolean,
    ) {
        if (appLock.locked.value == false) {
            handle(intent, isRestoringState)
            return
        }
        held += intent to isRestoringState
        if (heldJob?.isActive == true) return
        heldJob =
            activity.lifecycleScope.launch(Dispatchers.Main.immediate) {
                appLock.awaitUnlocked()
                val waiting = held.toList()
                held.clear()
                waiting.forEach { (heldIntent, restoring) -> handle(heldIntent, restoring) }
            }
    }

    /** A recreated activity gets its intent again; one still waiting for the unlock was never opened. */
    fun saveState(outState: Bundle) {
        outState.putBoolean(STATE_INTENT_HELD, held.isNotEmpty())
    }

    /** Whether the launch intent of an activity created from [savedState] was already opened. */
    fun isRestoring(savedState: Bundle?): Boolean = savedState != null && !savedState.getBoolean(STATE_INTENT_HELD)

    private fun playlistFileIn(intent: Intent): Uri? {
        val type =
            intent.type ?: intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }?.let(activity.contentResolver::getType)
        if (type != PLAYLIST_FILE_MIME_TYPE) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
    }

    private fun importPlaylistFile(file: Uri) {
        activity.lifecycleScope.launch {
            val result = playlistTransfer.get().import(file, activity.getString(R.string.imported_playlist_default_name))
            Toast.makeText(activity, result.message(activity), Toast.LENGTH_LONG).show()
            if (result is PlaylistImport.Imported) {
                links.openRoute(if (result.isMusic) musicCollectionRoute(result.playlistId) else "playlist/${result.playlistId}")
            }
        }
    }

    /** [isRestoringState]: a recreated activity gets its launch intent again; a playlist file in it was already imported. */
    private fun handle(
        intent: Intent,
        isRestoringState: Boolean,
    ) {
        if (SwitchIntentQueue.holdIfSwitching(activity, intent, playlistFileIn(intent))) return
        if (!NotificationHelper.opensInRunningProfile(activity, intent)) {
            intent.replaceExtras(Bundle())
            return
        }
        if (intent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_LINKED, false)) {
            intent.removeExtra(NotificationHelper.EXTRA_OPEN_LINKED)
            links.openRoute("settings?target=${SettingsTarget(SettingsDestination.SYNC).encode()}")
            return
        }
        if (intent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_UPDATE, false)) {
            intent.removeExtra(NotificationHelper.EXTRA_OPEN_UPDATE)
            links.openRoute(UPDATE_ROUTE)
            return
        }
        val playlistFile = SwitchIntentQueue.heldPlaylist(activity, intent) ?: playlistFileIn(intent)
        if (playlistFile != null) {
            if (!isRestoringState) importPlaylistFile(playlistFile)
            return
        }
        val audioFile = OpenedAudioFile.uriIn(activity.contentResolver, intent)
        if (audioFile != null) {
            if (!isRestoringState) {
                UltraTrace.tapped()
                links.openRoute(openAudioFileRoute(audioFile))
            }
            return
        }
        val notificationVideoId = intent.getStringExtra("notification_video_id") ?: intent.getStringExtra("video_id")

        val widgetRoute =
            intent.getStringExtra(
                io.github.aedev.flow.widget.core.action.WidgetDeepLink.EXTRA_WIDGET_ROUTE,
            )
        if (widgetRoute != null) {
            intent.removeExtra(io.github.aedev.flow.widget.core.action.WidgetDeepLink.EXTRA_WIDGET_ROUTE)
            links.openRoute(widgetRoute)
            return
        }

        val linkText = linkTextOf(intent)
        if (linkText != null && intent.component?.className?.endsWith(DOWNLOAD_SHARE_ALIAS) == true) {
            if (!isRestoringState && !links.openDownload(linkText)) {
                Toast.makeText(activity, R.string.share_download_not_a_video, Toast.LENGTH_LONG).show()
            }
            return
        }
        if (linkText != null) {
            val understood = links.openLink(linkText, isShared = intent.action == Intent.ACTION_SEND, isRestoring = isRestoringState)
            if (understood || isRestoringState) return
            val live = LiveLinks.parse(linkText)
            if (live != null) return links.openRoute(LiveLinks.route(live))
            val streaming = parseStreamingLink(linkText)
            if (streaming == null) {
                Toast.makeText(activity, R.string.link_not_supported, Toast.LENGTH_LONG).show()
            } else {
                openStreamingLink(streaming)
            }
            return
        }

        if (intent.getBooleanExtra("open_music_player", false)) {
            links.openMusicPlayer()
            intent.removeExtra("notification_video_id")
            intent.removeExtra("video_id")
            return
        }

        if (intent.getBooleanExtra("open_video_player", false)) {
            intent.removeExtra("open_video_player")
            val currentVideoId = GlobalPlayerState.currentVideo.value?.id
            if (currentVideoId != null) links.openVideo(currentVideoId)
            return
        }

        val isShort = intent.getBooleanExtra("is_short", false) || intent.getBooleanExtra("is_shorts", false)
        notificationVideoId?.let { links.openVideo(it, isShort = isShort) }
    }

    /** A Spotify, Apple Music or Deezer song or album opens as its YouTube Music match, found through song.link. */
    private fun openStreamingLink(link: StreamingLink) {
        Toast.makeText(activity, R.string.streaming_link_finding, Toast.LENGTH_SHORT).show()
        activity.lifecycleScope.launch {
            val match = streamingLinks.get().youtubeUrl(link)
            if (match == null || !links.openLink(match, isShared = false, isRestoring = false)) {
                Toast.makeText(activity, R.string.streaming_link_not_found, Toast.LENGTH_LONG).show()
            }
        }
    }

    private companion object {
        /** The share-menu entry Download with Flow: an activity-alias of MainActivity in the manifest. */
        const val DOWNLOAD_SHARE_ALIAS = ".DownloadShareAlias"
        const val STATE_INTENT_HELD = "io.github.aedev.flow.state.INTENT_HELD"
    }
}
