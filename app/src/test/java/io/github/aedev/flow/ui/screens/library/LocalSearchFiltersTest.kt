package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalLibrary
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.music.DownloadedTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.shared.MediaKind
import org.junit.Test

/** A music search treats device songs and downloads alike: the list's length filter holds back neither. */
class LocalSearchFiltersTest {
    private val longDevice =
        LocalMediaItem(
            id = 1,
            isVideo = false,
            contentUri = "content://media/external/audio/media/1",
            title = "Beacon (live)",
            fileName = "Beacon live.m4a",
            durationMs = 12 * 60_000L,
            sizeBytes = 100,
            dateAddedMs = 1,
            folderId = "music",
            folderName = "Music",
            artist = "Device artist",
            album = "Device album",
        )
    private val longDownload =
        DownloadedTrack(
            track = MusicTrack(videoId = "v1", title = "Beacon", artist = "Flow artist", thumbnailUrl = "", duration = 12 * 60),
            filePath = "/storage/emulated/0/Music/Flow/v1-flow.m4a",
            downloadedAt = 50,
            fileSize = 999,
        )

    private fun state(): LocalMediaUiState =
        buildState(
            LocalLibrary(music = listOf(longDevice)),
            LocalMediaSettings(minAudioSeconds = 0),
            LocalPlayback(),
            LocalMediaSelection(
                kind = MediaKind.Music,
                musicSource = LocalMusicSource.MIXED,
                filters = LocalFilters(length = LengthFilter.SHORT),
            ),
            nowMs = 100,
            downloads = listOf(longDownload),
            likedIds = setOf("v1"),
        )

    @Test
    fun `on Mixed, a long download is found like a long device song`() {
        val results = state().searchCorpus().search("beacon")

        assertThat(results.device.songs.map { it.title }).containsExactly("Beacon (live)")
        assertThat(results.downloads.map { it.id }).containsExactly("v1")
    }

    @Test
    fun `liked marks reach rows the filtered list does not hold`() {
        val built = state()

        assertThat(built.musicEntries.map { it.id }).doesNotContain("v1")
        assertThat(built.likedIds).contains("v1")
        assertThat(built.searchDownloads.single().liked).isTrue()
    }
}
