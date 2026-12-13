package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.localArtistKey
import io.github.aedev.flow.data.music.DownloadedTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class LocalMusicEntriesDisplayArtistTest {
    private fun multiCreditItem() =
        LocalMediaItem(
            id = 7,
            isVideo = false,
            contentUri = "content://media/external/audio/media/7",
            title = "Song",
            fileName = "Song.m4a",
            durationMs = 180_000,
            sizeBytes = 100,
            dateAddedMs = 7,
            folderId = "music",
            folderName = "Music",
            artist = "alpha raw",
            album = "Album",
            albumArtist = "Album Artist C",
            credits = listOf("alpha raw", "Beta"),
        )

    /** The filed library's songs, with the first credit pinned to the spelling the viewer chose. */
    private fun filedById(item: LocalMediaItem): Map<Long, LocalSong> {
        val filed =
            LocalMusicLibrary.fromItems(
                listOf(item),
                pinnedNames = mapOf(localArtistKey("alpha raw") to "Pinned Alpha"),
            )
        assertThat(filed.songs.single().displayArtist).isEqualTo("Pinned Alpha, Beta")
        return filed.songsById
    }

    private fun entries(
        item: LocalMediaItem,
        filed: Map<Long, LocalSong> = emptyMap(),
        query: String = "",
    ) = buildMusicEntries(
        device = listOf(item),
        downloads = emptyList(),
        settings = LocalMediaSettings(minAudioSeconds = 0),
        source = LocalMusicSource.DEVICE,
        filters = LocalFilters(query = query),
        playback = LocalPlayback(),
        likedIds = emptySet(),
        nowMs = 100,
        filedById = filed,
    )

    @Test
    fun `a filed song shows every credit in its pinned spelling`() {
        val item = multiCreditItem()

        assertThat(entries(item, filedById(item)).single().artist).isEqualTo("Pinned Alpha, Beta")
    }

    @Test
    fun `without a filed song the row keeps the effective artist it showed before`() {
        val item = multiCreditItem()

        assertThat(entries(item).single().artist).isEqualTo("Album Artist C")
    }

    @Test
    fun `search still finds the album artist and now finds the later credits too`() {
        val item = multiCreditItem()
        val filed = filedById(item)

        assertThat(entries(item, filed, query = "beta").map { it.id }).containsExactly("local_7")
        assertThat(entries(item, filed, query = "album artist").map { it.id }).containsExactly("local_7")
        assertThat(entries(item, query = "beta")).isEmpty()
    }

    @Test
    fun `a download with no artist shows the unknown artist instead of a blank subtitle`() {
        val blank =
            DownloadedTrack(
                track = MusicTrack(videoId = "v-blank", title = "Blank", artist = "", thumbnailUrl = "", duration = 200),
                filePath = "/storage/emulated/0/Music/Flow/blank.m4a",
                downloadedAt = 50,
                fileSize = 100,
            )
        val spaces =
            DownloadedTrack(
                track = MusicTrack(videoId = "v-spaces", title = "Spaces", artist = "   ", thumbnailUrl = "", duration = 200),
                filePath = "/storage/emulated/0/Music/Flow/spaces.m4a",
                downloadedAt = 51,
                fileSize = 100,
            )
        val shown =
            buildMusicEntries(
                device = emptyList(),
                downloads = listOf(blank, spaces),
                settings = LocalMediaSettings(minAudioSeconds = 0),
                source = LocalMusicSource.DOWNLOADS,
                filters = LocalFilters(),
                playback = LocalPlayback(),
                likedIds = emptySet(),
                nowMs = 100,
            )

        assertThat(shown.map { it.artist }).containsExactly("Unknown artist", "Unknown artist")
    }
}
