package io.github.aedev.flow.ui.screens.library

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalLibrary
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.localmedia.LocalSearchPhase
import io.github.aedev.flow.data.music.DownloadedTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.shared.MediaKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** ULTRA-020: a music search looks through the chosen source's songs, and a source switch re-keys it. */
class LocalSourceSearchTest {
    private fun device(
        id: Long,
        title: String,
    ) = LocalMediaItem(
        id = id,
        isVideo = false,
        contentUri = "content://media/external/audio/media/$id",
        title = title,
        fileName = "$title.m4a",
        durationMs = 180_000,
        sizeBytes = 100 + id,
        dateAddedMs = id,
        folderId = "music",
        folderName = "Music",
        artist = "Device artist",
        album = "Device album",
    )

    private fun download(
        videoId: String,
        title: String,
    ) = DownloadedTrack(
        track = MusicTrack(videoId = videoId, title = title, artist = "Flow artist", thumbnailUrl = "", duration = 200),
        filePath = "/storage/emulated/0/Music/Flow/$videoId-flow.m4a",
        downloadedAt = 50,
        fileSize = 999,
    )

    // A is on the device only, B is a download only, C is both a device file and a download.
    private val library = LocalLibrary(music = listOf(device(1, "Ámber"), device(2, "Cosmos")))
    private val downloads = listOf(download("v1", "Beacon"), download("v2", "Cosmos"))

    private fun corpus(source: LocalMusicSource): LocalSearchCorpus =
        buildState(
            library,
            LocalMediaSettings(minAudioSeconds = 0),
            LocalPlayback(),
            LocalMediaSelection(kind = MediaKind.Music, musicSource = source),
            nowMs = 100,
            downloads = downloads,
        ).searchCorpus()

    private fun LocalSourceResults.deviceTitles() = device.songs.map { it.title }

    private fun LocalSourceResults.downloadIds() = downloads.map { it.id }

    @Test
    fun `each source searches only the songs it lists`() {
        val onDevice = corpus(LocalMusicSource.DEVICE)
        val downloaded = corpus(LocalMusicSource.DOWNLOADS)
        val mixed = corpus(LocalMusicSource.MIXED)

        assertThat(onDevice.search("amber").deviceTitles()).containsExactly("Ámber")
        assertThat(onDevice.search("beacon").isEmpty).isTrue()
        assertThat(onDevice.search("cosmos").downloadIds()).isEmpty()

        assertThat(downloaded.search("amber").isEmpty).isTrue()
        assertThat(downloaded.search("beacon").downloadIds()).containsExactly("v1")
        assertThat(downloaded.search("cosmos").deviceTitles()).isEmpty()
        assertThat(downloaded.search("cosmos").downloadIds()).containsExactly("v2")

        assertThat(mixed.search("amber").deviceTitles()).containsExactly("Ámber")
        assertThat(mixed.search("beacon").downloadIds()).containsExactly("v1")
        assertThat(mixed.search("cosmos").deviceTitles()).containsExactly("Cosmos")
        assertThat(mixed.search("cosmos").downloadIds()).containsExactly("v2")
    }

    @Test
    fun `downloads match by case and accent folded words and keep their video ids`() {
        val downloaded = corpus(LocalMusicSource.DOWNLOADS)

        assertThat(downloaded.search("BÉACON").downloadIds()).containsExactly("v1")
        assertThat(downloaded.search("flow beacon").downloadIds()).containsExactly("v1")
        assertThat(downloaded.search("beacon cosmos").downloadIds()).isEmpty()
        assertThat(downloaded.search("o").downloadIds()).containsExactly("v1", "v2")
    }

    @Test
    fun `results for another source never show, and a failed device read only fails where device songs are listed`() {
        val downloadsDone = LocalSourceSearch("beacon", corpus(LocalMusicSource.DOWNLOADS).search("beacon"))
        val mixedEmpty = LocalSourceSearch("zzz", corpus(LocalMusicSource.MIXED).search("zzz"))

        assertThat(downloadsDone.phase("beacon", LocalMusicSource.DOWNLOADS, libraryFailed = false)).isEqualTo(LocalSearchPhase.POPULATED)
        assertThat(downloadsDone.phase("beacon", LocalMusicSource.DEVICE, libraryFailed = false)).isEqualTo(LocalSearchPhase.LOADING)
        assertThat(downloadsDone.phase("beacon", LocalMusicSource.DOWNLOADS, libraryFailed = true)).isEqualTo(LocalSearchPhase.POPULATED)
        assertThat(downloadsDone.phase("beacon", LocalMusicSource.DEVICE, libraryFailed = true)).isEqualTo(LocalSearchPhase.ERROR)
        assertThat(mixedEmpty.phase("zzz", LocalMusicSource.MIXED, libraryFailed = false)).isEqualTo(LocalSearchPhase.EMPTY)
        assertThat(mixedEmpty.phase("zzz", LocalMusicSource.MIXED, libraryFailed = true)).isEqualTo(LocalSearchPhase.ERROR)
        assertThat(LocalSourceSearch().phase("", LocalMusicSource.MIXED, libraryFailed = false)).isEqualTo(LocalSearchPhase.IDLE)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a source switch mid-query searches again, the same corpus doesn't, and clearing empties at once`() =
        runTest {
            val corpora = MutableStateFlow(corpus(LocalMusicSource.DOWNLOADS))
            val queries = MutableStateFlow("beacon")
            localSourceSearches(corpora, queries, debounceMs = 280L).test {
                val first = awaitItem()
                assertThat(first.results?.source).isEqualTo(LocalMusicSource.DOWNLOADS)
                assertThat(first.results?.downloadIds()).containsExactly("v1")

                // A rebuilt state with the same rows is the same corpus: nothing is searched again.
                corpora.value = corpus(LocalMusicSource.DOWNLOADS).let { LocalSearchCorpus(it.source, corpora.value.library, it.downloads) }
                expectNoEvents()

                corpora.value = corpus(LocalMusicSource.DEVICE)
                val switched = awaitItem()
                assertThat(switched.results?.source).isEqualTo(LocalMusicSource.DEVICE)
                assertThat(switched.results?.isEmpty).isTrue()

                queries.value = ""
                assertThat(awaitItem()).isEqualTo(LocalSourceSearch())
            }
        }
}
