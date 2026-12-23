package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.PlaylistRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** The save sheet shows the playlists of the song it is open for, and the several-songs sheet starts clean. */
@OptIn(ExperimentalCoroutinesApi::class)
class SaveSongSheetFollowsSongTest {
    private val testDispatcher = StandardTestDispatcher()
    private val repository: PlaylistRepository =
        mockk(relaxed = true) {
            every { getMusicPlaylistsFlow() } returns flowOf(emptyList())
            coEvery { getPlaylistIdsForVideo("earlier") } coAnswers {
                delay(1_000)
                listOf("road")
            }
            coEvery { getPlaylistIdsForVideo("later") } returns emptyList()
            coEvery { getPlaylistIdsForVideo("broken") } throws IllegalStateException("db closed")
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `a slow read for the song before never lands on the song after`() =
        runTest(testDispatcher) {
            val viewModel = SaveSongViewModel(repository)

            viewModel.loadMembership("earlier")
            viewModel.loadMembership("later")
            advanceUntilIdle()

            assertThat(viewModel.savedIds.value).isEmpty()
        }

    @Test
    fun `the several-songs sheet drops the marks the one-song sheet left`() =
        runTest(testDispatcher) {
            val viewModel = SaveSongViewModel(repository)
            viewModel.loadMembership("earlier")
            advanceUntilIdle()
            assertThat(viewModel.savedIds.value).containsExactly("road")

            viewModel.startBatch()

            assertThat(viewModel.savedIds.value).isEmpty()
        }

    @Test
    fun `a failed read leaves the sheet usable instead of crashing`() =
        runTest(testDispatcher) {
            val viewModel = SaveSongViewModel(repository)

            viewModel.loadMembership("broken")
            advanceUntilIdle()

            assertThat(viewModel.savedIds.value).isEmpty()
        }
}
