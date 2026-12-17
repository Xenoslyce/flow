package io.github.aedev.flow.data.playlist.importcsv

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.AppDatabase
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlaylistRepository
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.playlist.PlaylistImport
import io.github.aedev.flow.data.playlist.PlaylistTransfer
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Sharpened ULTRA-037 tests from Astra follow-up: the [X, missing, X] slot list survives a real
 * Room save and reload in order with the unresolved stub in place, and an export where every row
 * misses imports nothing.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class CsvImportRoundTripTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "csv-import-roundtrip"
    private var opened: AppDatabase? = null

    @After
    fun tearDown() {
        opened?.close()
        context.deleteDatabase(dbName)
        unmockkAll()
    }

    private fun open(): AppDatabase =
        Room
            .databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
            .also { opened = it }

    private fun csvUri(text: String): Uri = Uri.fromFile(File(context.cacheDir, "export.csv").apply { writeText(text) })

    private fun track(
        id: String,
        title: String,
        artist: String,
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 180)

    private fun transfer(db: AppDatabase) =
        PlaylistTransfer(
            context,
            PlaylistRepository(db.playlistDao(), db.videoDao()),
            mockk<LikedVideosRepository>(relaxed = true),
        )

    @Test
    fun `X missing X keeps every slot through a real database save and reload`() =
        runBlocking {
            mockkObject(YouTubeMusicService)
            coEvery { YouTubeMusicService.searchMusic(any(), any()) } coAnswers {
                if (firstArg<String>().contains("Alpha")) {
                    listOf(track("vidX", "Alpha", "Fictional One"))
                } else {
                    emptyList()
                }
            }
            val csv =
                "Track Name,Artist Name(s),Album Name\n" +
                    "Alpha,Fictional One,Record One\n" +
                    "Beta,Fictional Two,Record Two\n" +
                    "Alpha,Fictional One,Record One\n"
            val first = open()

            val result = transfer(first).importCsv(csvUri(csv), "Export")

            check(result is PlaylistImport.Imported)
            // Two rows matched; the missing row is counted separately while all three slots are saved.
            assertThat(result.videoCount).isEqualTo(2)
            assertThat(result.missing).isEqualTo(1)
            assertThat(result.isMusic).isTrue()
            first.close()
            opened = null

            val reloaded = open()
            val saved = PlaylistRepository(reloaded.playlistDao(), reloaded.videoDao())
            val videos = saved.getPlaylistVideosWithAddedAtFlow(result.playlistId).first()
            assertThat(videos.map { it.id }).containsExactly("vidX", videos[1].id, "vidX").inOrder()
            assertThat(videos[1].id).startsWith("csv_unresolved_")
            assertThat(videos[1].title).isEqualTo("Beta")
            assertThat(videos[1].channelName).isEqualTo("Fictional Two")
            assertThat(videos[1].duration).isEqualTo(0)
            assertThat(reloaded.playlistDao().getPlaylist(result.playlistId)?.isMusic).isTrue()
        }

    @Test
    fun `an export where every row misses imports nothing`() =
        runBlocking {
            mockkObject(YouTubeMusicService)
            coEvery { YouTubeMusicService.searchMusic(any(), any()) } returns emptyList()
            val csv =
                "Track Name,Artist Name(s),Album Name\n" +
                    "Alpha,Fictional One,Record One\n" +
                    "Beta,Fictional Two,Record Two\n"
            val db = open()

            val result = transfer(db).importCsv(csvUri(csv), "Export")

            assertThat(result).isEqualTo(PlaylistImport.NoneFound)
            assertThat(db.playlistDao().getAllPlaylists().first()).isEmpty()
        }
}
