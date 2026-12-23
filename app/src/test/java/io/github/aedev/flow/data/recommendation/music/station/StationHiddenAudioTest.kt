package io.github.aedev.flow.data.recommendation.music.station

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.localmedia.LocalLibrary
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.localmedia.LocalSongOrigins
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.PlaylistRepository
import io.github.aedev.flow.data.recommendation.music.graph.MusicGraphStore
import io.github.aedev.flow.data.recommendation.music.graph.MusicRelatedGraph
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** ULTRA-022: a station never draws from device audio the library hides. */
class StationHiddenAudioTest {
    private fun song(
        id: Long,
        folderId: String = "music",
        path: String = "Music/",
        durationMs: Long = 200_000L,
    ) = LocalMediaItem(
        id = id,
        isVideo = false,
        contentUri = "content://media/external/audio/media/$id",
        title = "Song $id",
        durationMs = durationMs,
        sizeBytes = 1,
        dateAddedMs = id,
        folderId = folderId,
        path = path,
        artist = "Seed Artist",
    )

    @Test
    fun `hidden folders, voice notes and short clips stay out of station inputs`() =
        runTest {
            val shown = song(1)
            val hiddenFolder = song(2, folderId = "secret")
            val voiceNote = song(3, path = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/")
            val shortClip = song(4, durationMs = 5_000L)
            val localMedia =
                mockk<LocalMediaRepository> {
                    every { library } returns flowOf(LocalLibrary(music = listOf(shown, hiddenFolder, voiceNote, shortClip)))
                }
            val downloads = mockk<DownloadManager> { every { downloadedTracks } returns flowOf(emptyList()) }
            val preferences =
                mockk<LocalMediaPreferences> {
                    every { settings } returns flowOf(LocalMediaSettings(hiddenFolderIds = setOf("secret")))
                }
            val sources =
                AppStationSources(
                    context = mockk<Context>(relaxed = true),
                    localMedia = localMedia,
                    likes = mockk<LikedVideosRepository>(relaxed = true),
                    playlists = mockk<PlaylistRepository>(relaxed = true),
                    graph = mockk<MusicGraphStore>(relaxed = true),
                    relatedGraph = mockk<MusicRelatedGraph>(relaxed = true),
                    origins = mockk<LocalSongOrigins>(relaxed = true),
                    downloads = downloads,
                    localPreferences = preferences,
                )

            assertThat(sources.localMusic().map { it.id }).containsExactly(1L)
        }
}
