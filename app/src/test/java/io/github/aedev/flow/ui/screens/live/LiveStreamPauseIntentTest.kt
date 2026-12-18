package io.github.aedev.flow.ui.screens.live

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import io.github.aedev.flow.data.live.LiveChatReader
import io.github.aedev.flow.data.live.LiveSources
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ULTRA-021: a manual pause is user intent, not playback state. Lifecycle foregrounding must
 * never clear it, and pausing before the player/stream exists must still be recorded.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveStreamPauseIntentTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() =
        LiveStreamViewModel(
            savedStateHandle = SavedStateHandle(),
            context = mockk<Context>(relaxed = true),
            sources = mockk<LiveSources>(relaxed = true),
            chatReader = mockk<LiveChatReader>(relaxed = true),
        )

    @Test
    fun `defaults to wanting play`() {
        val vm = viewModel()
        assertTrue(vm.userWantsPlay.value)
    }

    @Test
    fun `manual pause survives foregrounding`() {
        val vm = viewModel()
        vm.pauseByUser()
        assertFalse(vm.userWantsPlay.value)
        vm.setInFront(true)
        assertFalse(vm.userWantsPlay.value)
        vm.setInFront(false)
        vm.setInFront(true)
        assertFalse(vm.userWantsPlay.value)
    }

    @Test
    fun `explicit play restores intent`() {
        val vm = viewModel()
        vm.pauseByUser()
        vm.playByUser()
        assertTrue(vm.userWantsPlay.value)
        vm.setInFront(false)
        vm.setInFront(true)
        assertTrue(vm.userWantsPlay.value)
    }

    @Test
    fun `no channel still fails not found and intent stays recorded`() {
        val vm = viewModel()
        assertEquals(LiveLoad.Failed(LiveFailure.NOT_FOUND), vm.load.value)
        vm.pauseByUser()
        assertFalse(vm.userWantsPlay.value)
    }
}
