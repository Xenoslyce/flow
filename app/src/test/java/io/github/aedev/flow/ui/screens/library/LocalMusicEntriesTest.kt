package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalArtwork
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.music.DownloadedTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class LocalMusicEntriesTest {
    private fun song(
        id: Long,
        title: String,
        fileName: String = "$title.m4a",
        seconds: Long = 180,
        artist: String = "Artist",
    ) = LocalMediaItem(
        id = id,
        isVideo = false,
        contentUri = "content://media/external/audio/media/$id",
        title = title,
        fileName = fileName,
        durationMs = seconds * 1_000,
        sizeBytes = 100,
        dateAddedMs = id,
        folderId = "music",
        folderName = "Music",
        artist = artist,
        album = "Album",
    )

    private fun download(
        videoId: String,
        title: String,
        fileName: String,
    ) = DownloadedTrack(
        track = MusicTrack(videoId = videoId, title = title, artist = "Downloaded artist", thumbnailUrl = "", duration = 200),
        filePath = "/storage/emulated/0/Music/Flow/$fileName",
        downloadedAt = 50,
        fileSize = 100,
    )

    private fun entries(
        source: LocalMusicSource,
        device: List<LocalMediaItem> = listOf(song(1, "Local", fileName = "Device.m4a")),
        downloads: List<DownloadedTrack> = listOf(download("v1", "Flow song", "Local.m4a")),
        filters: LocalFilters = LocalFilters(),
        liked: Set<String> = emptySet(),
    ) = buildMusicEntries(
        device = device,
        downloads = downloads,
        settings = LocalMediaSettings(minAudioSeconds = 0),
        source = source,
        filters = filters,
        playback = LocalPlayback(),
        likedIds = liked,
        nowMs = 100,
    )

    @Test
    fun `a Flow download is not repeated as a device file`() {
        val shown = entries(LocalMusicSource.DEVICE, device = listOf(song(1, "Local", fileName = "Local.m4a")))

        assertThat(shown).isEmpty()
    }

    @Test
    fun `mixed shows the device song and the download once each`() {
        val shown = entries(LocalMusicSource.MIXED)

        assertThat(shown.map { it.id }).containsExactly("v1", "local_1")
        assertThat(shown.map { it.isDownload }).containsExactly(true, false)
    }

    @Test
    fun `downloads alone shows only the stored tracks`() {
        val shown = entries(LocalMusicSource.DOWNLOADS)

        assertThat(shown.map { it.id }).containsExactly("v1")
        assertThat(shown.single().title).isEqualTo("Flow song")
    }

    @Test
    fun `a like is carried into the entry for either source`() {
        val shown = entries(LocalMusicSource.MIXED, liked = setOf("local_1", "v1"))

        assertThat(shown.associate { it.id to it.liked }).containsExactly("local_1", true, "v1", true)
    }

    @Test
    fun `search and length filter the merged list`() {
        val shown =
            entries(
                LocalMusicSource.MIXED,
                filters = LocalFilters(query = "flow", length = LengthFilter.SHORT),
            )

        assertThat(shown.map { it.id }).containsExactly("v1")
    }

    @Test
    fun `the row count matches the unfiltered rows for every source`() {
        val device = listOf(song(1, "Local", fileName = "Device.m4a"), song(2, "Other"), song(3, "Second"))
        val downloads =
            listOf(
                download("v1", "Flow song", "Local.m4a"),
                download("v1", "Flow song", "Local.m4a"),
                download("v2", "Second", "Second.m4a"),
            )

        LocalMusicSource.entries.forEach { source ->
            val count = musicEntryCount(device, downloads, LocalMediaSettings(minAudioSeconds = 0), source)

            assertThat(count).isEqualTo(entries(source, device, downloads).size)
        }
    }

    @Test
    fun `device rows load the library's artwork and downloads keep their own`() {
        val art = LocalArtwork("album:album", listOf("content://media/external/audio/media/1"))
        val built =
            buildMusicEntries(
                device = listOf(song(1, "Local", fileName = "Device.m4a")),
                downloads = listOf(download("v1", "Flow song", "Local.m4a")),
                settings = LocalMediaSettings(minAudioSeconds = 0),
                source = LocalMusicSource.MIXED,
                filters = LocalFilters(),
                playback = LocalPlayback(),
                likedIds = emptySet(),
                nowMs = 100,
            ) { art }

        assertThat(built.single { it.localItem != null }.artwork).isEqualTo(art)
        val downloaded = built.single { it.localItem == null }
        assertThat(downloaded.artwork).isEqualTo(downloaded.artworkUri)
    }

    @Test
    fun `name sort ignores leading symbols, articles, case and accents`() {
        val shown =
            entries(
                LocalMusicSource.DEVICE,
                device = listOf(song(1, "zebra"), song(2, "#Rich"), song(3, "The Weeknd Song"), song(4, "Ábaco"), song(5, "Mango")),
                downloads = emptyList(),
                filters = LocalFilters(sort = LocalSort.NAME),
            )

        assertThat(shown.map { it.title }).containsExactly("Ábaco", "Mango", "#Rich", "The Weeknd Song", "zebra").inOrder()
    }

    @Test
    fun `only downloads the index found no artist in count as untagged`() {
        val music =
            listOf(
                song(1, "Untagged download", fileName = "a.m4a", artist = ""),
                song(2, "Tagged download", fileName = "b.m4a"),
                song(3, "Untagged device song", fileName = "c.m4a", artist = ""),
            )
        val downloads = listOf(download("a", "A", "a.m4a"), download("b", "B", "b.m4a"))

        assertThat(untaggedDownloadCount(music, downloads)).isEqualTo(1)
        assertThat(untaggedDownloadCount(music, emptyList())).isEqualTo(0)
    }
}
