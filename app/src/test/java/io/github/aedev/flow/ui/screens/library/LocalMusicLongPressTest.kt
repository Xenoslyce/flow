package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class LocalMusicLongPressTest {
    private fun deviceItem() =
        LocalMediaItem(
            id = 7L,
            isVideo = false,
            contentUri = "content://media/external/audio/media/7",
            title = "Device song",
            fileName = "Device.m4a",
            durationMs = 180_000,
            sizeBytes = 100,
            dateAddedMs = 7,
            folderId = "music",
            folderName = "Music",
            artist = "Artist",
            album = "Album",
        )

    private fun track(videoId: String = "video-1") =
        MusicTrack(
            videoId = videoId,
            title = "Flow song",
            artist = "Downloaded artist",
            thumbnailUrl = "",
            duration = 200,
        )

    private fun entry(
        localItem: LocalMediaItem?,
        musicTrack: MusicTrack = track(),
    ) =
        LocalMusicEntry(
            id = localItem?.mediaId ?: musicTrack.videoId,
            track = musicTrack,
            title = musicTrack.title,
            artist = musicTrack.artist,
            album = "",
            folderName = localItem?.folderName.orEmpty(),
            fileName = localItem?.fileName.orEmpty(),
            durationMs = 180_000,
            sizeBytes = 100,
            dateAddedMs = 7,
            artworkUri = null,
            trackNumber = 0,
            localItem = localItem,
            liked = false,
        )

    @Test
    fun `a device entry long-presses to its file menu`() {
        val item = deviceItem()
        val target = localMusicLongPressTarget(entry(item), selectionActive = false)

        assertThat(target).isEqualTo(LocalMusicLongPressTarget.DeviceFile(item))
    }

    @Test
    fun `a download entry long-presses to the song sheet for its track`() {
        val song = track(videoId = "download-42")
        val target = localMusicLongPressTarget(entry(localItem = null, musicTrack = song), selectionActive = false)

        assertThat(target).isEqualTo(LocalMusicLongPressTarget.SongSheet(song))
        assertThat((target as LocalMusicLongPressTarget.SongSheet).track.videoId).isEqualTo("download-42")
    }

    @Test
    fun `selection mode suppresses a device entry long-press`() {
        val target = localMusicLongPressTarget(entry(deviceItem()), selectionActive = true)

        assertThat(target).isEqualTo(LocalMusicLongPressTarget.None)
    }

    @Test
    fun `selection mode suppresses a download entry long-press`() {
        val target = localMusicLongPressTarget(entry(localItem = null), selectionActive = true)

        assertThat(target).isEqualTo(LocalMusicLongPressTarget.None)
    }
}
